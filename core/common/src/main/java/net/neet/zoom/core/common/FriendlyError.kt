package net.neet.zoom.core.common

import java.io.EOFException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

private val Cjk = '\u4e00'..'\u9fff'

const val GENERIC_FAILURE = "网络错误，请稍后重试"

/**
 * 把 OkHttp / 系统抛出来的英文异常收成一句人话。
 * 已经是中文的（接口 `msg`、我们自己写的）原样返回。
 */
fun friendlyMessage(cause: Throwable, fallback: String = GENERIC_FAILURE): String =
    friendlyMessage(cause.message.orEmpty(), cause, fallback)

fun friendlyMessage(
    raw: String,
    cause: Throwable? = null,
    fallback: String = GENERIC_FAILURE,
): String {
    var t: Throwable? = cause
    while (t != null) {
        typed(t)?.let { return it }
        t = t.cause
    }
    val parts = buildList {
        if (raw.isNotBlank()) add(raw)
        t = cause
        while (t != null) {
            t.message?.takeIf { it.isNotBlank() }?.let(::add)
            t = t.cause
        }
    }
    parts.firstOrNull { it.any { ch -> ch in Cjk } }?.let { return it.trim() }
    for (part in parts) {
        fromText(part)?.let { return it }
    }
    // 认不出来的一律不往界面上放：那些都是 OkHttp / 系统 / 网关吐的英文。
    // 留一行日志，下次还遇到就能从 logcat 里认出是哪条。
    parts.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
        Diag.w(LOG_TAG, "unmapped: $it")
    }
    return fallback
}

private fun typed(t: Throwable): String? = when (t) {
    is UnknownHostException -> "车控服务暂时连不上，请检查网络后重试"
    is SocketTimeoutException -> "网络超时，请稍后重试"
    is InterruptedIOException -> "网络超时，请稍后重试"
    is ConnectException, is NoRouteToHostException -> "连不上车控服务"
    is SSLException -> "安全连接失败"
    is EOFException -> "网络中断"
    is java.util.concurrent.CancellationException -> "已取消"
    is SocketException -> fromText(t.message.orEmpty()) ?: "网络连接中断"
    else -> null
}

/** 认得出来才返回，认不出来返回 null——由调用方决定兜底文案。 */
private fun fromText(raw: String): String? {
    val s = raw.trim()
    if (s.isEmpty()) return null
    if (s.any { it in Cjk }) return s
    val lower = s.lowercase()
    return when {
        "unable to resolve" in lower || "no address associated" in lower ||
            "unknownhost" in lower ->
            "车控服务暂时连不上，请检查网络后重试"
        "failed to connect" in lower || "connection refused" in lower ||
            "econnrefused" in lower || "connection timed out" in lower ->
            "连不上车控服务"
        "timed out" in lower || lower == "timeout" || "etimedout" in lower ||
            "read timed out" in lower || "connect timed out" in lower ||
            "handshake timed out" in lower ->
            "网络超时，请稍后重试"
        "ssl" in lower || "certificate" in lower || "trust anchor" in lower ||
            "chain validation" in lower || "cleartext" in lower ||
            ("hostname" in lower && "verif" in lower) ->
            "安全连接失败"
        "connection reset" in lower || "econnreset" in lower || "broken pipe" in lower ||
            "epipe" in lower || "connection abort" in lower || "econnaborted" in lower ||
            "software caused connection abort" in lower || "socket closed" in lower ||
            "socket is closed" in lower ->
            "网络连接中断"
        "network is unreachable" in lower || "enetunreach" in lower ||
            "no route to host" in lower || "ehostunreach" in lower ->
            "当前网络不可用"
        "unexpected end of stream" in lower || "stream was reset" in lower ->
            "网络中断"
        lower == "canceled" || lower == "cancelled" -> "已取消"
        lower.startsWith("http 5") || "internal server error" in lower ||
            "bad gateway" in lower || "service unavailable" in lower ->
            "服务暂时不可用"
        lower.startsWith("http 4") || "unauthorized" in lower || "forbidden" in lower ||
            "not found" in lower || "bad request" in lower ->
            "请求失败"
        "invalid token" in lower || "token expired" in lower -> "登录已过期，请重新登录"
        else -> null
    }
}

private const val LOG_TAG = "ZoomFriendlyError"
