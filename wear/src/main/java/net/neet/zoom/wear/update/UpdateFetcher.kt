package net.neet.zoom.wear.update

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.isNewerAppVersion
import net.neet.zoom.core.model.parseSha256Text
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

// 镜像地址加在原地址前面；列表的第一项是空串，表示直连。
// 镜像站发来的安装包只能靠摘要确认没有被改动，所以拿不到摘要时不走镜像。
internal fun candidateUrls(url: String, mirrors: List<String>, allowMirrors: Boolean): List<String> =
    if (allowMirrors) mirrors.map { it + url } else listOf(url)

internal fun progressPercent(bytes: Long, totalBytes: Long): Int =
    if (totalBytes > 0L) ((bytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0

internal class Downloaded(val bytes: Long, val sha256: String)

/** 把 [input] 写到 [out]，同时算出内容的 SHA-256；进度只在百分比变化时上报一次。 */
internal fun copyWithDigest(
    input: InputStream,
    out: OutputStream,
    totalBytes: Long,
    onProgress: (Int) -> Unit,
    checkActive: () -> Unit = {},
): Downloaded {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(8_192)
    var bytes = 0L
    var reported = 0
    onProgress(0)
    while (true) {
        checkActive()
        val count = input.read(buffer)
        if (count <= 0) break
        out.write(buffer, 0, count)
        digest.update(buffer, 0, count)
        bytes += count
        val percent = progressPercent(bytes, totalBytes)
        if (percent != reported) {
            reported = percent
            onProgress(percent)
        }
    }
    if (reported != 100) onProgress(100)
    return Downloaded(bytes, digest.digest().toHex())
}

private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

// 安装包的名称会用作缓存里的文件名，不能带路径分隔符，也不能靠连续的点跳到上一层目录。
internal fun safeName(apkName: String): String {
    val cleaned = apkName.substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .replace(Regex("\\.{2,}"), ".")
    return if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "ez60-watch-update.apk"
}

internal class UpdateFetcher(
    private val endpoints: UpdateEndpoints,
    private val http: UpdateHttp,
    private val updatesDir: File,
    private val versionName: String,
) {
    init {
        // 安装成功后系统会结束进程，这里留下的安装包不会再被用到。
        updatesDir.listFiles()?.forEach { it.delete() }
    }

    suspend fun check(): Outcome<WatchRelease?> {
        val installed = WatchReleases.installedVersion(versionName)
        for (url in endpoints.mirrors.map { it + endpoints.apiUrl }) {
            val body = fetchText(http.api, url) ?: continue
            if (!WatchReleases.isReleaseList(body)) continue
            val release = WatchReleases.parse(body, endpoints.downloadPrefix) ?: return Outcome.Ok(null)
            return Outcome.Ok(release.takeIf { isNewerAppVersion(installed, it.version) })
        }
        Diag.w("update", "release list unavailable")
        return Outcome.Err("暂时无法检查更新")
    }

    suspend fun download(release: WatchRelease, onProgress: (percent: Int) -> Unit): Outcome<File> =
        withContext(Dispatchers.IO) {
            onProgress(0)
            val dir = updatesDir.also { it.mkdirs() }
            val name = safeName(release.apkName)
            val target = File(dir, name)
            val part = File(dir, "$name.part")
            dir.listFiles()?.forEach { if (it.name != name && it.name != part.name) it.delete() }

            val expectedSha = if (release.sha256Url.isBlank()) null else fetchExpectedSha(release.sha256Url)
            var lastError = "下载失败，请稍后重试"
            val urls = candidateUrls(release.apkUrl, endpoints.mirrors, allowMirrors = expectedSha != null)
            for (url in urls) {
                when (val attempt = downloadTo(url, part, expectedSha, onProgress)) {
                    is Outcome.Ok -> {
                        if (target.exists()) target.delete()
                        if (!part.renameTo(target)) {
                            part.copyTo(target, overwrite = true)
                            part.delete()
                        }
                        return@withContext Outcome.Ok(target)
                    }
                    is Outcome.Err -> {
                        part.delete()
                        lastError = attempt.message
                        Diag.w("update", "download failed: ${attempt.message}")
                        // 内容与摘要对不上，说明这个来源不可信，不再换别的地址重试。
                        if (attempt.message == CHECKSUM_FAILED) return@withContext attempt
                    }
                }
            }
            // 发布页带着校验文件却取不到，镜像就用不上；直连也失败时要说明是这个原因。
            if (release.sha256Url.isNotBlank() && expectedSha == null) {
                Outcome.Err("无法获取校验文件，请稍后重试")
            } else {
                Outcome.Err(lastError)
            }
        }

    private suspend fun fetchExpectedSha(url: String): String? {
        for (candidate in endpoints.mirrors.map { it + url }) {
            val text = fetchText(http.api, candidate) ?: continue
            parseSha256Text(text)?.let { return it }
        }
        return null
    }

    private suspend fun downloadTo(url: String, part: File, expectedSha: String?, onProgress: (Int) -> Unit): Outcome<Unit> {
        val request = try {
            get(url)
        } catch (_: IllegalArgumentException) {
            return Outcome.Err("下载失败，请稍后重试")
        }
        val job = coroutineContext[Job]
        return try {
            http.download.fetch(request) { response -> downloadBody(response, part, expectedSha, onProgress, job) }
                ?: Outcome.Err("下载失败，请稍后重试")
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            Diag.w("update", "download interrupted", e)
            Outcome.Err("下载失败，请稍后重试")
        }
    }

    private fun downloadBody(
        response: Response,
        part: File,
        expectedSha: String?,
        onProgress: (Int) -> Unit,
        job: Job?,
    ): Outcome<Unit> {
        if (!response.isSuccessful) return Outcome.Err("下载失败，请稍后重试")
        val body = response.body ?: return Outcome.Err("下载失败，请稍后重试")
        val out = part.outputStream()
        val copied = try {
            copyWithDigest(body.byteStream(), out, body.contentLength(), onProgress) { job?.ensureActive() }
        } finally {
            out.close()
        }
        if (body.contentLength() > 0L && copied.bytes != body.contentLength()) {
            part.delete()
            return Outcome.Err("下载失败，请稍后重试")
        }
        if (expectedSha != null && copied.sha256 != expectedSha) {
            part.delete()
            return Outcome.Err(CHECKSUM_FAILED)
        }
        return Outcome.Ok(Unit)
    }

    private fun get(url: String): Request = Request.Builder()
        .url(url)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "ez60-watch/$versionName")
        .build()

    // OkHttp 的调用是阻塞的，放到 IO 线程；取消要原样抛出，不能当成一次网络失败。
    private suspend fun <T> OkHttpClient.fetch(request: Request, block: (Response) -> T): T? =
        withContext(Dispatchers.IO) {
            try {
                newCall(request).execute().use(block)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diag.w("update", "request failed ${request.url.host}", e)
                null
            }
        }

    private suspend fun fetchText(client: OkHttpClient, url: String): String? {
        val request = try {
            get(url)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return client.fetch(request) { response -> if (response.isSuccessful) response.body?.string() else null }
    }

    private companion object {
        const val CHECKSUM_FAILED = "安装包校验未通过，已取消安装"
    }
}
