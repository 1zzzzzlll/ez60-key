package net.neet.zoom.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.data.WashModeStore

/** 开机/应用更新后把无感开闭锁的服务拉起来。connectedDevice 类型允许从 BOOT_COMPLETED 启动。 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject
    lateinit var autoKey: AutoKeyStore

    @Inject
    lateinit var auth: AuthRepository

    @Inject
    lateinit var wash: WashModeStore

    @Inject
    lateinit var engine: DigitalKeyEngine

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            KeepAlive.ACTION -> Unit
            else -> return
        }
        val keepAlive = intent.action == KeepAlive.ACTION
        if (keepAlive) net.neet.zoom.core.common.Diag.i("autokey", "keep-alive wake")
        if ((!autoKey.enabled.value && !wash.enabled.value) || auth.session.value == null) {
            KeepAlive.stop(context)
            return
        }
        runCatching {
            ContextCompat.startForegroundService(context, DigitalKeyService.intent(context))
            if (keepAlive) net.neet.zoom.core.common.Diag.i("autokey", "keep-alive start service ok")
        }.onFailure {
            // Android 12+ 偶发后台启动限制；服务会在下次打开 App 时再拉起。
            net.neet.zoom.core.common.Diag.w(
                "autokey",
                "boot start service fail: ${it.javaClass.simpleName}",
            )
        }
        // 拉起失败也继续心跳，等系统放行时再试。
        KeepAlive.heartbeat(context)
        // 定时唤醒不跨重启：洗车模式开着就把下一轮排上，顺便立刻查一次。
        if (wash.enabled.value) engine.onWashTick()
    }
}