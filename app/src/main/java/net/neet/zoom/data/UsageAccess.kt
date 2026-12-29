package net.neet.zoom.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import net.neet.zoom.service.FgEvent

/**
 * 「使用情况访问权限」：系统没有运行时弹窗，只能引导用户到设置页手动开；
 * 判定用 AppOps 而不是 checkSelfPermission——这是特殊权限，后者永远返回拒绝。
 */
object UsageAccess {
    fun granted(context: Context): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun openSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /**
     * 最近一段时间内的前后台切换事件，按发生顺序排好；
     * 没有「使用情况访问权限」时系统只会返回空列表。
     */
    fun recentEvents(context: Context, windowMs: Long): List<FgEvent> = runCatching {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - windowMs, now) ?: return emptyList()
        val out = ArrayList<FgEvent>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            // API 29 起改叫 ACTIVITY_RESUMED / ACTIVITY_PAUSED，数值没变；minSdk 26 只能用旧名。
            @Suppress("DEPRECATION")
            val foreground = when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> true
                UsageEvents.Event.MOVE_TO_BACKGROUND -> false
                else -> continue
            }
            out += FgEvent(at = e.timeStamp, pkg = e.packageName.orEmpty(), foreground = foreground)
        }
        out
    }.getOrDefault(emptyList())
}
