package net.neet.zoom.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.data.AutoKeyStore

/**
 * 无感开闭锁的保活壳：只负责常驻通知与进程存活，
 * 探测/判定/下发都在 [DigitalKeyEngine] 里。
 */
@AndroidEntryPoint
class DigitalKeyService : Service() {

    @Inject
    lateinit var controller: VehicleController

    @Inject
    lateinit var autoKey: AutoKeyStore

    @Inject
    lateinit var engine: DigitalKeyEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForegroundCompat(notification(statusText(controller.bleState.value)))
        engine.poke()
        scope.launch {
            combine(controller.bleState, engine.carLocked) { state, locked ->
                statusText(state) + when (locked) {
                    null -> ""
                    true -> " · 车辆已闭锁"
                    false -> " · 车辆未锁"
                }
            }.collect { updateNotification(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!autoKey.enabled.value) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat(notification(statusText(controller.bleState.value)))
        engine.poke()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun statusText(state: BleLinkState): String = when (state) {
        BleLinkState.Connected -> "已连接车辆 · 靠近自动解锁，离开自动闭锁"
        BleLinkState.Nearby -> "已发现车辆 · 正在建立数字钥匙通道"
        else -> "正在搜寻车辆 · 靠近自动解锁，离开自动闭锁"
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_lock)
            .setContentTitle("数字钥匙运行中")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundCompat(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    private fun updateNotification(text: String) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, notification(text))
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "数字钥匙", NotificationManager.IMPORTANCE_LOW).apply {
                description = "无感开闭锁后台运行提示"
            },
        )
    }

    companion object {
        private const val CHANNEL = "digital_key"
        private const val NOTIF_ID = 2200

        fun intent(context: Context): Intent = Intent(context, DigitalKeyService::class.java)
    }
}