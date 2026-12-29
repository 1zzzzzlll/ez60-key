package net.neet.zoom.service

/** 一次前后台切换事件：[foreground] 为真是切到前台，否则是退到后台。 */
data class FgEvent(val at: Long, val pkg: String, val foreground: Boolean)

/**
 * 从一段 UsageEvents 里找出当前仍在前台的应用；没有则返回 null。
 *
 * 系统把「切到前台」记为 MOVE_TO_FOREGROUND、「退到后台」记为 MOVE_TO_BACKGROUND，
 * 对同一个应用来说这两个事件是成对的，所以只认「最后一个切前台、之后没有对应退后台」的那个。
 */
fun currentForegroundPackage(events: List<FgEvent>): String? {
    var foreground: String? = null
    for (e in events.sortedBy { it.at }) {
        if (e.foreground) {
            foreground = e.pkg
        } else if (foreground == e.pkg) {
            foreground = null
        }
    }
    return foreground
}

/**
 * 悦马星空在前台时把蓝牙让出来的状态机。
 *
 * 只看「目标应用是不是当前前台应用」，和别的应用是谁无关；
 * [update] 返回这次调用有没有让让路状态翻转，调用方据此决定要不要真正断开/恢复蓝牙。
 */
class YieldRules(private val target: String) {
    var yielded: Boolean = false
        private set

    fun update(foregroundPkg: String?, granted: Boolean = true): Boolean {
        val next = granted && foregroundPkg == target
        if (next == yielded) return false
        yielded = next
        return true
    }
}
