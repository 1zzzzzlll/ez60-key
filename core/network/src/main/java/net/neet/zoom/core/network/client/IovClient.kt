package net.neet.zoom.core.network.client

import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.network.IovHosts
import net.neet.zoom.core.network.networkFailure
import net.neet.zoom.core.network.api.IovApi
import net.neet.zoom.core.network.json.IovJson
import net.neet.zoom.core.network.json.asObj
import net.neet.zoom.core.network.json.errorMessage
import net.neet.zoom.core.network.json.isOk
import net.neet.zoom.core.network.json.str
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IovClient @Inject constructor(
    private val api: IovApi,
) {
    suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
        allowCodes: Set<String> = emptySet(),
    ): Outcome<JsonObject> =
        run(path, allowCodes) { api.get(abs(path), query) }

    suspend fun postForm(path: String, fields: Map<String, String>): Outcome<JsonObject> =
        run(path) { api.postForm(abs(path), fields) }


    suspend fun postJson(
        path: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
    ): Outcome<JsonObject> =
        run(path) {
            api.postJson(
                abs(path),
                json.toRequestBody("application/json; charset=utf-8".toMediaType()),
                headers,
            )
        }

    private suspend fun run(
        path: String,
        allowCodes: Set<String> = emptySet(),
        call: suspend () -> okhttp3.ResponseBody,
    ): Outcome<JsonObject> {
        return try {
            val raw = call().string()
            val root = IovJson.parseToJsonElement(raw).asObj()
                ?: return Outcome.Err("响应不是 JSON")
            val code = root.str("code", "status_code", "resultCode")
            if (!isOk(root) && code !in allowCodes && (root.containsKey("code") || root.containsKey("success"))) {
                val msg = errorMessage(root)
                net.neet.zoom.core.common.Diag.w("iov", "$path code=$code $msg")
                Outcome.Err(msg, code = code)
            } else {
                Outcome.Ok(root)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 协程取消不是网络失败：转成 Outcome.Err 会把「正常取消」记成错误日志，
            // 还会让上层把已取消的请求当成业务失败去提示。
            throw e
        } catch (t: Throwable) {
            net.neet.zoom.core.common.Diag.w("iov", "$path ${t.javaClass.simpleName}")
            Outcome.Err(networkFailure(t), t)
        }
    }

    private fun abs(path: String): String =
        if (path.startsWith("http")) path else IovHosts.API.trimEnd('/') + path
}
