package net.neet.zoom.core.control

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ControlChannel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 控车闸门的回归。
 *
 * 守的是：上一条没跑完时，后一条不能丢、不能硬闯，得让用户看见它在等，
 * 并且前一条一结束（无论成败）就自动接上；等的时候被取消也不能把闸门堵死。
 */
class ControlGateTest {

    private val hud = MutableStateFlow(HudState())
    private val gate = ControlGate(hud)
    private val lock = ControlRequest(ControlCmd.LockDoor)
    private val air = ControlRequest(ControlCmd.OpenAir)
    private val window = ControlRequest(ControlCmd.CloseWindow)

    /** 等到条件成立。谁先跑到不该由测试去猜，所以轮询，不靠固定次数的 yield。 */
    private suspend fun until(what: String, cond: () -> Boolean) {
        val ok = withTimeoutOrNull(5_000) {
            while (!cond()) delay(10)
            true
        } ?: false
        if (!ok) fail("超时：$what")
    }

    @Test
    fun `空闲时直接执行 不提示排队`() = runBlocking {
        var prompts = 0

        val out = gate.enter(air, { prompts++ }) { Outcome.Ok(ControlChannel.Ble) }

        assertEquals(Outcome.Ok(ControlChannel.Ble), out)
        assertEquals(0, prompts)
        assertTrue(gate.queued.isEmpty())
        assertFalse(gate.isBusy)
    }

    @Test
    fun `上一条没跑完时后一条提示并排队 前一条结束后自动执行`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val ran = mutableListOf<String>()
        val first = launch { gate.enter(lock, {}) { release.await(); ran += "lock"; Outcome.Ok(Unit) } }
        until("第一条拿到闸门") { gate.isBusy }

        var prompts = 0
        val second = launch { gate.enter(air, { prompts++ }) { ran += "air"; Outcome.Ok(Unit) } }
        until("第二条排进队列") { gate.queued.isNotEmpty() }

        assertEquals(listOf(air), gate.queued)
        assertEquals(1, prompts)
        assertEquals(emptyList<String>(), ran)

        release.complete(Unit)
        joinAll(first, second)

