package net.neet.zoom.wear.update

import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import net.neet.zoom.core.common.Outcome
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource

private class Reply(val code: Int, val body: ByteArray = ByteArray(0), val declaredLength: Long = body.size.toLong())

/** 不联网：按请求的地址返回事先准备好的回答。 */
private class Canned(private val requested: MutableList<String>, private val answer: (String) -> Reply?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url.toString()
        requested += url
        val reply = answer(url) ?: Reply(404)
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(reply.code)
            .message("mock")
            .body(object : ResponseBody() {
                override fun contentType(): MediaType? = "application/octet-stream".toMediaType()

                // 声明的长度可以和实际内容不一致，用来模拟传到一半断开的下载。
                override fun contentLength(): Long = reply.declaredLength

                override fun source(): BufferedSource = Buffer().write(reply.body)
            })
            .build()
    }
}

class UpdateFetcherTest {
    private val endpoints = UpdateEndpoints.GitHub
    private val api = endpoints.apiUrl
    private val prefix = endpoints.downloadPrefix
    private val apk = "ez60-watch-watch-v0.2.0.apk"
    private val apkUrl = "${prefix}watch-v0.2.0/$apk"
    private val apkBytes = "fake apk".toByteArray()
    private val release = WatchRelease("watch-v0.2.0", "0.2.0", apk, apkUrl, "$apkUrl.sha256")
    private val requested = mutableListOf<String>()
    private lateinit var dir: Path

    @BeforeTest
    fun setUp() {
        dir = createTempDirectory("updates")
    }

    @AfterTest
    fun tearDown() {
        dir.toFile().deleteRecursively()
    }

    private fun fetcher(versionName: String = "0.1.0", answer: (String) -> Reply?): UpdateFetcher {
        val client = OkHttpClient.Builder().addInterceptor(Canned(requested, answer)).build()
        return UpdateFetcher(endpoints, UpdateHttp(client, client), dir.toFile(), versionName)
    }

