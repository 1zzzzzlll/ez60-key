package net.neet.zoom.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import net.neet.zoom.core.common.Diag

/**
 * 后台功能的保活心跳：服务在线时一直滚动排下一次唤醒。
 *
 * 服务被杀后由下一次唤醒把进程和服务拉回来。必须提前排好：ColorOS 的上滑划掉任务
 * 用的是自家 o-kill，不走 onTaskRemoved，被杀时再排就晚了。
 * 用 setAndAllowWhileIdle，不需要精确闹钟权限；深睡时系统最慢约 9 分钟放行一次。
 */
object KeepAlive {
    const val ACTION = "net.neet.zoom.action.KEEP_ALIVE"
    private const val REQUEST = 2201
    private const val HEARTBEAT_MS = 5 * 60_000L
    private const val RESTART_MS = 5_000L

    fun heartbeat(context: Context) = schedule(context, HEARTBEAT_MS, "heartbeat")

    /** 划掉任务后尽快拉起（走 onTaskRemoved 的系统才有这一步）。 */
    fun restartSoon(context: Context) = schedule(context, RESTART_MS, "restart")

    fun stop(context: Context) {
        runCatching {
            val pi = pending(context)
            context.getSystemService(AlarmManager::class.java)?.cancel(pi)
            pi.cancel()
        }
    }

    private fun schedule(context: Context, delayMs: Long, why: String) {
        runCatching {
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            val whenMs = System.currentTimeMillis() + delayMs
            // 同一个 PendingIntent，后一次排程替换前一次，不会堆积。
            // 非精确闹钟在这台机器上会被推迟好几分钟，能用精确就用精确。
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pending(context))
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pending(context))
            }
            Diag.i("autokey", "keep-alive $why in ${delayMs / 1000}s")
        }.onFailure { Diag.w("autokey", "keep-alive schedule fail: ${it.javaClass.simpleName}") }
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST,
        Intent(context, BootReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
