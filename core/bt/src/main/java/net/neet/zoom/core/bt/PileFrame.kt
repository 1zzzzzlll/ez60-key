package net.neet.zoom.core.bt

/** 充电桩上报的枪状态。 */
enum class ConnectorState(val label: String) {
    UNKNOWN("状态未知"),
    IDLE("充电枪未连接"),
    READY("已插枪，等待启动"),
    CHARGING("充电中"),
}

data class PileReply(val type: Int, val payload: ByteArray)

/**
 * 均悦充家充桩的蓝牙指令帧：
 *
 * `68 05 00 C0 | 载荷长度 | 00 | 00 00 | 指令码(2 字节) | 载荷 | CRC16`
 *
 * 校验是标准的 CRC-16/MODBUS，算在它前面的全部字节上，低字节在前。
 */
object PileFrame {
    private const val HEAD: Byte = 0x68
    private const val CONTROL: Byte = 0xC0.toByte()
    private const val HEADER_SIZE = 10
    private const val CRC_SIZE = 2
    private const val ORDER_ID_SIZE = 12
    private const val PHONE_SIZE = 20

    const val GET_CONNECTOR = 0x3200
    const val CONNECTOR_STATE = 0x3280
    const val START_CHARGE = 0x1100
    const val START_RESULT = 0x1180
    const val STOP_CHARGE = 0x1200
    const val STOP_RESULT = 0x1280
    const val GET_ORDER = 0x3300
    const val ORDER = 0x3380

    /** 家用桩都是单枪，均悦充把枪号写死为 01。 */
    const val GUN: Byte = 1

    fun build(type: Int, payload: ByteArray): ByteArray {
        val frame = ByteArray(HEADER_SIZE + payload.size + CRC_SIZE)
        frame[0] = HEAD
        frame[1] = 0x05
        frame[3] = CONTROL
        frame[4] = payload.size.toByte()
        frame[8] = (type shr 8).toByte()
        frame[9] = type.toByte()
        payload.copyInto(frame, HEADER_SIZE)
        val crc = crc16(frame, 0, frame.size - CRC_SIZE)
        frame[frame.size - 2] = crc.toByte()
        frame[frame.size - 1] = (crc shr 8).toByte()
        return frame
    }

    fun crc16(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var crc = 0xFFFF
        for (i in offset until offset + length) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    fun connectorState(): ByteArray = build(GET_CONNECTOR, byteArrayOf(GUN))

    fun currentOrder(): ByteArray = build(GET_ORDER, ByteArray(0))

    /** 不设结束时间和电量上限，何时停止由车决定。 */
    fun start(epochSeconds: Long, phone: String): ByteArray {
        val payload = ByteArray(22 + PHONE_SIZE) { 0xFF.toByte() }
        payload[7] = 0
        payload[8] = 0
        payload[9] = GUN
        writeField(payload, 10, 12, epochSeconds.toString().toByteArray(Charsets.US_ASCII))
        // 均悦充写的是「ASCII 码的十进制写法」再当成十六进制读，例如 '3' 的 ASCII 是 51，写进帧里是 0x51。
        val digits = phone.filter(Char::isDigit).take(PHONE_SIZE)
        writeField(
            payload,
            22,
            PHONE_SIZE,
            ByteArray(digits.length) {
                val code = digits[it].code
                (((code / 10) shl 4) or (code % 10)).toByte()
            },
        )
        return build(START_CHARGE, payload)
    }

    fun stop(orderId: String): ByteArray {
        val payload = ByteArray(ORDER_ID_SIZE + 1) { 0xFF.toByte() }
        writeField(payload, 0, ORDER_ID_SIZE, orderId.toByteArray(Charsets.US_ASCII))
        payload[ORDER_ID_SIZE] = GUN
        return build(STOP_CHARGE, payload)
    }

    /** 原始值 1、4 空闲；2、3 已插枪；5、6 充电中，其余按未知处理。 */
    fun connectorState(reply: PileReply): ConnectorState {
        val raw = reply.payload.getOrNull(1)?.toInt()?.and(0xFF) ?: return ConnectorState.UNKNOWN
        return when (raw) {
            1, 4 -> ConnectorState.IDLE
            2, 3 -> ConnectorState.READY
            5, 6 -> ConnectorState.CHARGING
            else -> ConnectorState.UNKNOWN
        }
    }

    fun startAccepted(reply: PileReply): Boolean = accepted(reply)

    fun stopAccepted(reply: PileReply): Boolean = accepted(reply)

    private fun accepted(reply: PileReply): Boolean = reply.payload.firstOrNull()?.toInt() == 0

    fun orderId(reply: PileReply): String {
        val bytes = reply.payload.copyOfRange(0, minOf(ORDER_ID_SIZE, reply.payload.size))
        return bytes.takeWhile { it != 0xFF.toByte() }.toByteArray().toString(Charsets.US_ASCII)
    }

    private fun writeField(payload: ByteArray, offset: Int, size: Int, bytes: ByteArray) {
        bytes.copyOfRange(0, minOf(bytes.size, size)).copyInto(payload, offset)
    }
}

/** 桩的应答可能拆成多段通知到达，在这里攒成完整的帧。 */
class PileRxBuffer {
    private var data = ByteArray(0)
    private var size = 0

    fun feed(bytes: ByteArray): List<PileReply> {
        if (size + bytes.size > data.size) {
            data = data.copyOf(maxOf(size + bytes.size, data.size * 2))
        }
        bytes.copyInto(data, size)
        size += bytes.size
        val replies = mutableListOf<PileReply>()
        var start = 0
        while (size - start >= 10) {
            val length = 10 + (data[start + 4].toInt() and 0xFF) + 2
            val framed = data[start] == 0x68.toByte() &&
                data[start + 1] == 0x05.toByte() &&
                data[start + 2] == 0.toByte() &&
                data[start + 3] == 0xC0.toByte()
            if (framed && size - start < length) break
            if (framed && crcMatches(start, length)) {
                val type = ((data[start + 8].toInt() and 0xFF) shl 8) or (data[start + 9].toInt() and 0xFF)
                replies += PileReply(type, data.copyOfRange(start + 10, start + length - 2))
                start += length
            } else {
                start++
            }
        }
        if (start > 0) {
            data.copyInto(data, 0, start, size)
            size -= start
        }
        return replies
    }

    private fun crcMatches(start: Int, length: Int): Boolean {
        val expected = (data[start + length - 2].toInt() and 0xFF) or
            ((data[start + length - 1].toInt() and 0xFF) shl 8)
        return PileFrame.crc16(data, start, length - 2) == expected
    }
}
