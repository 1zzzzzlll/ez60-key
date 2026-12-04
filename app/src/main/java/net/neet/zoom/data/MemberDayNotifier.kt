package net.neet.zoom.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.model.MemberDayWatch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemberDayNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    init {
        ensureChannel()
    }

    fun send(watch: MemberDayWatch) {
        if (watch.period <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val launch = PendingIntent.getActivity(
            context,
            0,
            MainActivity.launchMemberDay(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_calendar)
            .setContentTitle(watch.alertLine)
            .setContentText("打开 zoom 看海报、报名")
            .setContentIntent(launch)
            .setAutoCancel(true)
            .setTimeoutAfter(TIMEOUT_MS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(ID, n)
        }
    }

    /** 已经报上名、或者报名结束了，通知栏里那条「可以报名了」就是过时的。 */
    fun withdraw() {
        runCatching { NotificationManagerCompat.from(context).cancel(ID) }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL, "会员日", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "新一期会员日可以报名时提醒"
            },
        )
    }

    private companion object {
        const val CHANNEL = "zoom_member_day"
        const val ID = 2100

        /** 报名窗口一般就一两天，过了还挂着只会误导。 */
        const val TIMEOUT_MS = 48 * 60 * 60 * 1000L
    }
}
