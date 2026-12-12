package net.neet.zoom.core.common

import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals

class FriendlyErrorTest {
    @Test
    fun `协程取消映射为已取消而不是网络错误`() {
        val e = CancellationException("r0 was cancelled")
        assertEquals("已取消", friendlyMessage("r0 was cancelled", e))
        assertEquals("已取消", friendlyMessage(e))
    }
}
