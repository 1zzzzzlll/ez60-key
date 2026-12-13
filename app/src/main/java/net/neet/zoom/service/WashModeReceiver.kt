package net.neet.zoom.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.common.Diag
import net.neet.zoom.data.WashModeStore

/**
 * 洗车/维修模式的两个入口：定时唤醒，以及常驻通知上的「关闭」按钮。
 * 定时唤醒走系统而不是协程的定时器，是因为熄屏后协程会停。
 */
@AndroidEntryPoint
class WashModeReceiver : BroadcastReceiver() {

    @Inject
    lateinit var engine: DigitalKeyEngine

    @Inject
    lateinit var wash: WashModeStore

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TICK -> tick(context)
            ACTION_OFF -> wash.setEnabled(false)
        }
    }

    private fun tick(context: Context) {
        val pending = goAsync()
        // 保活服务不在时，这次唤醒一结束系统就会把进程重新冻住，拉车况和解锁都做不完。
        if (!DigitalKeyService.alive) {
            runCatching {
                ContextCompat.startForegroundService(context, DigitalKeyService.intent(context))
            }.onFailure {
                Diag.w("autokey", "wash tick start service fail: ${it.javaClass.simpleName}")
            }
        }
        val job = engine.onWashTick()
        if (job == null) {
            pending.finish()
            return
        }
        scope.launch {
            // 系统给后台广播的接收方约一分钟，留出余量，宁可这轮没做完也不能让它变成无响应。
            withTimeoutOrNull(HOLD_MS) { job.join() }
            pending.finish()
        }
    }

    companion object {
        /** 系统给后台广播的接收方约一分钟，留出余量，宁可这轮没做完也不能让它变成无响应。 */
        private const val HOLD_MS = 45_000L

        const val ACTION_TICK = "net.neet.zoom.WASH_TICK"
        const val ACTION_OFF = "net.neet.zoom.WASH_OFF"
    }
}
