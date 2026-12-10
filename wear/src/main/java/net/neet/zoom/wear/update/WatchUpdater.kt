package net.neet.zoom.wear.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.wear.BuildConfig

sealed interface InstallEvent {
    data class Failed(val message: String) : InstallEvent
    data object Cancelled : InstallEvent
    data object ConfirmPending : InstallEvent
}

interface WatchUpdater {
    val events: SharedFlow<InstallEvent>
    val unavailableMessage: String?

    suspend fun check(): Outcome<WatchRelease?>

    fun canInstall(): Boolean

    /** 打开系统的「安装未知应用」页面；系统没有这一页、备用页面也打不开时返回 false。 */
    fun openInstallPermissionSettings(): Boolean

    suspend fun download(release: WatchRelease, onProgress: (percent: Int) -> Unit): Outcome<File>

    suspend fun install(file: File): Outcome<Unit>

    fun launchPendingConfirm(): Boolean

    fun clearPendingConfirm()

    fun setForeground(foreground: Boolean)

    fun lastCheckAt(): Long

    fun markChecked(nowMs: Long)
}

internal fun installFailureMessage(status: Int): String = when (status) {
    PackageInstaller.STATUS_FAILURE_BLOCKED -> "未获得安装应用权限"
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "安装包与已安装的应用不一致"
    PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效"
    PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足"
    else -> "安装失败"
}

/** 系统要求用户确认安装时下一步怎么办；[pending] 是系统给的确认框，按它的类型保存，交给调用方去弹。 */
internal sealed interface ConfirmStep<out T> {
    data class Show<T>(val pending: T) : ConfirmStep<T>
    data object Wait : ConfirmStep<Nothing>
    data object Fail : ConfirmStep<Nothing>
}

// 应用在后台时系统会悄悄拦下确认框（Android 10 起不再抛异常），所以不在前台时不弹，等用户回到应用再点安装。
internal fun <T> confirmStep(foreground: Boolean, pending: T?): ConfirmStep<T> = when {
    pending == null -> ConfirmStep.Fail
    foreground -> ConfirmStep.Show(pending)
    else -> ConfirmStep.Wait
}

internal sealed interface InstallEnd {
    data object Success : InstallEnd
    data object Cancelled : InstallEnd
    data class Failed(val message: String) : InstallEnd
}

internal fun installEnd(status: Int): InstallEnd = when (status) {
    PackageInstaller.STATUS_SUCCESS -> InstallEnd.Success
    PackageInstaller.STATUS_FAILURE_ABORTED -> InstallEnd.Cancelled
    else -> InstallEnd.Failed(installFailureMessage(status))
}

// 安装包只在安装失败时删除：用户取消后还可以再装一次，不必重新下载。
internal val InstallEnd.keepsApk: Boolean get() = this !is InstallEnd.Failed

// 安装成功后进程会被系统结束，用不着再通知界面。
internal val InstallEnd.event: InstallEvent?
    get() = when (this) {
        InstallEnd.Success -> null
        InstallEnd.Cancelled -> InstallEvent.Cancelled
        is InstallEnd.Failed -> InstallEvent.Failed(message)
    }

/** 最近一次提交的安装会话；结果广播里不带会话号，确认框只能记在它名下。 */
private class ActiveInstall(val sessionId: Int, val file: File)

private class PendingConfirm(val sessionId: Int, val intent: Intent)

