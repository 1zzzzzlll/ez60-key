package net.neet.zoom.core.common

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

/**
 * 给事后排查用的诊断日志，不是给用户看的。
 *
 * 只记「当时走了哪条路、车况/蓝牙是什么、接口回了什么码」。
 * 不记 PIN、token、钥匙材料、请求体。写出前还会再打一遍码。
 *
 * 内存里留最近一批，磁盘落盘由 App 启动时 [install] 的 sink 负责。
 */
object Diag {
    @Volatile
    private var sink: ((String) -> Unit)? = null

    private val lock = Any()
    private val ring = ArrayDeque<String>(RING + 1)

    fun install(writer: (String) -> Unit) {
        sink = writer
    }

    fun i(tag: String, msg: String) = emit("I", tag, msg)

    fun w(tag: String, msg: String, err: Throwable? = null) = emit("W", tag, msg + describe(err))

    fun e(tag: String, msg: String, err: Throwable? = null) = emit("E", tag, msg + describe(err))

    /** 设备只留 MAC 末两段：够分清是哪台，不把完整地址写进日志。 */
    fun mac(address: String?): String = address?.takeLast(5)?.let { "…$it" } ?: "?"

    private fun describe(err: Throwable?): String =
        err?.let { " ${it.javaClass.simpleName}:${it.message.orEmpty()}" }.orEmpty()

    fun snapshot(): String = synchronized(lock) { ring.joinToString("\n") }

    fun clear() {
        synchronized(lock) { ring.clear() }
    }

    fun lines(): Int = synchronized(lock) { ring.size }

    private fun emit(level: String, tag: String, msg: String) {
        val line = "${CLOCK.format(LocalDateTime.now())} $level/$tag ${redact(msg)}"
        synchronized(lock) {
            ring.addLast(line)
            while (ring.size > RING) ring.removeFirst()
        }
        sink?.invoke(line)
    }

    internal fun redact(raw: String): String {
        var s = raw
        s = TOKEN_KV.replace(s, "$1=*")
        // 接口路径整段都落在 base64 字符集里，长一点就会被 LONG_B64 整条吃掉，
        // 日志里只剩 `/api-…b64`。先把路径摘出来按段打码，最后再放回去。
        val paths = ArrayList<String>()
        s = API_PATH.replace(s) { m ->
            paths += m.value.split('/').joinToString("/") { seg -> if (seg.length >= PATH_SEG_MAX) "*" else seg }
            "$HOLD${paths.size - 1}$HOLD"
        }
        s = LONG_HEX.replace(s, "…hex")
        s = LONG_B64.replace(s, "…b64")
        if (paths.isNotEmpty()) s = HELD.replace(s) { paths[it.groupValues[1].toInt()] }
        return s
    }

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    private val TOKEN_KV = Regex(
        """(?i)\b(token|pin|pinVerifyCode|authorization|publicKey|cardInfoEnc|dkeyEnc|s)\b[=:]\s*[^\s,;]+""",
    )
    private val LONG_HEX = Regex("""\b[a-fA-F0-9]{32,}\b""")
    private val LONG_B64 = Regex("""\b[A-Za-z0-9+/]{48,}={0,2}\b""")
    private val API_PATH = Regex("""(?<![A-Za-z0-9+/])/(?:api|app)[A-Za-z0-9-]*(?:/[A-Za-z0-9._~%-]*)+""")

    /** 单段这么长的不是接口名，是 id / 票据，照样打码。 */
    private const val PATH_SEG_MAX = 24
    private const val HOLD = '\u0001'
    private val HELD = Regex("""\u0001(\d+)\u0001""")

    private const val RING = 800
}
