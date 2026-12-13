package net.neet.zoom.core.network.client

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import net.neet.zoom.core.network.api.IovApi
import okhttp3.RequestBody
import okhttp3.ResponseBody
import kotlin.test.Test
import kotlin.test.assertFailsWith

class IovClientCancellationTest {
    private val cancelled = object : IovApi {
        override suspend fun get(url: String, query: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")

        override suspend fun postForm(url: String, fields: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")

        override suspend fun postJson(url: String, body: RequestBody, headers: Map<String, String>): ResponseBody =
            throw CancellationException("r0 was cancelled")
    }

    @Test
    fun `取消异常会继续向上抛出而不是变成错误结果`() {
        val client = IovClient(cancelled)
        assertFailsWith<CancellationException> {
            runBlocking { client.get("/app-third/api/car/data") }
        }
    }
}