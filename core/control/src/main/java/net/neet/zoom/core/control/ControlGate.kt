package net.neet.zoom.core.control

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.waitingHud

/**
 * 控车闸门：同一时刻只放一条指令通过。
 *
 * 前一条没结束时，后来的不硬闯也不丢——先提示一句，记进等待队列，
 * 前一条一结束（无论成败）就按先后顺序自动接上。以前这条只是默默卡在锁上，
 * 用户以为没点上，再点一下，于是同一个指令排了两遍。
 *
 * HUD 是共用的：有指令在展示时只在下面追加一行「等待执行」；
 * 没有前台指令在展示（后台静默指令占着闸门）时，直接把 HUD 亮成「等待执行」。
 */
internal class ControlGate(private val hud: MutableStateFlow<HudState>) {
    private val mutex = Mutex()
    private val _queued = MutableStateFlow<List<ControlRequest>>(emptyList())

    /** 排队等待执行的指令，按先后顺序。 */
    val queued: List<ControlRequest> get() = _queued.value

    val isBusy: Boolean get() = mutex.isLocked

    /**
     * 执行一条用户看得见的指令。被迫排队时调一次 [onWaiting] 提示用户。
     * [block] 拿到闸门后才跑，返回值原样交给调用方——排过队的指令也要有自己的结果。
     */
    suspend fun <T> enter(
        request: ControlRequest,
        onWaiting: suspend () -> Unit,
        block: suspend () -> Outcome<T>,
    ): Outcome<T> {
        if (!mutex.tryLock()) {
            var acquired = false
            try {
                _queued.update { it + request }
                reflect()
                onWaiting()
                mutex.lock()
                acquired = true
            } finally {
                _queued.update { it.dropFirst(request) }
                reflect()
                if (!acquired) settleAbandoned()
            }
        }
        try {
            return block()
        } finally {
            mutex.unlock()
        }
    }

    /** 后台静默指令：照旧排队等闸门，但不进等待队列，也不打扰界面。 */
    suspend fun <T> silent(block: suspend () -> Outcome<T>): Outcome<T> = mutex.withLock { block() }

    private fun reflect() {
        val list = _queued.value
        hud.update { cur ->
            when {
                list.isNotEmpty() && !cur.visible -> list.first().waitingHud(list)
                list.isEmpty() && cur.waiting -> HudState()
                else -> cur.copy(queued = list)
            }
        }
    }

    /**
     * 排队中被取消，而后面已经没人接管 HUD：上一条的结束态别一直挂着。
     * 它正常会自己收起；只有「上一条看了一眼队列决定不收，随后这条却被取消」
     * 这一瞬间会漏掉，所以这里兜一下。
     */
    private fun settleAbandoned() {
        val cur = hud.value
        if (cur.visible && !cur.running && !cur.waiting && _queued.value.isEmpty()) hud.value = HudState()
    }

    /** 同一条指令可能被点了两次，每次出队只摘掉自己那一个。 */
    private fun List<ControlRequest>.dropFirst(request: ControlRequest): List<ControlRequest> {
        val i = indexOfFirst { it == request }
        return if (i < 0) this else subList(0, i) + subList(i + 1, size)
    }
}
