package net.neet.zoom.core.wearsync

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.auth.SessionStore

@Singleton
class WatchSessionSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessions: SessionStore,
    private val replies: SessionSyncReplies,
) {
    sealed interface Result {
        data class Success(val watch: String) : Result
        data object NoGoogleServices : Result
        data object NoWatch : Result
        data class NoReply(val watch: String) : Result
        data class Failed(val watch: String, val reason: String) : Result
    }

    /** 向每块已连接的手表发送登录态，逐块返回结果。 */
    suspend fun send(): List<Result> {
        val session = sessions.current() ?: return listOf(Result.Failed("", "未登录"))
        val payload = SessionSyncCodec.encode(session)
        return broadcast(SessionSyncPaths.REQUEST, payload, beforeSend = { replies.arm(it.id) }) { node ->
            val reply = withTimeoutOrNull(REPLY_TIMEOUT_MS) { replies.await(node.id) }
            when {
                reply == null -> Result.NoReply(node.displayName)
                reply.ok -> Result.Success(node.displayName)
                else -> Result.Failed(node.displayName, reply.error)
            }
        }
    }

    /** 向每块已连接的手表发送手机应用当前主题的颜色。 */
    suspend fun sendTheme(accent: SyncedAccent): List<Result> =
        broadcast(SessionSyncPaths.THEME, AccentSyncCodec.encode(accent)) { node -> Result.Success(node.displayName) }

    private suspend fun broadcast(
        path: String,
        payload: ByteArray,
        beforeSend: suspend (Node) -> Unit = {},
        onQueued: suspend (Node) -> Result,
    ): List<Result> {
        if (!dataLayerAvailable()) return listOf(Result.NoGoogleServices)
        return sendToWatches(
            connectedNodes = { Wearable.getNodeClient(context).connectedNodes.await() },
            queue = { node ->
                beforeSend(node)
                Wearable.getMessageClient(context).sendMessage(node.id, path, payload).await()
            },
            onQueued = onQueued,
        )
    }

    private fun dataLayerAvailable(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    companion object {
        const val REPLY_TIMEOUT_MS = 15_000L
    }
}

/**
 * 向每块已连接的手表发送一条消息，逐块返回结果。消息入队成功后，这块手表的结果由 [onQueued] 给出。
 */
internal suspend fun sendToWatches(
    connectedNodes: suspend () -> List<Node>,
    queue: suspend (Node) -> Unit,
    onQueued: suspend (Node) -> WatchSessionSync.Result,
): List<WatchSessionSync.Result> {
    val nodes = try {
        connectedNodes()
    } catch (e: CancellationException) {
        // 不能用 runCatching：它会把取消也当成一次失败，调用方就以为同步已经结束。
        throw e
    } catch (_: Throwable) {
        return listOf(WatchSessionSync.Result.NoGoogleServices)
    }
    if (nodes.isEmpty()) return listOf(WatchSessionSync.Result.NoWatch)
    return nodes.map { node ->
        val queued = try {
            queue(node)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
        if (queued) onQueued(node) else WatchSessionSync.Result.Failed(node.displayName, "发送失败")
    }
}

// 手机上提示用的那句话。成功与否的措辞都在这里，手机端只负责挑选提示的样式。
fun syncResultMessage(result: WatchSessionSync.Result): String = when (result) {
    is WatchSessionSync.Result.Success -> "已同步到 ${result.watch}"
    WatchSessionSync.Result.NoGoogleServices -> "本机不支持与手表同步，请在手表上直接登录"
    WatchSessionSync.Result.NoWatch -> "未找到手表，请确认手表在身边并已连接、已安装手表端应用和 Google 服务；也可以在手表上直接登录"
    is WatchSessionSync.Result.NoReply ->
        "未收到 ${result.watch} 的回执，请确认手表在身边并已连接、已安装手表端应用和 Google 服务；也可以在手表上直接登录"
    is WatchSessionSync.Result.Failed -> "同步到 ${result.watch} 失败：${result.reason}"
}
