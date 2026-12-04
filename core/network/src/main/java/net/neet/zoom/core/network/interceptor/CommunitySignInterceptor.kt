package net.neet.zoom.core.network.interceptor

import net.neet.zoom.core.network.session.CommunityTokenSource
import net.neet.zoom.core.sign.CommunitySigner
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 社区主机 `appapi.changan-mazda.com.cn` 的签名与固定请求头。
 */
class CommunitySignInterceptor(
    private val community: CommunityTokenSource,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (!original.url.host.contains("changan-mazda")) {
            return chain.proceed(original)
        }
        val nonce = CommunitySigner.nonce()
        val signTime = CommunitySigner.signTime()
        val signed = original.newBuilder()
            .header("Authorization", community.authorization())
            .header("client_id", CommunitySigner.CLIENT_ID)
            .header("client_secret", CommunitySigner.CLIENT_SECRET)
            .header("X-Nonce", nonce)
            .header("X-Sign-time", signTime)
            .header("X-Signature", CommunitySigner.signature(signTime, nonce))
            .build()
        return chain.proceed(signed)
    }
}
