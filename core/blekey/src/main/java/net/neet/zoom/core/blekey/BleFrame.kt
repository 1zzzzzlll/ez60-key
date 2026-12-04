package net.neet.zoom.core.blekey

import java.nio.ByteBuffer

/**
 * 数字钥匙 BLE 文本帧编解码。
 *
 * 帧 = `5A` + 长度(2, = body+2) + 标志位(1) + 分包序号(1) + body + CRC16(2)
 */
internal object BleFrame {
    const val SOF = 0x5A.toByte()

    const val DIRECTION_REQUEST = 0x10
    const val DIRECTION_RESPONSE = 0x00
    const val ENCRYPT_NO = 0x00
    const val ENCRYPT_YES = 0x08

    const val SUBPACKAGE_ALL = 0
    const val SUBPACKAGE_START = 1
    const val SUBPACKAGE_CENTER = 2
    const val SUBPACKAGE_END = 3

    const val MSG_AUTH = 1
    const val MSG_COMMAND = 2
    const val MSG_NOTIFICATION = 3

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun bytes(hex: String): ByteArray {
        val clean = hex.filter { !it.isWhitespace() }
        require(clean.length % 2 == 0) { "hex 长度必须是偶数: $hex" }
        return ByteArray(clean.length / 2) {
            ((Character.digit(clean[it * 2], 16) shl 4) or Character.digit(clean[it * 2 + 1], 16)).toByte()
        }
    }

    /** 大端定长字节数组。 */
    fun intBytes(value: Int, size: Int): ByteArray {
        val out = ByteArray(size)
        for (i in 0 until size) out[size - 1 - i] = ((value ushr (i * 8)) and 0xFF).toByte()
        return out
    }

    /** 整段按大端无符号整数解析。 */
    fun toInt(bytes: ByteArray): Int {
        var v = 0
        for (b in bytes) v = (v shl 8) or (b.toInt() and 0xFF)
        return v
    }

    fun concat(vararg parts: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(parts.sumOf { it.size })
        parts.forEach(buf::put)
        return buf.array()
    }

    /**
     * 字节交换变种的 CRC16-CCITT；
     * **不要**换成标准 CRC16-CCITT/XMODEM 实现，校验位会对不上。
     */
    fun crc16(data: ByteArray): Int {
        var crc = 0xFFFF
        for (b in data) {
            var x = (b.toInt() and 0xFF) xor (((crc shl 8) or (crc ushr 8)) and 0xFFFF)
            x = x xor ((x and 0xFF) shr 4)
            x = x xor ((x shl 12) and 0xFFFF)
            crc = x xor (((x and 0xFF) shl 5) and 0xFFFF)
        }
        return crc and 0xFFFF
    }

    /** TLV 编码：长度 <127 单字节，<=255 用 `81 LL`，更长用 `80` + 值 + `0000`。 */
    fun tlv(type: ByteArray, value: ByteArray): ByteArray {
        val len = value.size
        return when {
            len < 127 -> concat(type, byteArrayOf(len.toByte()), value)
            len <= 255 -> concat(type, byteArrayOf(0x81.toByte(), len.toByte()), value)
            else -> concat(type, byteArrayOf(0x80.toByte()), value, byteArrayOf(0, 0))
        }
    }

    fun tlv(typeHex: String, value: ByteArray): ByteArray = tlv(bytes(typeHex), value)

    fun tlv(typeHex: String, valueHex: String): ByteArray = tlv(bytes(typeHex), bytes(valueHex))

    /** 响应状态 TLV：`00 01 <status>`。 */
    fun status(code: Int): ByteArray = tlv("00", intBytes(code, 1))