    private fun releaseList(asset: String = apk): String = buildString {
        append("""[{"tag_name":"watch-v0.2.0","draft":false,"prerelease":false,"assets":[""")
        append("""{"name":"$asset","browser_download_url":"${prefix}watch-v0.2.0/$asset"}""")
        if (asset.endsWith(".apk")) {
            append(""",{"name":"$asset.sha256","browser_download_url":"${prefix}watch-v0.2.0/$asset.sha256"}""")
        }
        append("]}]")
    }

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test
    fun `直连拿到发布列表时返回新版本`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == api) Reply(200, releaseList().toByteArray()) else null })

        assertEquals(Outcome.Ok(release), fetcher.check())
        assertEquals(listOf(api), requested)
    }

    @Test
    fun `直连返回 404 时换下一个地址`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == "https://ghfast.top/$api") Reply(200, releaseList().toByteArray()) else null })

        assertEquals(Outcome.Ok(release), fetcher.check())
        assertEquals(listOf(api, "https://ghfast.top/$api"), requested)
    }

    @Test
    fun `返回 200 但内容不是发布列表时跳到下一个地址`() = runTest {
        val fetcher = fetcher(answer = { url ->
            when (url) {
                api -> Reply(200, "<html>mirror error</html>".toByteArray())
                "https://ghfast.top/$api" -> Reply(200, releaseList().toByteArray())
                else -> null
            }
        })

        assertEquals(Outcome.Ok(release), fetcher.check())
    }

    @Test
    fun `所有地址都失败时返回错误`() = runTest {
        val fetcher = fetcher(answer = { null })

        assertEquals(Outcome.Err("暂时无法检查更新"), fetcher.check())
        assertEquals(listOf(api, "https://ghfast.top/$api", "https://gh-proxy.com/$api"), requested)
    }

    @Test
    fun `最新的发布没有安装包时算没有更新 不再试别的地址`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == api) Reply(200, releaseList("zoom-v0.2.0.apk").toByteArray()) else null })

        assertEquals(Outcome.Ok(null), fetcher.check())
        assertEquals(listOf(api), requested)
    }

    @Test
    fun `版本不比已安装的新时算没有更新`() = runTest {
        val fetcher = fetcher(versionName = "0.2.0-dev", answer = { url -> if (url == api) Reply(200, releaseList().toByteArray()) else null })

        assertEquals(Outcome.Ok(null), fetcher.check())
    }

    @Test
    fun `有校验文件时从直连下载并核对摘要`() = runTest {
        val fetcher = fetcher(answer = { url ->
            when (url) {
                "$apkUrl.sha256" -> Reply(200, "${sha256Of(apkBytes)}\n".toByteArray())
                apkUrl -> Reply(200, apkBytes)
                else -> null
            }
        })
        val progress = mutableListOf<Int>()

        val file = (fetcher.download(release, progress::add) as Outcome.Ok).value

        assertEquals(File(dir.toFile(), apk), file)
        assertContentEquals(apkBytes, file.readBytes())
        assertEquals(listOf("$apkUrl.sha256", apkUrl), requested)
        assertEquals(100, progress.last())
    }

    @Test
    fun `有校验文件时直连下载失败会从镜像下载`() = runTest {
        val fetcher = fetcher(answer = { url ->
            when (url) {
                "$apkUrl.sha256" -> Reply(200, sha256Of(apkBytes).toByteArray())
                "https://ghfast.top/$apkUrl" -> Reply(200, apkBytes)
                else -> null
            }
        })

        val file = (fetcher.download(release) {} as Outcome.Ok).value

        assertContentEquals(apkBytes, file.readBytes())
    }

    @Test
    fun `拿不到摘要时只从直连下载`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == apkUrl) Reply(200, apkBytes) else null })

        val file = (fetcher.download(release.copy(sha256Url = ""), {}) as Outcome.Ok).value

        assertContentEquals(apkBytes, file.readBytes())
        assertEquals(listOf(apkUrl), requested)
    }

    @Test
    fun `拿不到摘要时直连失败也不走镜像`() = runTest {
        val fetcher = fetcher(answer = { null })

        assertEquals(Outcome.Err("下载失败，请稍后重试"), fetcher.download(release.copy(sha256Url = ""), {}))
        assertEquals(listOf(apkUrl), requested)
    }

    @Test
    fun `内容与摘要对不上时就停下 不留下完整的安装包`() = runTest {
        val fetcher = fetcher(answer = { url ->
            when (url) {
                "$apkUrl.sha256" -> Reply(200, sha256Of("other".toByteArray()).toByteArray())
                apkUrl -> Reply(200, apkBytes)
                else -> null
            }
        })

        assertEquals(Outcome.Err("安装包校验未通过，已取消安装"), fetcher.download(release) {})
        assertEquals(listOf("$apkUrl.sha256", apkUrl), requested)
        assertEquals(emptyList<File>(), dir.toFile().listFiles()?.toList())
    }

    @Test
    fun `有校验文件却取不到时提示无法获取校验文件`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == apkUrl) Reply(500) else null })

        assertEquals(Outcome.Err("无法获取校验文件，请稍后重试"), fetcher.download(release) {})

        val shaUrl = "$apkUrl.sha256"
        assertEquals(listOf(shaUrl, "https://ghfast.top/$shaUrl", "https://gh-proxy.com/$shaUrl", apkUrl), requested)
    }

    @Test
    fun `下载到的内容比声明的长度短时算失败`() = runTest {
        val fetcher = fetcher(answer = { url ->
            if (url == apkUrl) Reply(200, apkBytes, declaredLength = apkBytes.size + 100L) else null
        })

        assertEquals(Outcome.Err("下载失败，请稍后重试"), fetcher.download(release.copy(sha256Url = ""), {}))
        assertEquals(emptyList<File>(), dir.toFile().listFiles()?.toList())
    }

    @Test
    fun `下载完成后文件夹里只剩这次的安装包`() = runTest {
        val fetcher = fetcher(answer = { url -> if (url == apkUrl) Reply(200, apkBytes) else null })
        File(dir.toFile(), "ez60-watch-watch-v0.1.0.apk").writeText("old")
        File(dir.toFile(), "ez60-watch-watch-v0.1.0.apk.part").writeText("old")

        (fetcher.download(release.copy(sha256Url = ""), {}) as Outcome.Ok).value

        assertEquals(listOf(apk), dir.toFile().listFiles()?.map { it.name })
    }

    @Test
    fun `安装包的名称不能带路径 不能借两个点跳目录 必须以 apk 结尾`() {
        assertEquals("ez60-watch-watch-v0.2.0.apk", safeName("ez60-watch-watch-v0.2.0.apk"))
        assertEquals("evil.apk", safeName("../../evil.apk"))
        assertEquals("evil.apk", safeName("..\\..\\evil.apk"))
        assertFalse(safeName("ez60-watch-..apk").contains(".."))
        assertTrue(safeName("ez60-watch-..apk").endsWith(".apk"))
        assertEquals("ez60-watch-update.apk", safeName(".."))
        assertEquals("ez60-watch-update.apk", safeName("ez60-watch-v0.2.0.zip"))
    }

    @Test
    fun `下载客户端不跟随跨协议的跳转 仍然跟随同协议的跳转`() {
        val http = UpdateHttp.create()

        assertFalse(http.download.followSslRedirects)
        assertTrue(http.download.followRedirects)
    }
}
