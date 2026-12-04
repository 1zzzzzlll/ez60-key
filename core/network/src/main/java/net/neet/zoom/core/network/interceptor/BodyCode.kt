package net.neet.zoom.core.network.interceptor

import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.network.json.IovJson
import net.neet.zoom.core.network.json.str
import okhttp3.Response

/**
 * 返回体**顶层**的业务码。超过 [limit] 的返回体不解析，直接给 null：
 * 出错的返回都很短，大的一定是正常数据，而只截一段去正则匹配，
 * 会把 `data` 里某个列表项的 `code` 当成顶层码。
 */
internal fun topLevelCode(response: Response, limit: Long = 16 * 1024L): String? {
    val body = runCatching { response.peekBody(limit + 1) }.getOrNull() ?: return null
    if (body.contentLength() > limit) return null
    val peek = runCatching { body.string() }.getOrNull() ?: return null
    val root = runCatching { IovJson.parseToJsonElement(peek) as? JsonObject }.getOrNull() ?: return null
    return root.str("code", "status_code", "resultCode").ifBlank { null }
}

/** 社区返回体 401 / 403 一律视为登录失效，清会话回登录页。 */
internal fun communityExpired(httpCode: Int, bodyCode: String?): Boolean =
    httpCode == 401 || bodyCode == "401" || bodyCode == "403"
