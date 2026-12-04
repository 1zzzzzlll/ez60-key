package net.neet.zoom.core.network.interceptor

import net.neet.zoom.core.network.IovIds
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 给车控请求补 `vcs-app-id` 头（固定为 `chang-ma`）。
 *
 * 车控接口走 `token=` 参数鉴权，不需要额外签名头。
 */
class VcsSignInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (original.url.host.contains("changan-mazda")) {
            return chain.proceed(original)
        }
        // 数字钥匙接口不带 vcs-app-id，否则可能路由到其他钥库。
        if (original.url.encodedPath.contains("/api/dk/")) {
            return chain.proceed(original)
        }
        return chain.proceed(
            original.newBuilder().header("vcs-app-id", IovIds.VCS_APP_ID).build(),
        )
    }
}
