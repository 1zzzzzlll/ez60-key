package net.neet.zoom.core.control

import net.neet.zoom.core.model.ControlCmd
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 等车端回报的时长。
 *
 * 守的是：实测遮阳帘的开合指令下发后，网关要到 60 秒左右才不再把它算作在途，
 * 按其它指令的时长收工，只能等到一句「车辆可能未联网或休眠」，真正的结果还没出来。
 */
class AckWaitTest {

    @Test
    fun `遮阳帘开合的车端回报慢 要等得比一分钟更久`() {
        assertTrue(ackWaitMs(ControlCmd.OpenDormer) >= 70_000L)
        assertTrue(ackWaitMs(ControlCmd.CloseDormer) >= 70_000L)
    }

    @Test
    fun `其它指令保持原有的等待时长`() {
        val normal = ackWaitMs(ControlCmd.LockDoor)
        assertEquals(normal, ackWaitMs(ControlCmd.OpenAir))
        assertEquals(normal, ackWaitMs(ControlCmd.SetSentryMode))
        assertTrue(normal in 32_000L..40_000L, "普通指令等待 $normal 毫秒")
    }
}
