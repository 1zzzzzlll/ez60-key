package net.neet.zoom.core.wearsync

import android.content.pm.PackageManager
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome

/**
 * 手机和手表两端都带有这个服务：手表收到登录态请求后保存并回执，手机收到回执后转交给发送方。
 * 数据通道只把消息交给同包名、同签名的应用。
 */
@AndroidEntryPoint
class SessionSyncService : WearableListenerService() {
    @Inject
    lateinit var store: SessionStore

    @Inject
    lateinit var replies: SessionSyncReplies

    // 手机上用不到这个存储，只有收到主题色时才创建，免得手机端也去打开手表的配置文件。
    @Inject
    lateinit var accentStore: Lazy<SyncedAccentStore>

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        // 手机只处理回执，登录态请求和主题色只有手表处理，这样手机上的其他应用无法借这个服务改写登录态。
        val isWatch = packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
        when (messageEvent.path) {
            SessionSyncPaths.REQUEST -> if (isWatch) receive(messageEvent)
            SessionSyncPaths.REPLY -> {
                if (isWatch) return
                val reply = SessionSyncCodec.decodeReply(messageEvent.data) ?: return
                scope.launch { replies.offer(messageEvent.sourceNodeId, reply) }
            }
            SessionSyncPaths.THEME -> if (isWatch) receiveTheme(messageEvent)
        }
    }

    private fun receiveTheme(messageEvent: MessageEvent) {
        val accent = AccentSyncCodec.decode(messageEvent.data) ?: return
        accentStore.get().save(accent)
    }

    private fun receive(messageEvent: MessageEvent) {
        val reply = when (val decoded = SessionSyncCodec.decode(messageEvent.data)) {
            is Outcome.Ok -> {
                // 服务随时可能被系统回收，登录态必须同步写盘。
                val saved = store.persistNow(decoded.value)
                if (saved) {
                    SessionSyncReply(ok = true, plate = decoded.value.plate)
                } else {
                    SessionSyncReply(ok = false, error = "登录态写入本机失败")
                }
            }
            is Outcome.Err -> {
                Diag.w("sync", "登录态同步被拒绝：${decoded.message}")
                SessionSyncReply(ok = false, error = decoded.message)
            }
        }
        Wearable.getMessageClient(this)
            .sendMessage(messageEvent.sourceNodeId, SessionSyncPaths.REPLY, SessionSyncCodec.encodeReply(reply))
    }
}
