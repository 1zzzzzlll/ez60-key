package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 控车排队的文案与等待态。
 *
 * 守的是：上一条没跑完时，后一条要让用户看得见自己在等、等的是哪几条。
 */
class ControlQueueTest {

    private val air = ControlRequest(ControlCmd.OpenAir)
    private val window = ControlRequest(ControlCmd.CloseWindow)

    @Test
    fun `没有排队时没有文案`() {
        assertEquals("", queuedLabel(emptyList()))
    }

    @Test
    fun `一条时点名那一条`() {
        assertEquals("等待执行：开空调", queuedLabel(listOf(air)))
    }

    @Test
    fun `两条时按先后列出`() {
        assertEquals("等待执行：开空调 → 关车窗", queuedLabel(listOf(air, window)))
    }

    @Test
    fun `三条及以上只报头一条和总数`() {
        val queued = listOf(air, window, ControlRequest(ControlCmd.SetSentryMode))
        assertEquals("等待执行：开空调 等 3 项", queuedLabel(queued))
    }

    @Test
    fun `等待态不显示进度 只说明在等前一条`() {
        val hud = air.waitingHud(listOf(air))

        assertTrue(hud.visible)
        assertTrue(hud.waiting)
        assertTrue(hud.running)
        assertFalse(hud.failed)
        assertFalse(hud.done)
        assertEquals("开空调 · 等待执行", hud.title)
        assertEquals("上一条指令未完成，完成后自动执行", hud.subtitle)
        assertEquals(listOf(air), hud.queued)
    }
}
