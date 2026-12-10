package net.neet.zoom.wear.update

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

// 检查和下载的逻辑不依赖 Android 类，测试时要能换成返回固定内容的客户端，所以客户端单独成一个类交给它。
class UpdateHttp(val api: OkHttpClient, val download: OkHttpClient) {
    companion object {
        fun create(): UpdateHttp {
            // 必须用独立的客户端：给控车用的 OkHttpClient 带着签名头和令牌刷新拦截器，不能拿去访问 GitHub。
            val api = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            // GitHub 的下载只在 HTTPS 地址之间跳转；镜像站要是把下载引到 HTTP，就当作下载失败。
            val download = api.newBuilder()
                .readTimeout(30, TimeUnit.SECONDS)
                .followSslRedirects(false)
                .build()
            return UpdateHttp(api, download)
        }
    }
}
