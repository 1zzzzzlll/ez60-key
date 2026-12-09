package net.neet.zoom.core.control

import net.neet.zoom.core.common.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 控车回执状态的判定。
 *
 * 守的是：车端收了指令却一直不执行时，服务端最后会把它判成超时并附一句说明，
 * 这句要原样给用户；以前「超时」不在终态里，只能等轮询耗尽后报「车辆可能未联网或休眠」。
 */
class AckOutcomeTest {

    @Test
    fun `服务端判超时时给出服务端原话`() {
        val desc = "车辆可能处于信号不稳定地区，激活车辆失败"

        val out = ackOutcome("Timeout", desc)

        assertEquals(Outcome.Err(desc), out)
    }

    @Test
    fun `超时没有说明时给一句兜底`() {
        val out = ackOutcome("timeout", "")

        assertTrue(out is Outcome.Err)
        assertTrue((out as Outcome.Err).message.isNotBlank())
    }

    @Test
    fun `还在执行的状态继续等`() {
        for (handle in listOf("runing", "running", "initialized", "init", "", "Init")) {
            assertNull(ackOutcome(handle, ""), handle)
        }
    }

    @Test
    fun `执行完成与执行失败`() {
        assertEquals(Outcome.Ok(Unit), ackOutcome("Completed", ""))
        assertEquals(Outcome.Err("车门未关"), ackOutcome("RunFailure", "车门未关"))
        assertEquals(Outcome.Err("车辆拒绝"), ackOutcome("failed", ""))
    }

    @Test
    fun `已处于目标状态算成功`() {
        assertEquals(Outcome.Ok(Unit), ackOutcome("runfailure", "车辆已处于目标状态"))
    }
}
