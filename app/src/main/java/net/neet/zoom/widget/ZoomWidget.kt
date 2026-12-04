package net.neet.zoom.widget

import android.app.KeyguardManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlChannel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import javax.inject.Inject

/** 2×2：只读车况 + 刷新。 */
class ZoomWidgetSmall : ZoomWidgetBase() {
    override val wide = false
}

/** 4×2：车况 + 锁车 / 解锁 / 寻车。 */
class ZoomWidgetWide : ZoomWidgetBase() {
    override val wide = true
}

/**
 * 小组件只读 [WidgetSnapshot] 渲染，不在 `onUpdate` 里发网络请求——
 * 系统 30 分钟一次的 `updatePeriodMillis` 如果每次都打控车网关，等于给车端加了个定时轮询。
 * 真正的刷新只在用户点「刷新」时发生。
 */
abstract class ZoomWidgetBase : AppWidgetProvider() {
    abstract val wide: Boolean

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = renderWidget(context, wide)
        ids.forEach { id -> manager.updateAppWidget(id, views) }
    }
}

/**
 * 桌面小组件按钮点击处理（`exported=false`）。
 *
 * 与 [ZoomWidgetBase] 拆开的原因：
 * - `AppWidgetProvider` 必须 `exported=true` 才能稳定收到系统/桌面的 `APPWIDGET_UPDATE`；
 * - 实际控车广播留在未导出的接收器里，只接受本应用发出的 PendingIntent。
 */
@AndroidEntryPoint
class ZoomWidgetActionReceiver : BroadcastReceiver() {
    @Inject lateinit var vehicleRepo: VehicleRepository

    @Inject lateinit var controller: VehicleController

    @Inject lateinit var sessions: SessionStore

    override fun onReceive(context: Context, intent: Intent) {
        val wide = intent.getBooleanExtra(EXTRA_WIDE, true)
        when (intent.action) {
            ACTION_REFRESH -> handleRefresh(context, wide)
            ACTION_CMD -> handleCommand(context, wide, intent.getStringExtra(EXTRA_CMD))
        }
    }

