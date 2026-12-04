package net.neet.zoom.core.blekey

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import net.neet.zoom.core.common.Diag

/** 下载并解密后的数字钥匙鉴权材料。 */
data class DkKeyMaterial(
    /** 即 `dk/key/register` 注册时使用的 deviceId（MD5 hex）。 */
    val cardSeidHex: String,
    /** `cardInfo` 明文的前 16 字节。 */
    val cardId: ByteArray,
    /** `cardInfoEnc` 用 Keystore 私钥解出来的整段。 */
    val cardInfo: ByteArray,
    /** `dkeyEnc` 解出来的 16 字节 AES 根密钥。 */
    val dKey: ByteArray,
) {
    fun valid(): Boolean =
        cardSeidHex.isNotBlank() && cardId.size == 16 && cardInfo.isNotEmpty() && dKey.size == 16
}

internal sealed interface DkEvent {
    object AuthSuccess : DkEvent
    data class AuthFail(val reason: String) : DkEvent
    data class RkeResult(val code: Int) : DkEvent
}

internal data class DkReaction(
    val writes: List<ByteArray> = emptyList(),
    val events: List<DkEvent> = emptyList(),
)

/**
 * 车端主动发起的鉴权握手 + RKE 收发状态机。
 *
 * 顺序是车先说话：
 * 1. 车发 `messageId=1 commandId=1`，APDU `80 CA 00 00`（GPD）→ 我们回 cardSEID/cardID/cardRnd/cardInfo/密文
 * 2. 车再发 APDU `80 80 00 00`（AUTH）→ 校验 ATC 与 cardRnd，回 sha256(readerRnd TLV) 密文
 * 3. 车发 `messageId=3 commandId=2` 类型 `02`，值首字节 0 表示安全通道建好 → 此时才算连上
 *
 * 链路不走 SELECT，state 0 直接进 GPD。
 */
internal class DkAuthSession(private val material: DkKeyMaterial) {

    @Volatile
    var mtuSize: Int = 20

    private val multi = mutableListOf<ByteArray>()

    private var state = STATE_UNDEFINED
    private var readerRnd: ByteArray? = null
    private var cardRnd: ByteArray? = null
    private var sessionKey: ByteArray? = null
    private var sessionIv: ByteArray? = null
    private var cardAtc = 0
    private var rkeCounter = 0

    val authed: Boolean get() = state == STATE_SUCCESS

    fun reset() {
        state = STATE_UNDEFINED
        cardAtc = 0
        multi.clear()
    }

    /** RKE 请求体：`61` TLV 里塞计数器和 32 位控车码，方向 16、加密 8。 */
    fun rkeWrites(code: Long): List<ByteArray> {
        rkeCounter += 1
        val payload = BleFrame.tlv(
            RKE_REQUEST,
            BleFrame.concat(
                BleFrame.tlv("01", BleFrame.intBytes(rkeCounter, 4)),
                BleFrame.tlv("02", longBytes(code, 4)),
            ),
        )
        val body = BleFrame.concat(byteArrayOf(BleFrame.MSG_COMMAND.toByte(), 3), payload)
        return encryptedWrites(body)
    }

