package net.neet.zoom.wear.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class UpdateEndpointsTest {

    @Test
    fun `GitHub 正式包只向非调试版提供更新`() {
        assertNotNull(UpdateEndpoints.fromBaseUrl("").unavailableMessage(debuggable = true))
        assertNull(UpdateEndpoints.fromBaseUrl("").unavailableMessage(debuggable = false))
        assertNull(UpdateEndpoints.fromBaseUrl("http://127.0.0.1:8765").unavailableMessage(debuggable = true))
    }

    @Test
    fun `没有填写地址时使用 GitHub`() {
        assertSame(UpdateEndpoints.GitHub, UpdateEndpoints.fromBaseUrl(""))
        assertSame(UpdateEndpoints.GitHub, UpdateEndpoints.fromBaseUrl("   "))

        val github = UpdateEndpoints.GitHub
        assertEquals(
            listOf(github.apiUrl, "https://ghfast.top/${github.apiUrl}", "https://gh-proxy.com/${github.apiUrl}"),
            github.mirrors.map { it + github.apiUrl },
        )
    }

    @Test
    fun `调试包填写了本机测试服务器的地址时只用这一个地址`() {
        val endpoints = UpdateEndpoints.fromBaseUrl("http://127.0.0.1:8765")

        assertEquals("http://127.0.0.1:8765/repos/1zzzzzlll/ez60-key/releases?per_page=30", endpoints.apiUrl)
        assertEquals("http://127.0.0.1:8765/1zzzzzlll/ez60-key/releases/download/", endpoints.downloadPrefix)
        assertEquals(listOf(""), endpoints.mirrors)

        assertEquals(endpoints, UpdateEndpoints.fromBaseUrl("http://127.0.0.1:8765/"))
    }
}
