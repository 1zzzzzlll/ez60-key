package net.neet.zoom.core.network.interceptor

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.network.IovHosts
import net.neet.zoom.core.network.dns.PreferIpv4Dns
import net.neet.zoom.core.network.json.IovJson
import net.neet.zoom.core.network.json.str
import net.neet.zoom.core.network.session.CommunityTokenSource
import net.neet.zoom.core.network.session.SessionInvalidator
import net.neet.zoom.core.network.session.TokenRefresher
import net.neet.zoom.core.network.session.TokenSource
import net.neet.zoom.core.sign.CommunitySigner
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * IOV `code ∈ {2, 46000}` 用社区 `mmsToken` 换票后重放；`1009` 视为掉登录。
 * 社区主机不换票，返回体 401 / 403 直接视为掉登录。
 *
 * 只有请求带的票就是当前会话的票才算数：重新登录前发出去、登录后才回来的旧请求，不能把新会话清掉。
 */
class TokenRefreshInterceptor(
    private val tokens: TokenSource,
    private val community: CommunityTokenSource,
    private val refresher: TokenRefresher,
    private val invalidator: SessionInvalidator,
) : Interceptor {
    private val lock = ReentrantLock()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.url.host.contains("changan-mazda")) {
            checkCommunity(request, response)
            return response
        }
        val peek = response.peekBody(1024 * 128).string()
        val root = runCatching { IovJson.parseToJsonElement(peek) as? JsonObject }.getOrNull()
            ?: return response
        val code = root.str("code")
        val loggedIn = tokens.token().isNotBlank()
        val pathHasToken = request.url.pathSegments.any { it.equals("token", true) || it.equals("mmsToken", true) }
        if (!loggedIn || pathHasToken) return response
        if (code == "1009") {
            if (iovTokenOf(request) == tokens.token()) {
                invalidator.onExpired("iov ${request.url.encodedPath} code=1009")
            }
            return response
        }
        if (code != "2" && code != "46000") return response
        response.close()
        val used = iovTokenOf(request)
        val fresh = lock.withLock {
            val now = tokens.token()
            if (now.isNotBlank() && now != used) now
            else runBlocking { refresher.refresh() }
        }
        if (fresh.isNullOrBlank()) {
            return chain.proceed(request)
        }
        return chain.proceed(withIovToken(request, fresh))
    }

    private fun checkCommunity(request: Request, response: Response) {
        val sent = request.header("Authorization").orEmpty()
        if (sent.isBlank() || sent != community.authorization()) return
        val code = topLevelCode(response)
        if (communityExpired(response.code, code)) {
            invalidator.onExpired("community ${request.url.encodedPath} http=${response.code} code=$code")
        }
    }

    private fun withIovToken(request: Request, token: String): Request {
        val url = request.url.newBuilder()
        if (request.url.queryParameter("token") != null) {
            url.setQueryParameter("token", token)
        }
        val builder = request.newBuilder().url(url.build())
        // 更新 token 请求头后重放。
        if (request.url.encodedPath.contains("/app-apigw") ||
            request.url.encodedPath.contains("/cm-apigw")
        ) {
            builder.header("X-VCS-User-Token", token)
        }
        val body = request.body
        if (body is FormBody) {
            val form = FormBody.Builder()
            for (i in 0 until body.size) {
                val name = body.name(i)
                form.add(name, if (name == "token") token else body.value(i))
            }
            builder.method(request.method, form.build())
        }
        return builder.build()
    }

    private fun iovTokenOf(request: Request): String {
        request.url.queryParameter("token")?.takeIf { it.isNotBlank() }?.let { return it }
        request.header("X-VCS-User-Token")?.takeIf { it.isNotBlank() }?.let { return it }
        val body = request.body
        if (body is FormBody) {
            for (i in 0 until body.size) {
                if (body.name(i) == "token") return body.value(i)
            }
        }
        return tokens.token()
    }
}

/**
 * IOV 控车票来自社区 `POST /api-auth/oauth/user/mmsToken`，不是 CAC `refresh_token`。
 * 换票时社区回 401 / 403，说明社区会话本身已经失效，换不出来，交给 [onCommunityExpired]。
 */
class MmsTokenRefresh(
    private val communityToken: () -> String,
    private val vin: () -> String,
    private val onNewMms: (String) -> Unit,
    private val onCommunityExpired: (String) -> Unit,
) : TokenRefresher {
    override suspend fun refresh(): String? {
        val vin = vin().trim()
        val auth = CommunitySigner.bearer(communityToken())
        if (vin.isBlank() || auth.isBlank()) return null
        val signTime = CommunitySigner.signTime()
        val nonce = CommunitySigner.nonce()
        val url = IovHosts.COMMUNITY.toHttpUrl()
            .newBuilder()
            .addPathSegments("api-auth/oauth/user/mmsToken")
            .build()
        val body = """{"vin":"$vin"}""".toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(url)
            .header("Authorization", auth)
            .header("client_id", CommunitySigner.CLIENT_ID)
            .header("client_secret", CommunitySigner.CLIENT_SECRET)
            .header("X-Nonce", nonce)
            .header("X-Sign-time", signTime)
            .header("X-Signature", CommunitySigner.signature(signTime, nonce))
            .post(body)
            .build()
        val client = OkHttpClient.Builder()
            .dns(PreferIpv4Dns)
            .addInterceptor(DiagHttpInterceptor())
            .build()
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = runCatching { IovJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val code = obj?.str("code")
            if (communityExpired(resp.code, code)) {
                onCommunityExpired("mmsToken http=${resp.code} code=$code")
                return null
            }
            if (obj == null || code != "200") return null
            val data = obj["data"] as? JsonObject ?: obj
            val access = data.str("access_token", "accessToken", "token")
            if (access.isBlank()) return null
            onNewMms(access)
            return access
        }
    }
}
