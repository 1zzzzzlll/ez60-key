package net.neet.zoom.core.network.interceptor

import net.neet.zoom.core.common.Diag
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 只记方法、路径、状态码、返回体顶层业务码、耗时。不记 query、header、body——那些里面有 token 和 `s`。
 * 业务码要记：社区掉登录时 HTTP 照样是 200，401/403 写在返回体里。
 * `get-control-result` 成功轮询太密，成功的略过，失败才落。
 */
class DiagHttpInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val path = req.url.encodedPath
        val t0 = System.nanoTime()
        return try {
            val res = chain.proceed(req)
            if (!(res.isSuccessful && QUIET.any { path.contains(it) })) {
                val ms = (System.nanoTime() - t0) / 1_000_000
                val code = topLevelCode(res)?.let { " code=$it" }.orEmpty()
                Diag.i("http", "${req.method} $path → ${res.code}$code ${ms}ms")
            }
            res
        } catch (t: Throwable) {
            Diag.w("http", "${req.method} $path 失败 ${t.javaClass.simpleName}")
            throw t
        }
    }

    private companion object {
        val QUIET = listOf("get-control-result")
    }
}