        assertEquals(listOf("lock", "air"), ran)
        assertTrue(gate.queued.isEmpty())
        assertFalse(gate.isBusy)
    }

    @Test
    fun `排队的按先后顺序执行 每条拿到自己的结果`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val ran = mutableListOf<String>()
        val first = launch { gate.enter(lock, {}) { release.await(); ran += "lock"; Outcome.Ok(Unit) } }
        until("第一条拿到闸门") { gate.isBusy }
        val second = async { gate.enter(air, {}) { ran += "air"; Outcome.Err("车辆拒绝") } }
        until("第二条排进队列") { gate.queued.size == 1 }
        val third = async { gate.enter(window, {}) { ran += "window"; Outcome.Ok(Unit) } }
        until("第三条排进队列") { gate.queued.size == 2 }

        assertEquals(listOf(air, window), gate.queued)

        release.complete(Unit)
        joinAll(first, second, third)

        assertEquals(listOf("lock", "air", "window"), ran)
        assertEquals(Outcome.Err("车辆拒绝"), second.await())
        assertEquals(Outcome.Ok(Unit), third.await())
    }

    @Test
    fun `前一条失败 后一条照样自动执行`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val first = async { gate.enter(lock, {}) { release.await(); Outcome.Err("车辆拒绝") } }
        until("第一条拿到闸门") { gate.isBusy }
        val second = async { gate.enter(air, {}) { Outcome.Ok(Unit) } }
        until("第二条排进队列") { gate.queued.isNotEmpty() }

        release.complete(Unit)

        assertEquals(Outcome.Err("车辆拒绝"), first.await())
        assertEquals(Outcome.Ok(Unit), second.await())
    }

    @Test
    fun `排队时被取消就出队 不堵死后面的指令`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val ran = mutableListOf<String>()
        val first = launch { gate.enter(lock, {}) { release.await(); ran += "lock"; Outcome.Ok(Unit) } }
        until("第一条拿到闸门") { gate.isBusy }
        val second = launch { gate.enter(air, {}) { ran += "air"; Outcome.Ok(Unit) } }
        until("第二条排进队列") { gate.queued.isNotEmpty() }

        second.cancelAndJoin()

        assertTrue(gate.queued.isEmpty())
        val third = async { gate.enter(window, {}) { ran += "window"; Outcome.Ok(Unit) } }
        release.complete(Unit)
        joinAll(first, third)

        assertEquals(listOf("lock", "window"), ran)
        assertFalse(gate.isBusy)
        val fourth = async { gate.enter(air, {}) { ran += "air"; Outcome.Ok(Unit) } }
        assertEquals(Outcome.Ok(Unit), fourth.await())
        assertEquals(listOf("lock", "window", "air"), ran)
    }

    @Test
    fun `有指令在展示时只在下面追加等待行`() = runBlocking {
        hud.value = HudState(visible = true, title = "锁车 · 云端控车", running = true)
        val release = CompletableDeferred<Unit>()
        val first = launch { gate.enter(lock, {}) { release.await(); Outcome.Ok(Unit) } }
        until("第一条拿到闸门") { gate.isBusy }
        val second = launch { gate.enter(air, {}) { Outcome.Ok(Unit) } }
        until("第二条排进队列") { gate.queued.isNotEmpty() }

        assertEquals("锁车 · 云端控车", hud.value.title)
        assertEquals(listOf(air), hud.value.queued)

        release.complete(Unit)
        joinAll(first, second)

        assertEquals(emptyList<ControlRequest>(), hud.value.queued)
    }

    @Test
    fun `没有前台指令在展示时把 HUD 亮成等待执行`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val quiet = launch { gate.silent { release.await(); Outcome.Ok(Unit) } }
        until("静默指令拿到闸门") { gate.isBusy }
        val second = launch {
            gate.enter(air, {}) {
                hud.value = HudState(visible = true, title = "开空调 · 云端控车", running = true)
                Outcome.Ok(Unit)
            }
        }
        until("HUD 进入等待态") { hud.value.waiting }

        assertEquals("开空调 · 等待执行", hud.value.title)
        assertEquals("上一条指令未完成，完成后自动执行", hud.value.subtitle)
        assertTrue(hud.value.visible)
        assertEquals(listOf(air), hud.value.queued)

        release.complete(Unit)
        joinAll(quiet, second)

        assertEquals("开空调 · 云端控车", hud.value.title)
        assertFalse(hud.value.waiting)
    }

    @Test
    fun `排队的被取消且后面没人时收起等待态`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val quiet = launch { gate.silent { release.await(); Outcome.Ok(Unit) } }
        until("静默指令拿到闸门") { gate.isBusy }
        val second = launch { gate.enter(air, {}) { Outcome.Ok(Unit) } }
        until("HUD 进入等待态") { hud.value.waiting }

        second.cancelAndJoin()

        assertEquals(HudState(), hud.value)
        release.complete(Unit)
        quiet.join()
    }

    @Test
    fun `等待中被取消后不留上一条的结束态`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val first = launch {
            gate.enter(lock, {}) {
                // 上一条已经摆出结束态，只是为了让人看清而多停留一会儿
                hud.value = HudState(visible = true, title = "锁车", done = true)
                release.await()
                Outcome.Ok(Unit)
            }
        }
        until("第一条摆出结束态") { hud.value.done }
        val second = launch { gate.enter(air, {}) { Outcome.Ok(Unit) } }
        until("第二条排进队列") { gate.queued.isNotEmpty() }

        second.cancelAndJoin()

        assertEquals(HudState(), hud.value)
        release.complete(Unit)
        first.join()
    }

    @Test
    fun `静默指令只等闸门 不进队列不打扰界面`() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val ran = mutableListOf<String>()
        val first = launch { gate.silent { release.await(); ran += "silent1"; Outcome.Ok(Unit) } }
        until("第一条静默指令拿到闸门") { gate.isBusy }
        val second = launch { gate.silent { ran += "silent2"; Outcome.Ok(Unit) } }
        delay(50)

        assertTrue(gate.queued.isEmpty())
        assertEquals(HudState(), hud.value)

        release.complete(Unit)
        joinAll(first, second)

        assertEquals(listOf("silent1", "silent2"), ran)
    }
}
