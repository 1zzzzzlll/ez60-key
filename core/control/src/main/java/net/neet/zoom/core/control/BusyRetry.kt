package net.neet.zoom.core.control

import kotlinx.coroutines.delay
import net.neet.zoom.core.common.Outcome

/**
 * 发一条可能被「上一条未完成」顶回的指令。
 *
 * 被顶回不算失败：提示一次后转为等待，隔 [retryMs] 重发，直到车端收下；
 * 等满 [waitMs] 还没收下，才把最后一次的失败原样交回去。
 * [waiting] 每次转入等待时调用，用来把界面切到「等待执行」。
 */
internal suspend fun <T> sendWhenPreviousDone(
    waitMs: Long,
    retryMs: Long,
    attempt: suspend () -> Outcome<T>,
    onWaiting: suspend () -> Unit,
    waiting: suspend () -> Unit = {},
): Outcome<T> {
    val giveUpAt = System.currentTimeMillis() + waitMs
    var prompted = false
    while (true) {
        val out = attempt()
        if (out !is Outcome.Err || !isPreviousUnfinished(out) || System.currentTimeMillis() >= giveUpAt) return out
        if (!prompted) {
            prompted = true
            onWaiting()
        }
        waiting()
        delay(retryMs)
    }
}