    /** 收到一段 GATT 通知。返回要回写的帧和要上抛的事件。 */
    fun onData(raw: ByteArray): DkReaction {
        val head = BleFrame.parseHead(raw) ?: return DkReaction()
        if (!head.crcOk()) {
            multi.clear()
            return DkReaction(writes = plainWrites(1, 1, BleFrame.status(STATUS_CRC_ERROR)))
        }
        if (head.subpackage == BleFrame.SUBPACKAGE_START || head.subpackage == BleFrame.SUBPACKAGE_CENTER) {
            if (head.subpackage > multi.size) multi.add(head.body) else multi.add(head.fsn, head.body)
            return DkReaction()
        }
        var body = head.body
        if (head.subpackage == BleFrame.SUBPACKAGE_END) {
            if (head.fsn != multi.size) {
                multi.clear()
                return DkReaction(writes = plainWrites(1, 1, BleFrame.status(STATUS_SUBPACKAGE_ERROR)))
            }
            multi.add(body)
            body = BleFrame.concat(*multi.toTypedArray())
            multi.clear()
        }
        if (head.encrypt == BleFrame.ENCRYPT_YES) {
            // 允许 state=3（AUTH 已回、等车端确认）时就解密，否则安全通道确认帧本身无法读取。
            if (state != STATE_AUTH_SENT && state != STATE_SUCCESS) {
                multi.clear()
                return DkReaction(writes = plainWrites(1, 1, BleFrame.status(STATUS_NO_SECURE_CHANNEL)))
            }
            body = runCatching { decrypt(body) }.getOrElse {
                Diag.w(TAG, "解密失败", it)
                return DkReaction()
            }
        }
        if (body.size < 2) return DkReaction()
        val messageId = body[0].toInt() and 0xFF
        val commandId = body[1].toInt() and 0xFF
        val payload = body.copyOfRange(2, body.size)
        return when (messageId) {
            BleFrame.MSG_AUTH -> handleAuth(head.direction, messageId, commandId, payload)
            BleFrame.MSG_COMMAND -> handleCommand(head.direction, payload)
            BleFrame.MSG_NOTIFICATION -> handleNotification(messageId, commandId, payload)
            else -> DkReaction(writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_MESSAGE_ID)))
        }
    }

    // region 鉴权

    private fun handleAuth(direction: Int, messageId: Int, commandId: Int, payload: ByteArray): DkReaction {
        if (direction == BleFrame.DIRECTION_RESPONSE) return DkReaction()
        if (commandId != 1) {
            return DkReaction(writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_COMMAND_ID)))
        }
        if (payload.size < 2 || (payload[0].toInt() and 0xFF) != 1) {
            return DkReaction(writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_TYPE)))
        }
        val len = payload[1].toInt() and 0xFF
        if (payload.size < len + 2) {
            return DkReaction(writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_DATA)))
        }
        val apdu = payload.copyOfRange(2, len + 2)
        return when (state) {
            STATE_UNDEFINED -> runCatching { gpdReply(apdu) }.fold(
                onSuccess = {
                    state = STATE_GPD_SENT
                    DkReaction(writes = plainWrites(messageId, commandId, it))
                },
                onFailure = {
                    Diag.e(TAG, "GPD 失败", it)
                    state = STATE_UNDEFINED
                    DkReaction(
                        writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_DATA)),
                        events = listOf(DkEvent.AuthFail("钥匙鉴权失败（GPD）")),
                    )
                },
            )
            STATE_GPD_SENT -> runCatching { authReply(apdu) }.fold(
                onSuccess = {
                    state = STATE_AUTH_SENT
                    DkReaction(writes = plainWrites(messageId, commandId, it))
                },
                onFailure = {
                    Diag.e(TAG, "AUTH 失败", it)
                    state = STATE_UNDEFINED
                    DkReaction(
                        writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_DATA)),
                        events = listOf(DkEvent.AuthFail("钥匙鉴权失败（AUTH）")),
                    )
                },
            )
            else -> DkReaction()
        }
    }

    /** 解析 GPD 帧：APDU 头 `80 CA 00 00`，之后 1 字节长度再跟 TLV。 */
    private fun gpdReply(apdu: ByteArray): ByteArray {
        val value = apduValue(apdu, GPD_TYPE)
        val (_, afterReaderId) = BleFrame.parseTlv("9F1E", value)
        val (rnd, afterRnd) = BleFrame.parseTlv("9F37", afterReaderId)
        val (readerKeyParameter, _) = BleFrame.parseTlv("9F0C", afterRnd)
        readerRnd = rnd

        val myRnd = ByteArray(8).also(SecureRandom()::nextBytes)
        cardRnd = myRnd

        // 会话密钥 = AES(dKey, iv=readerKeyParameter, readerRnd+cardRnd+readerKeyParameter) 的末 16 字节
        val derived = aes(
            Cipher.ENCRYPT_MODE,
            material.dKey,
            readerKeyParameter,
            BleFrame.padForAes(BleFrame.concat(rnd, myRnd, readerKeyParameter)),
        )
        val key = derived.copyOfRange((derived.size - 16).coerceAtLeast(0), derived.size)
        sessionKey = key
        sessionIv = BleFrame.concat(rnd, myRnd)

        cardAtc += 1
        val encrypted = aes(
            Cipher.ENCRYPT_MODE,
            key,
            sessionIv!!,
            BleFrame.padForAes(
                BleFrame.concat(
                    BleFrame.tlv("9F36", BleFrame.intBytes(cardAtc, 4)),
                    BleFrame.tlv("9F37", rnd),
                ),
            ),
        )
        val gpd = BleFrame.tlv(
            "77",
            BleFrame.concat(
                BleFrame.tlv("5A", BleFrame.bytes(material.cardSeidHex)),
                BleFrame.tlv("9F3B", material.cardId),
                BleFrame.tlv("9F3E", myRnd),
                BleFrame.tlv("9F05", material.cardInfo),
                BleFrame.tlv("73", encrypted),
            ),
        )
        return responsePayload(BleFrame.concat(gpd, BleFrame.bytes(STATUS_OK_SW)))
    }

    /** 解析 AUTH 帧：APDU 头 `80 80 00 00`。 */
    private fun authReply(apdu: ByteArray): ByteArray {
        val value = apduValue(apdu, AUTH_TYPE)
        val key = sessionKey ?: error("会话密钥缺失")
        val iv = sessionIv ?: error("会话 IV 缺失")
        val rnd = readerRnd ?: error("readerRnd 缺失")
        val (cardAuth, _) = BleFrame.parseTlv("77", value)
        val plain = aes(Cipher.DECRYPT_MODE, key, iv, cardAuth)
        val (atc, afterAtc) = BleFrame.parseTlv("9F36", plain)
        require(atc.contentEquals(BleFrame.intBytes(cardAtc, 4))) { "ATC 不符" }
        val (echoRnd, _) = BleFrame.parseTlv("9F3E", afterAtc)
        require(echoRnd.contentEquals(cardRnd)) { "cardRnd 不符" }

        val digest = MessageDigest.getInstance("SHA-256").digest(BleFrame.tlv("9F37", rnd))
        val encrypted = aes(Cipher.ENCRYPT_MODE, key, iv, BleFrame.padForAes(digest))
        return responsePayload(
            BleFrame.concat(BleFrame.tlv("77", encrypted), BleFrame.bytes(STATUS_OK_SW)),
        )
    }

    /** 解析 APDU：4 字节 APDU 头 + 1 字节 Lc + 数据。 */
    private fun apduValue(apdu: ByteArray, type: ByteArray): ByteArray {
        require(apdu.size > type.size) { "APDU 太短" }
        require(apdu.copyOfRange(0, type.size).contentEquals(type)) {
            "APDU 类型不符: ${BleFrame.hex(apdu.copyOfRange(0, minOf(type.size, apdu.size)))}"
        }
        val lc = apdu[type.size].toInt() and 0xFF
        val start = type.size + 1
        require(start + lc <= apdu.size) { "APDU 长度越界" }
        return apdu.copyOfRange(start, start + lc)
    }

    /** 拼装响应载荷：状态 TLV + `01` TLV。 */
    private fun responsePayload(data: ByteArray): ByteArray =
        BleFrame.concat(BleFrame.status(0), BleFrame.tlv("01", data))

    // endregion

    // region 通知 / 指令回执

    private fun handleNotification(messageId: Int, commandId: Int, payload: ByteArray): DkReaction {
        if (payload.isEmpty()) return DkReaction()
        val typeHex = "%02X".format(payload[0])
        if (commandId == 3) {
            // 标定数据 / 车端日志上报：回复成功即可，不阻塞控车。
            return DkReaction(writes = encryptedWrites(bodyOf(3, 3, BleFrame.status(0))))
        }
        if (commandId != 2) {
            return DkReaction(writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_COMMAND_ID)))
        }
        if (typeHex != "02") return DkReaction()
        return runCatching {
            val (value, _) = BleFrame.parseTlv("02", payload)
            if ((value[0].toInt() and 0xFF) != 0) {
                state = STATE_UNDEFINED
                val reason = when (value.getOrNull(1)?.toInt()?.and(0xFF)) {
                    4 -> "钥匙已过期"
                    7 -> "钥匙已被加入黑名单"
                    else -> "安全通道建立失败"
                }
                DkReaction(
                    writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_NO_SECURE_CHANNEL)),
                    events = listOf(DkEvent.AuthFail(reason)),
                )
            } else {
                state = STATE_SUCCESS
                DkReaction(
                    writes = encryptedWrites(bodyOf(messageId, commandId, BleFrame.status(0))),
                    events = listOf(DkEvent.AuthSuccess),
                )
            }
        }.getOrElse {
            Diag.e(TAG, "安全通道通知解析失败", it)
            DkReaction(
                writes = plainWrites(messageId, commandId, BleFrame.status(STATUS_DATA)),
                events = listOf(DkEvent.AuthFail("安全通道数据解析失败")),
            )
        }
    }

    /** 解析车端 RKE 指令回执。 */
    private fun handleCommand(direction: Int, payload: ByteArray): DkReaction {
        if (direction != BleFrame.DIRECTION_RESPONSE) return DkReaction()
        // 车端回执外层是 `00 01 <status>` + `01 <len> <数据>`，数据首字节才是子类型。
        if (payload.size < 4 || (payload[3].toInt() and 0xFF) != 1) return DkReaction()
        return runCatching {
            val (_, afterStatus) = BleFrame.parseTlv("00", payload)
            val (data, _) = BleFrame.parseTlv("01", afterStatus)
            if (data.isEmpty() || data[0] != RKE_RESPONSE[0]) return@runCatching DkReaction()
            val (_, afterCounter) = BleFrame.parseTlv("01", BleFrame.parseTlv("71", data).first)
            val (_, afterCode) = BleFrame.parseTlv("02", afterCounter)
            val (feedback, _) = BleFrame.parseTlv("03", afterCode)
            val code = when {
                (feedback[0].toInt() and 0xFF) != 6 -> feedback[3].toInt() and 0xFF
                (feedback.getOrNull(6)?.toInt()?.and(0xFF) ?: 0) != 0 -> RKE_SECOC_ERROR
                else -> return@runCatching DkReaction()
            }
            DkReaction(events = listOf(DkEvent.RkeResult(code)))
        }.getOrElse {
            Diag.w(TAG, "RKE 回执解析失败", it)
            DkReaction(events = listOf(DkEvent.RkeResult(RKE_PARSE_ERROR)))
        }
    }

    // endregion

    private fun bodyOf(messageId: Int, commandId: Int, payload: ByteArray): ByteArray =
        BleFrame.concat(byteArrayOf(messageId.toByte(), commandId.toByte()), payload)

    private fun plainWrites(messageId: Int, commandId: Int, payload: ByteArray): List<ByteArray> =
        BleFrame.split(
            bodyOf(messageId, commandId, payload),
            BleFrame.DIRECTION_RESPONSE,
            BleFrame.ENCRYPT_NO,
            mtuSize,
        )

    private fun encryptedWrites(body: ByteArray): List<ByteArray> {
        val key = sessionKey ?: return emptyList()
        val iv = sessionIv ?: return emptyList()
        val direction =
            if ((body[0].toInt() and 0xFF) == BleFrame.MSG_COMMAND) BleFrame.DIRECTION_REQUEST
            else BleFrame.DIRECTION_RESPONSE
        val cipher = aes(Cipher.ENCRYPT_MODE, key, iv, BleFrame.padForAes(body))
        return BleFrame.split(cipher, direction, BleFrame.ENCRYPT_YES, mtuSize)
    }

    private fun decrypt(data: ByteArray): ByteArray =
        aes(Cipher.DECRYPT_MODE, sessionKey!!, sessionIv!!, data)

    /**
     * 使用 `AES/CBC/NoPadding` 并显式校验 16 字节密钥（等价于 AES-128），
     * 避免部分机型 provider 不认带位宽的算法名。
     */
    private fun aes(mode: Int, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        require(key.size == 16) { "会话密钥必须 16 字节，实际 ${key.size}" }
        require(iv.size == 16) { "IV 必须 16 字节，实际 ${iv.size}" }
        return Cipher.getInstance("AES/CBC/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(data)
        }
    }

    private fun longBytes(value: Long, size: Int): ByteArray {
        val out = ByteArray(size)
        for (i in 0 until size) out[size - 1 - i] = ((value ushr (i * 8)) and 0xFF).toByte()
        return out
    }

    companion object {
        private const val TAG = "DkAuthSession"

        private const val STATE_UNDEFINED = 0
        private const val STATE_GPD_SENT = 2
        private const val STATE_AUTH_SENT = 3
        private const val STATE_SUCCESS = 4

        private const val STATUS_MESSAGE_ID = 2
        private const val STATUS_COMMAND_ID = 3
        private const val STATUS_TYPE = 6
        private const val STATUS_DATA = 7
        private const val STATUS_NO_SECURE_CHANNEL = 8
        private const val STATUS_CRC_ERROR = 19
        private const val STATUS_SUBPACKAGE_ERROR = 20

        private const val STATUS_OK_SW = "9000"

        const val RKE_OK = 1
        const val RKE_SECOC_ERROR = 104
        const val RKE_PARSE_ERROR = 106
        const val RKE_TIMEOUT = 107

        private const val RKE_REQUEST = "61"
        private val RKE_RESPONSE = BleFrame.bytes("71")
        private val GPD_TYPE = BleFrame.bytes("80CA0000")
        private val AUTH_TYPE = BleFrame.bytes("80800000")
    }
}
