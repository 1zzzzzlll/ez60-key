package net.neet.zoom.core.control

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.neet.zoom.core.common.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「上一条未完成」重发的回归。
 *
 * 守的是：被网关顶回不能当成失败，要提示后转为等待、自动重发；
 * 但只认「上一条没完成」这一种，别的失败照旧立刻返回；也不能无限期地等下去。
 */
class SendWhenPreviousDoneTest {

    private val busy = Outcome.Err("上一个指令还没完成", code = CloudControlImpl.BUSY_CODE)

    @Test
    fun `被顶回就等一等再发 直到车端收下 提示只出一次`() = runBlocking {
        var attempts = 0
        var prompts = 0
        var waits = 0

        val out = sendWhenPreviousDone(
            waitMs = 10_000,
            retryMs = 20,
            attempt = { attempts++; if (attempts < 3) busy else Outcome.Ok("ok") },
            onWaiting = { prompts++ },
            waiting = { waits++ },
        )

        assertEquals(Outcome.Ok("ok"), out)
        assertEquals(3, attempts)
        assertEquals(1, prompts)
        assertEquals(2, waits)
    }

    @Test
    fun `一次就发出去了 不提示也不重发`() = runBlocking {
        var attempts = 0
        var prompts = 0

        val out = sendWhenPreviousDone(10_000, 20, { attempts++; Outcome.Ok(Unit) }, { prompts++ })

        assertEquals(Outcome.Ok(Unit), out)
        assertEquals(1, attempts)
        assertEquals(0, prompts)
    }

    @Test
    fun `不是上一条未完成的失败 原样返回 不重发`() = runBlocking {
        var attempts = 0
        var prompts = 0

        val out = sendWhenPreviousDone(10_000, 20, { attempts++; Outcome.Err("车辆拒绝") }, { prompts++ })

        assertEquals(Outcome.Err("车辆拒绝"), out)
        assertEquals(1, attempts)
        assertEquals(0, prompts)
    }

    @Test
    fun `等满了还没收下 就把最后一次的失败交回去`() = runBlocking {
        var attempts = 0
        var prompts = 0

        val out = sendWhenPreviousDone(60, 20, { attempts++; busy }, { prompts++ })

        assertEquals(busy, out)
        assertTrue(attempts >= 2)
        assertEquals(1, prompts)
    }
}
