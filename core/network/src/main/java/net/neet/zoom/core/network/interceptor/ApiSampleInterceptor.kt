package net.neet.zoom.core.network.interceptor

import android.content.Context
import android.util.Log
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Debug 包把真实 JSON 响应落到本机，方便写成 API 文档示例。
 * token / 公钥 / 密文会打码，车况字段保持原样。
 */
class ApiSampleInterceptor(
    context: Context,
) : Interceptor {
    private val dir: File = File(context.getExternalFilesDir(null), "api-samples").apply { mkdirs() }
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  "; ignoreUnknownKeys = true }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (!host.contains("changan") && !host.contains("mazda")) {
            return chain.proceed(request)
        }
        val response = chain.proceed(request)
        val body = response.body ?: return response
        val bytes = body.bytes()
        runCatching { persist(request, response.code, bytes) }
            .onFailure { Log.w(TAG, "sample dump failed: ${it.message}") }
        return response.newBuilder()
            .body(bytes.toResponseBody(body.contentType()))
            .build()
    }

    private fun persist(request: okhttp3.Request, status: Int, bytes: ByteArray) {
        val raw = bytes.toString(Charsets.UTF_8)
        if (raw.isBlank()) return
        val path = request.url.encodedPath
        val method = request.method
        val slug = slug(hostKind(request.url.host), method, path)
        val responseJson = runCatching { pretty.parseToJsonElement(raw) }
            .getOrNull()
            ?.let { redact(it) }
        val envelope = buildJsonObject {
            put("capturedAt", now())
            put("method", method)
            put("host", request.url.host)
            put("path", path)
            put("url", redactUrl(request.url.toString()))
            put("status", status)
            put("request", requestSnapshot(request))
            if (responseJson != null) {
                put("response", responseJson)
            } else {
                put("responseText", redactText(raw))
            }
        }
        val file = File(dir, "$slug.json")
        file.writeText(pretty.encodeToString(JsonObject.serializer(), envelope))
        Log.i(TAG, "wrote ${file.name} (${bytes.size} bytes) → ${file.absolutePath}")
    }

    private fun requestSnapshot(request: okhttp3.Request): JsonObject = buildJsonObject {
        val query = buildJsonObject {
            request.url.queryParameterNames.forEach { name ->
                put(name, redactValue(name, request.url.queryParameter(name).orEmpty()))
            }
        }
        put("query", query)
        val body = request.body
        when {
            body is FormBody -> {
                val form = buildJsonObject {
                    for (i in 0 until body.size) {
                        val name = body.name(i)
                        put(name, redactValue(name, body.value(i)))
                    }
                }
                put("form", form)
            }
            body != null -> {
                val buffer = Buffer()
                runCatching { body.writeTo(buffer) }
                val text = buffer.readUtf8()
                val parsed = runCatching { pretty.parseToJsonElement(text) }.getOrNull()
                if (parsed != null) put("json", redact(parsed))
                else put("body", redactText(text))
            }
        }
    }

    private fun redact(el: JsonElement): JsonElement = when (el) {
        is JsonObject -> JsonObject(
            el.mapValues { (k, v) ->
                if (secretKey(k)) JsonPrimitive(placeholder(k)) else redact(v)
            },
        )
        is JsonArray -> JsonArray(el.map(::redact))
        is JsonPrimitive -> maskPrimitive(el)
    }

    private fun maskPrimitive(el: JsonPrimitive): JsonPrimitive {
        val p = el.content
        if (p.matches(Regex("^1\\d{10}$"))) return JsonPrimitive("<mobile>")
        if (p.matches(Regex("^1\\d{2}\\*{4}\\d{4}$"))) return JsonPrimitive("<mobile>")
        return el
    }

    private fun redactValue(name: String, value: String): String =
        if (secretKey(name)) placeholder(name) else value

    private fun redactUrl(url: String): String {
        var out = url
        SECRET_QUERY.forEach { key ->
            out = out.replace(Regex("(?i)($key=)[^&]+"), "$1<redacted>")
        }
        return out
    }

    private fun redactText(raw: String): String {
        var out = raw
        SECRET_QUERY.forEach { key ->
            out = out.replace(Regex("(?i)(\"$key\"\\s*:\\s*\")[^\"]+\""), "$1<redacted>\"")
        }
        return out
    }

    private fun secretKey(name: String): Boolean {
        val n = name.lowercase().replace("_", "").replace("-", "")
        return n in SECRET_COMPACT
    }

    private fun placeholder(name: String): String {
        val n = name.lowercase()
        return when {
            n.contains("refresh") -> "<refreshToken>"
            n.contains("public") || n.contains("pubkey") -> "<rsaPublicKey>"
            n.contains("authorization") -> "<bearer>"
            n == "s" -> "<rsaCipher>"
            n.contains("pin") || n.contains("verify") || n.contains("code") && n.contains("sms") -> "<code>"
            else -> "<token>"
        }
    }

    private fun hostKind(host: String): String = when {
        host.contains("mazda") -> "community"
        host.contains("dck") -> "blekey"
        else -> "iov"
    }

    private fun slug(kind: String, method: String, path: String): String {
        val p = path.trim('/').replace('/', '_')
        return "${kind}__${method}__$p"
    }

    private fun now(): String =
        OffsetDateTime.now(ZoneOffset.ofHours(8)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private companion object {
        const val TAG = "ZoomApiSample"
        val SECRET_COMPACT = setOf(
            "token", "accesstoken", "refreshtoken", "authorization",
            "publickey", "pubkey", "pin", "pinverifycode", "verifycode",
            "s", "authcode", "validatecode",
            "phone", "mobile", "mobilephone", "oldphone",
            "wxopenid", "wxunionid", "wxnickname", "nickname",
            "headimgurl", "photourl", "idcard", "password", "pwdexplicit",
            "ipaddress", "iccid", "birthday",
        )
        val SECRET_QUERY = listOf(
            "token", "access_token", "refresh_token", "authorization",
            "mobile", "phone", "publicKey", "pubKey",
        )
    }
}