@Singleton
class PackageWatchUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    endpoints: UpdateEndpoints,
    http: UpdateHttp,
) : WatchUpdater {
    private val prefs = context.getSharedPreferences("watch_update", Context.MODE_PRIVATE)
    private val updatesDir = File(context.cacheDir, "updates")
    private val fetcher = UpdateFetcher(endpoints, http, updatesDir, BuildConfig.VERSION_NAME)

    private val _events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<InstallEvent> = _events.asSharedFlow()
    override val unavailableMessage: String? = endpoints.unavailableMessage(BuildConfig.DEBUG)

    @Volatile
    private var activeInstall: ActiveInstall? = null

    // 确认框弹出后仍然留着：用户没回应就离开应用时，回到应用后靠它再弹一次。
    @Volatile
    private var pendingConfirm: PendingConfirm? = null

    @Volatile
    private var foreground = false

    override suspend fun check(): Outcome<WatchRelease?> =
        unavailableMessage?.let { Outcome.Err(it) } ?: fetcher.check()

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings(): Boolean =
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        } catch (e: Exception) {
            // 个别系统没有这一页，退回到安全设置页，让用户自己找到这一项。
            Diag.w("update", "unknown app sources page missing", e)
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }

    override suspend fun download(release: WatchRelease, onProgress: (percent: Int) -> Unit): Outcome<File> =
        fetcher.download(release, onProgress)

    override suspend fun install(file: File): Outcome<Unit> = withContext(Dispatchers.IO) {
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            // 只接受本应用的包名：调试包的包名带 .dev 后缀，不限定的话会把正式包当成另一个应用装进来。
            params.setAppPackageName(context.packageName)
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            val job = coroutineContext[Job]
            try {
                session.openWrite(file.name, 0, file.length()).use { out ->
                    file.inputStream().use { input ->
                        val buffer = ByteArray(8_192)
                        while (true) {
                            job?.ensureActive()
                            val count = input.read(buffer)
                            if (count <= 0) break
                            out.write(buffer, 0, count)
                        }
                    }
                    session.fsync(out)
                }
                // 结果通过广播回来。PendingIntent 必须可变，系统才能把状态填进去。
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, InstallResultReceiver::class.java).setAction(InstallResultReceiver.ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                activeInstall = ActiveInstall(sessionId, file)
                pendingConfirm = null
                session.commit(pending.intentSender)
            } catch (t: Throwable) {
                // 没有提交的会话会在系统里占着一份安装包大小的空间，要主动放弃。
                runCatching { session.abandon() }
                throw t
            } finally {
                session.close()
            }
            Outcome.Ok(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Diag.e("update", "commit failed", t)
            Outcome.Err(CANNOT_START)
        }
    }

    fun handleResult(status: Int, message: String?, confirm: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val active = activeInstall
            val pending = if (confirm == null || active == null) null else PendingConfirm(active.sessionId, confirm)
            // 确认框先存下来再弹：应用在后台时系统会悄悄拦下它，用户也可能没回应就离开，之后都靠它再弹一次。
            pendingConfirm = pending
            when (val step = confirmStep(foreground, pending)) {
                is ConfirmStep.Show -> showConfirm(step.pending)
                ConfirmStep.Wait -> _events.tryEmit(InstallEvent.ConfirmPending)
                ConfirmStep.Fail -> finish(InstallEnd.Failed(CANNOT_START), status, message)
            }
            return
        }
        finish(installEnd(status), status, message)
    }

    override fun launchPendingConfirm(): Boolean {
        val pending = pendingConfirm ?: return false
        // 会话已经不在了，它的结果已经送达或者马上送达，再弹确认框就没有意义。
        if (context.packageManager.packageInstaller.getSessionInfo(pending.sessionId) == null) {
            pendingConfirm = null
            return false
        }
        showConfirm(pending)
        return true
    }

    override fun clearPendingConfirm() {
        pendingConfirm = null
    }

    override fun setForeground(foreground: Boolean) {
        this.foreground = foreground
    }

    override fun lastCheckAt(): Long = prefs.getLong(KEY_LAST_CHECK_MS, 0L)

    override fun markChecked(nowMs: Long) {
        prefs.edit().putLong(KEY_LAST_CHECK_MS, nowMs).apply()
    }

    private fun showConfirm(pending: PendingConfirm) {
        try {
            context.startActivity(pending.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // 弹不出来就留着，等用户回到应用后再点一次安装。
            Diag.w("update", "confirm screen blocked", e)
            _events.tryEmit(InstallEvent.ConfirmPending)
        }
    }

    // 安装一有结果，等着的确认框就作废；安装包只在失败时删除。
    private fun finish(end: InstallEnd, status: Int, message: String?) {
        val active = activeInstall
        activeInstall = null
        pendingConfirm = null
        if (!end.keepsApk) {
            Diag.w("update", "install status=$status ${message.orEmpty()}")
            active?.file?.delete()
        }
        end.event?.let(_events::tryEmit)
    }

    private companion object {
        const val KEY_LAST_CHECK_MS = "last_check_ms"
        const val CANNOT_START = "无法启动安装"
    }
}