    private fun handleRefresh(context: Context, wide: Boolean) {
        Diag.i("widget", "tap refresh wide=$wide")
        val session = sessions.current()
        if (session == null || !session.iovReady) {
            openApp(context)
            return
        }
        markWidgetBusy(context, wide, R.id.widget_refresh, "同步中…")
        val pending = goAsync()
        scope.launch {
            try {
                // 和下拉刷新一样：先让车主动上传，再读。车睡着就只更新缓存里的旧值。
                controller.submitSilent(ControlRequest(ControlCmd.UpCarCondition), timeoutMs = 4_000)
                when (val r = vehicleRepo.refresh()) {
                    is Outcome.Ok -> {
                        val v = r.value
                        WidgetSnapshot.write(
                            context,
                            WidgetSnapshot.Data(
                                soc = v.socDsp,
                                rangeKm = v.remainedPowerMile.toString(),
                                locked = v.doorsLocked,
                                charging = v.charging,
                                airOn = v.airOn,
                                plate = session.plate,
                                updatedAt = System.currentTimeMillis(),
                                signedIn = true,
                            ),
                        )
                    }
                    is Outcome.Err -> {
                        Diag.w("widget", "refresh err ${r.message}")
                        showToast(context, "刷新失败：${friendlyMessage(r.message)}")
                    }
                }
                refreshWidgets(context)
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * 解锁类操作要求手机先解锁：锁屏上点一下就能开车门是不能接受的。
     * 锁屏时改成拉起 App，由系统的解锁流程兜住。
     */
    private fun handleCommand(context: Context, wide: Boolean, raw: String?) {
        val cmd = ControlCmd.entries.firstOrNull { it.name == raw } ?: return
        Diag.i("widget", "tap cmd=${cmd.cloud}")
        val session = sessions.current()
        if (session == null || !session.iovReady) {
            openApp(context)
            return
        }
        if (cmd.opensCar && context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) {
            postToast(context, "请先解锁手机")
            openApp(context, shortcutFor(cmd))
            return
        }
        markWidgetBusy(context, wide, busyIcon(cmd), "${cmd.label}中…")
        val pending = goAsync()
        scope.launch {
            try {
                when (val r = controller.submitQuick(ControlRequest(cmd))) {
                    is Outcome.Ok -> {
                        val channel = r.value
                        applyOptimistic(context, cmd)
                        refreshWidgets(context)
                        val tip = if (channel == ControlChannel.Ble) {
                            "${cmd.label}成功（近车蓝牙）"
                        } else {
                            "${cmd.label}已下发"
                        }
                        showToast(context, tip)
                    }
                    is Outcome.Err -> {
                        when (r.message) {
                            CloudControlImpl.PIN_REQUIRED -> {
                                refreshWidgets(context)
                                markWidgetBusy(context, wide, null, "需输 PIN · 点此打开")
                                showToast(context, "需要控车 PIN，正在打开 zoom")
                                openApp(context, shortcutFor(cmd))
                            }
                            CloudControlImpl.SMS_REQUIRED -> {
                                refreshWidgets(context)
                                markWidgetBusy(context, wide, null, "需短信验证")
                                showToast(context, "需要短信验证，正在打开 zoom")
                                openApp(context, shortcutFor(cmd))
                            }
                            else -> {
                                refreshWidgets(context)
                                showToast(context, "${cmd.label}失败：${friendlyMessage(r.message)}")
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun applyOptimistic(context: Context, cmd: ControlCmd) {
        val cur = WidgetSnapshot.read(context)
        val updated = when (cmd) {
            ControlCmd.LockDoor -> cur.copy(locked = true, updatedAt = System.currentTimeMillis(), signedIn = true)
            ControlCmd.UnLockDoor -> cur.copy(locked = false, updatedAt = System.currentTimeMillis(), signedIn = true)
            else -> cur.copy(updatedAt = System.currentTimeMillis(), signedIn = true)
        }
        WidgetSnapshot.write(context, updated)
    }

    private fun openApp(context: Context, shortcut: String? = null) {
        val intent = if (shortcut != null) {
            MainActivity.shortcutIntent(context, shortcut).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { Diag.w("widget", "openApp blocked: ${it.message}") }
    }

    private fun shortcutFor(cmd: ControlCmd): String? = when (cmd) {
        ControlCmd.LockDoor -> MainActivity.SHORTCUT_LOCK
        ControlCmd.UnLockDoor -> MainActivity.SHORTCUT_UNLOCK
        ControlCmd.RemoteSearchCar -> MainActivity.SHORTCUT_SEARCH
        else -> null
    }

    private fun busyIcon(cmd: ControlCmd): Int? = when (cmd) {
        ControlCmd.LockDoor -> R.id.widget_lock_icon
        ControlCmd.UnLockDoor -> R.id.widget_unlock_icon
        ControlCmd.RemoteSearchCar -> R.id.widget_find_icon
        else -> null
    }

    private fun postToast(context: Context, message: String) {
        runCatching { Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show() }
    }

    private suspend fun showToast(context: Context, message: String) {
        withContext(Dispatchers.Main.immediate) {
            postToast(context, message)
        }
    }

    internal companion object {
        const val ACTION_REFRESH = "net.neet.zoom.widget.REFRESH"
        const val ACTION_CMD = "net.neet.zoom.widget.CMD"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_WIDE = "wide"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** 会让车「开起来」的操作：锁屏时不允许直接从小组件下发。 */
private val ControlCmd.opensCar: Boolean
    get() = this == ControlCmd.UnLockDoor ||
        this == ControlCmd.OpenTrunk ||
        this == ControlCmd.OpenWindow ||
        this == ControlCmd.StartEngine ||
        this == ControlCmd.UnlockKeyDriving

/** App 拉到新车况后同步给桌面：写缓存，再按缓存重绘。 */
fun pushWidgetSnapshot(context: Context, data: WidgetSnapshot.Data) {
    WidgetSnapshot.write(context, data)
    refreshWidgets(context)
}
