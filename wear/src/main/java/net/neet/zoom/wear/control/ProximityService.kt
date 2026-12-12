package net.neet.zoom.wear.control

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import net.neet.zoom.core.common.Diag
import net.neet.zoom.wear.MainActivity
import net.neet.zoom.wear.R
import net.neet.zoom.wear.data.controlProfile

@AndroidEntryPoint
class ProximityService : Service() {
    @Inject lateinit var control: DefaultWatchControl
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitor: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (monitor?.isActive == true) return START_NOT_STICKY
        val started = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        }
        if (started.isFailure) {
            Diag.w("wear-proximity", "foreground failed ${started.exceptionOrNull()?.javaClass?.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        monitor = scope.launch {
            combine(control.session, control.automation) { session, automation ->
                session?.takeIf { automation.proximity && it.controlProfile() != null }
            }.distinctUntilChangedBy { it?.controlProfile() }
                .collectLatest { session ->
                    if (session != null) control.monitorProximity(session)
                    stopSelf()
                }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "蓝牙自动解闭锁", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_lock)
            .setContentTitle("蓝牙钥匙运行中")
            .setContentText("已开启靠近解锁和离开闭锁")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "watch_proximity_key"
        private const val NOTIFICATION_ID = 61
        internal fun intent(context: Context) = Intent(context, ProximityService::class.java)
    }
}
