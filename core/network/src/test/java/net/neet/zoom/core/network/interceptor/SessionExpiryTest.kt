package net.neet.zoom.core.network.interceptor

import net.neet.zoom.core.network.session.CommunityTokenSource
import net.neet.zoom.core.network.session.SessionInvalidator
import net.neet.zoom.core.network.session.TokenRefresher
import net.neet.zoom.core.network.session.TokenSource
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionExpiryTest {
    private val expired = mutableListOf<String>()
    private var communityAuth = "Bearer live"

    private val interceptor = TokenRefreshInterceptor(
        tokens = TokenSource { "mms" },
        community = CommunityTokenSource { communityAuth },
        refresher = TokenRefresher { null },
        invalidator = SessionInvalidator { expired += it },
    )

    @Test
    fun `社区返回体 401 清会话`() {
        run(community("Bearer live"), """{"code":401,"msg":"未登录"}""")
        assertEquals(1, expired.size)
        assertTrue(expired[0].contains("code=401"), expired[0])
    }

    @Test
    fun `社区返回体 403 清会话`() {
        run(community("Bearer live"), """{"code":"403","msg":"请登录"}""")
        assertEquals(1, expired.size)
    }

    @Test
    fun `社区 HTTP 401 清会话`() {
        run(community("Bearer live"), "", http = 401)
        assertEquals(1, expired.size)
    }

    @Test
    fun `社区正常和普通业务失败不清`() {
        run(community("Bearer live"), """{"code":200,"data":{"list":[{"code":"403"}]}}""")
        run(community("Bearer live"), """{"code":500,"msg":"活动已结束"}""")
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `重新登录前发出的旧请求回 401 不清新会话`() {
        run(community("Bearer old"), """{"code":401}""")
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `未登录时社区回 401 不清`() {
        communityAuth = ""
        run(community(""), """{"code":401}""")
        assertTrue(expired.isEmpty())
    }

    @Test
    fun `IOV 1009 只认当前票`() {
        run(iov("stale"), """{"code":"1009"}""")
        assertTrue(expired.isEmpty())
        run(iov("mms"), """{"code":"1009"}""")
        assertEquals(1, expired.size)
    }

    @Test
    fun `大返回体不解析顶层码`() {
        val big = """{"data":"${"x".repeat(20_000)}","code":401}"""
        assertNull(topLevelCode(response(community("Bearer live"), big, 200)))
    }

    private fun community(auth: String) = Request.Builder()
        .url("https://appapi.changan-mazda.com.cn/api-auth/oauth/current/user")
        .header("Authorization", auth)
        .build()

    private fun iov(token: String) = Request.Builder()
        .url("https://m.iov.changan.com.cn/app-third/api/user/cars?token=$token")
        .build()

    private fun run(request: Request, body: String, http: Int = 200) {
        interceptor.intercept(FakeChain(request) { response(it, body, http) }).close()
    }

    private fun response(request: Request, body: String, http: Int) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(http)
        .message("x")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private class FakeChain(
        private val request: Request,
        private val reply: (Request) -> Response,
    ) : Interceptor.Chain {
        override fun request() = request
        override fun proceed(request: Request) = reply(request)
        override fun call(): Call = throw UnsupportedOperationException()
        override fun connection(): Connection? = null
        override fun connectTimeoutMillis() = 0
        override fun readTimeoutMillis() = 0
        override fun writeTimeoutMillis() = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
    }
}
