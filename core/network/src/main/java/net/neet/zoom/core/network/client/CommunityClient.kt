package net.neet.zoom.core.network.client

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.network.IovHosts
import net.neet.zoom.core.network.networkFailure
import net.neet.zoom.core.network.api.IovApi
import net.neet.zoom.core.network.json.IovJson
import net.neet.zoom.core.network.json.asObj
import net.neet.zoom.core.network.json.errorMessage
import net.neet.zoom.core.network.json.str
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommunityClient @Inject constructor(
    private val api: IovApi,
) {
    suspend fun get(path: String, query: Map<String, String> = emptyMap()): Outcome<JsonObject> =
        run { api.get(abs(path), query) }

    suspend fun postJson(path: String, json: String): Outcome<JsonObject> =
        run {
            api.postJson(abs(path), json.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }

    private suspend fun run(call: suspend () -> okhttp3.ResponseBody): Outcome<JsonObject> {
        return try {
            val raw = call().string()
            val root = IovJson.parseToJsonElement(raw).asObj()
                ?: return Outcome.Err("响应不是 JSON")
            if (!isCommunityOk(root)) {
                Outcome.Err(errorMessage(root).ifBlank { "社区接口失败" })
            } else {
                Outcome.Ok(root)
            }
        } catch (t: Throwable) {
            Outcome.Err(networkFailure(t), t)
        }
    }

    private fun abs(path: String): String =
        if (path.startsWith("http")) path else IovHosts.COMMUNITY.trimEnd('/') + path

    private fun isCommunityOk(root: JsonObject): Boolean {
        val code = root.str("code", "status_code", "resultCode")
        val success = (root["ok"] as? JsonPrimitive)?.contentOrNull
            ?: (root["success"] as? JsonPrimitive)?.contentOrNull
        return code == "200" || success == "true" || success == "True"
    }
}
