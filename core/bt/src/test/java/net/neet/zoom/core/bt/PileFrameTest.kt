package net.neet.zoom.core.bt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PileFrameTest {

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02X".format(it) }

    @Test
    fun `查询枪状态和当前订单的指令与均悦充生成的一致`() {
        assertEquals("680500C001000000320001BE0A", hex(PileFrame.connectorState()))
        assertEquals("680500C000000000330019FF", hex(PileFrame.currentOrder()))
    }

    @Test
    fun `启动充电指令与均悦充生成的一致`() {
        val noPhone =
            "680500C02A0000001100FFFFFFFFFFFFFF00000131373637363531363030" +
                "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF0CA1"
        assertEquals(noPhone, hex(PileFrame.start(epochSeconds = 1_767_651_600L, phone = "")))

        val withPhone =
            "680500C02A0000001100FFFFFFFFFFFFFF00000131373637363531363030" +
                "FFFF4951564950515253545556FFFFFFFFFFFFFFFFFFCC7A"
        assertEquals(withPhone, hex(PileFrame.start(epochSeconds = 1_767_651_600L, phone = "138 1234 5678")))
    }

    @Test
    fun `停止充电指令与均悦充生成的一致`() {
        val expected = "680500C00D000000120041314232433344344535FFFF011136"
        assertEquals(expected, hex(PileFrame.stop("A1B2C3D4E5")))
    }

    @Test
    fun `应答帧分段到达也能拼起来并取出指令码和载荷`() {
        val frame = PileFrame.build(PileFrame.CONNECTOR_STATE, byteArrayOf(1, 5))
        val buffer = PileRxBuffer()

        assertTrue(buffer.feed(frame.copyOfRange(0, 6)).isEmpty())
        val replies = buffer.feed(frame.copyOfRange(6, frame.size))

        assertEquals(1, replies.size)
        assertEquals(PileFrame.CONNECTOR_STATE, replies[0].type)
        assertEquals("0105", hex(replies[0].payload))
        assertEquals(ConnectorState.CHARGING, PileFrame.connectorState(replies[0]))
    }

    @Test
    fun `校验不对的帧被丢掉 后面紧跟着的正常帧照常取出`() {
        val broken = PileFrame.build(PileFrame.START_RESULT, byteArrayOf(0))
        broken[broken.size - 1] = 0x00
        val good = PileFrame.build(PileFrame.START_RESULT, byteArrayOf(0))
        val buffer = PileRxBuffer()

        val replies = buffer.feed(broken + good)

        assertEquals(1, replies.size)
        assertTrue(PileFrame.startAccepted(replies[0]))
    }

    @Test
    fun `枪状态原始值按均悦充的对照归成四档`() {
        fun state(vararg raw: Int): List<ConnectorState> {
            val buffer = PileRxBuffer()
            return raw.flatMap { r ->
                buffer.feed(PileFrame.build(PileFrame.CONNECTOR_STATE, byteArrayOf(1, r.toByte())))
            }.map { PileFrame.connectorState(it) }
        }

        assertEquals(listOf(ConnectorState.IDLE, ConnectorState.IDLE), state(1, 4))
        assertEquals(listOf(ConnectorState.READY, ConnectorState.READY), state(2, 3))
        assertEquals(listOf(ConnectorState.CHARGING, ConnectorState.CHARGING), state(5, 6))
        assertEquals(listOf(ConnectorState.UNKNOWN, ConnectorState.UNKNOWN), state(0, 9))
    }

    @Test
    fun `从订单应答里取出订单号 启动和停止应答按首字节判断`() {
        val payload = "A1B2C3D4".toByteArray(Charsets.US_ASCII).let { it + ByteArray(38 - it.size) { 0xFF.toByte() } }
        val order = PileRxBuffer().feed(PileFrame.build(PileFrame.ORDER, payload)).single()

        assertEquals("A1B2C3D4", PileFrame.orderId(order))
        assertTrue(PileFrame.stopAccepted(PileReply(PileFrame.STOP_RESULT, byteArrayOf(0))))
        assertTrue(!PileFrame.startAccepted(PileReply(PileFrame.START_RESULT, byteArrayOf(2))))
    }
}