    /** 返回 (值, 剩余)，类型不匹配时抛异常。 */
    fun parseTlv(typeHex: String, data: ByteArray): Pair<ByteArray, ByteArray> {
        val type = bytes(typeHex)
        require(data.size > type.size) { "TLV 太短" }
        require(data.copyOfRange(0, type.size).contentEquals(type)) {
            "TLV 类型不符，期望 $typeHex 实际 ${hex(data.copyOfRange(0, type.size))}"
        }
        val first = data[type.size].toInt() and 0xFF
        val lenSize: Int
        val len: Int
        when {
            first == 0x81 -> {
                lenSize = 2
                len = data[type.size + 1].toInt() and 0xFF
            }
            first == 0x80 -> {
                // 不定长：值以 00 00 结尾，终止符不算在值里。
                var i = type.size + 1
                var count = 0
                while (i + 1 < data.size && !(data[i] == 0.toByte() && data[i + 1] == 0.toByte())) {
                    count++
                    i++
                }
                lenSize = 1
                len = count
                val start = type.size + lenSize
                return data.copyOfRange(start, start + len) to
                    data.copyOfRange((start + len + 2).coerceAtMost(data.size), data.size)
            }
            first >= 0x80 -> error("TLV 长度非法: $first")
            else -> {
                lenSize = 1
                len = first
            }
        }
        val start = type.size + lenSize
        val end = start + len
        require(end <= data.size) { "TLV 长度越界" }
        return data.copyOfRange(start, end) to data.copyOfRange(end, data.size)
    }

    /** AES 分组填充：补 `80`，再补 `00` 到 16 的整数倍。 */
    fun padForAes(data: ByteArray): ByteArray {
        val withMark = concat(data, byteArrayOf(0x80.toByte()))
        val pad = 16 - (withMark.size % 16)
        return if (pad == 16) withMark else concat(withMark, ByteArray(pad))
    }

    fun header(bodySize: Int, direction: Int, encrypt: Int, response: Int, subpackage: Int, fsn: Int): ByteArray =
        concat(
            byteArrayOf(SOF),
            intBytes(bodySize + 2, 2),
            intBytes(direction or encrypt or response or subpackage, 1),
            intBytes(fsn, 1),
        )

    /** 单帧：头 + body + CRC(头+body)。 */
    fun single(body: ByteArray, direction: Int, encrypt: Int, subpackage: Int, fsn: Int): ByteArray {
        val head = header(body.size, direction, encrypt, 0, subpackage, fsn)
        val crc = intBytes(crc16(concat(head, body)), 2)
        return concat(head, body, crc)
    }

    /** BLE 文本帧分包：单包上限 `mtuSize - 5 - 2`。 */
    fun split(body: ByteArray, direction: Int, encrypt: Int, mtuSize: Int): List<ByteArray> {
        if (body.size + 5 + 2 <= mtuSize) {
            return listOf(single(body, direction, encrypt, SUBPACKAGE_ALL, 0))
        }
        val chunk = (mtuSize - 5 - 2).coerceAtLeast(1)
        val count = (body.size + chunk - 1) / chunk
        return (0 until count).map { i ->
            val flag = when {
                i == 0 -> SUBPACKAGE_START
                i == count - 1 -> SUBPACKAGE_END
                else -> SUBPACKAGE_CENTER
            }
            single(body.copyOfRange(i * chunk, minOf((i + 1) * chunk, body.size)), direction, encrypt, flag, i)
        }
    }

    data class Head(
        val direction: Int,
        val encrypt: Int,
        val response: Int,
        val subpackage: Int,
        val fsn: Int,
        val header: ByteArray,
        val body: ByteArray,
        val checkSum: ByteArray,
    ) {
        fun crcOk(): Boolean = intBytes(crc16(concat(header, body)), 2).contentEquals(checkSum)
    }

    fun parseHead(data: ByteArray): Head? {
        if (data.size < 9 || data[0] != SOF) return null
        val declared = toInt(data.copyOfRange(1, 3))
        val flags = data[3].toInt()
        val bodyEnd = declared - 2 + 5
        if (bodyEnd > data.size || bodyEnd < 5) return null
        return Head(
            direction = flags and 0x10,
            encrypt = flags and 0x08,
            response = flags and 0x04,
            subpackage = flags and 0x03,
            fsn = data[4].toInt() and 0xFF,
            header = data.copyOfRange(0, 5),
            body = data.copyOfRange(5, bodyEnd),
            checkSum = data.copyOfRange(bodyEnd, data.size),
        )
    }
}
