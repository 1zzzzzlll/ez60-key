package net.neet.zoom.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.neet.zoom.BuildConfig
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.AppReleaseInfo
import net.neet.zoom.core.model.cleanAppVersionName
import net.neet.zoom.core.model.parseSha256Text
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

enum class InstallResult {
    Launched,
    NeedsPermission,
    MissingFile,
    Failed,
}

@Singleton
class AppUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_update", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    // 必须用独立的客户端：NetworkModule 注入的 OkHttpClient 带了车控/社区拦截器和签名头。
    private val apiClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient = apiClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val downloadClient = apiClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun shouldAutoCheck(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - prefs.getLong(KEY_LAST_AUTO_CHECK_MS, 0L) >= AUTO_CHECK_INTERVAL_MS

    fun markAutoChecked(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_AUTO_CHECK_MS, nowMs).apply()
    }

    fun isTagIgnored(tag: String): Boolean =
        tag.isNotBlank() && prefs.getString(KEY_IGNORED_TAG, "") == tag

    fun ignoreTag(tag: String) {
        if (tag.isBlank()) return
        prefs.edit().putString(KEY_IGNORED_TAG, tag).apply()
    }

    suspend fun fetchLatestRelease(): Outcome<AppReleaseInfo> = withContext(Dispatchers.IO) {
        // 1. 首选 GitHub REST API 直连，拿到完整 Release 说明与文件大小。
        val apiDirect = fetchFromReleaseApi(API_LATEST_URL)
        if (apiDirect is Outcome.Ok) return@withContext apiDirect
        if (apiDirect is Outcome.Err && apiDirect.code == NO_STABLE_RELEASE_CODE) {
            return@withContext apiDirect
        }

        // 2. 次选 GitHub Web latest 302 重定向，避开未鉴权 REST API 60次/小时限流。
        val webRedirect = fetchFromWebLatestRedirect()
        if (webRedirect is Outcome.Ok) return@withContext webRedirect

        // 3. 兜底通过国内镜像代理请求 GitHub Release API，严格校对下载地址仍指向本仓库官方 Release。
        val apiMirror = fetchFromReleaseApi("https://ghfast.top/$API_LATEST_URL")
        if (apiMirror is Outcome.Ok) return@withContext apiMirror

        Diag.w("update", "fetchLatestRelease failed")
        Outcome.Err("连接 GitHub 检查更新失败，请检查网络后重试")
    }

    fun cachedReadyApk(info: AppReleaseInfo): File? {
        val safeName = safeApkName(info.apkName)
        val file = File(updatesDir(), safeName)
        if (!file.exists() || file.length() <= 0L) return null
        if (!isValidZoomApk(file)) return null
        val verifiedSha = prefs.getString("verified_sha_$safeName", "").orEmpty()
        if (verifiedSha.isNotBlank()) {
            val expectedLen = prefs.getLong("verified_len_$safeName", -1L)
            val expectedMtime = prefs.getLong("verified_mtime_$safeName", -1L)
            if (file.length() != expectedLen || file.lastModified() != expectedMtime) {
                return null
            }
        }
        return file
    }

    suspend fun downloadApk(
        info: AppReleaseInfo,
        onProgress: (downloaded: Long, total: Long, percent: Int) -> Unit,
    ): Outcome<File> = withContext(Dispatchers.IO) {
        val dir = updatesDir().also { it.mkdirs() }
        val safeName = safeApkName(info.apkName)
        pruneStaleFiles(dir, safeName)

        val expectedSha = if (info.sha256Url.isNotBlank()) {
            val shaResult = fetchExpectedSha256(info.sha256Url)
            if (shaResult == null) {
                return@withContext Outcome.Err("无法获取 SHA-256 校验文件，请稍后重试或用浏览器下载")
            }
            shaResult
        } else {
            null
        }

        val target = File(dir, safeName)
        if (target.exists() && target.length() > 0L) {
            val actualSha = computeFileSha256(target)
            if ((expectedSha == null || actualSha == expectedSha) && isValidZoomApk(target)) {
                saveVerifiedStamp(safeName, target, actualSha)
                val size = target.length()
                onProgress(size, size, 100)
                Diag.i("update", "hit verified cache $safeName bytes=$size")
                return@withContext Outcome.Ok(target)
            }
            target.delete()
        }

        val part = File(dir, "$safeName.part")
        var lastError = "下载安装包失败，请检查网络或用浏览器下载"
        for (prefix in MIRROR_PREFIXES) {
            coroutineContext.ensureActive()
            // 安全原则：如果未能拿到期望的 SHA-256，绝不从第三方镜像下载未校验 APK。
            if (prefix.isNotEmpty() && expectedSha == null) {
                Diag.w("update", "skip mirror without sha256 prefix=$prefix")
                continue
            }
            val url = prefix + info.apkUrl
            val attempt = tryDownloadCandidate(
                url = url,
                part = part,
                expectedSha = expectedSha,
                onProgress = onProgress,
            )
            when (attempt) {
                is Outcome.Ok -> {
                    val digest = attempt.value
                    if (target.exists()) target.delete()
                    val moved = part.renameTo(target)
                    if (!moved) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    saveVerifiedStamp(safeName, target, digest)
                    Diag.i("update", "downloaded & verified $safeName via=${if (prefix.isEmpty()) "direct" else prefix}")
                    return@withContext Outcome.Ok(target)
                }
                is Outcome.Err -> {
                    part.delete()
                    lastError = attempt.message
                    Diag.w("update", "download failed via=${if (prefix.isEmpty()) "direct" else prefix}: ${attempt.message}")
                }
            }
        }
        Outcome.Err(lastError)
    }

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val started = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        if (!started) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    fun installApk(apkFile: File): InstallResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) return InstallResult.MissingFile
        if (!canInstallPackages()) return InstallResult.NeedsPermission
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apkFile)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            InstallResult.Launched
        } catch (t: Throwable) {
            Diag.e("update", "launch installer failed", t)
            InstallResult.Failed
        }
    }

    private fun fetchFromReleaseApi(url: String): Outcome<AppReleaseInfo> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", userAgent())
                .build()
            apiClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Outcome.Err("HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return Outcome.Err("empty body")
                parseReleaseJson(body)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Outcome.Err(t.message ?: "network error", t)
        }
    }

    private fun parseReleaseJson(raw: String): Outcome<AppReleaseInfo> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val draft = root["draft"]?.jsonPrimitive?.booleanOrNull == true
            val prerelease = root["prerelease"]?.jsonPrimitive?.booleanOrNull == true
            if (draft || prerelease) {
                return Outcome.Err("暂无正式版发布", code = NO_STABLE_RELEASE_CODE)
            }
            val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (tag.isBlank()) return Outcome.Err("missing tag_name")

            val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.startsWith("https://github.com/$REPO_OWNER/$REPO_NAME/") }
                ?: "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag"
            val title = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "ez60-key $tag" }
            val notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty()

            val assets = root["assets"]?.jsonArray?.mapNotNull { it as? JsonObject }.orEmpty()
            val apkAsset = assets
                .filter { obj ->
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val dl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    name.endsWith(".apk", ignoreCase = true) &&
                        !name.contains("unsigned", ignoreCase = true) &&
                        dl.startsWith(ALLOWED_DOWNLOAD_PREFIX)
                }
                .sortedByDescending { obj ->
                    obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().startsWith("zoom-")
                }
                .firstOrNull()
                ?: return Outcome.Err("missing apk asset")

            val apkName = apkAsset["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val apkUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val sizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L

            val shaAsset = assets.firstOrNull { obj ->
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val dl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.equals("$apkName.sha256", ignoreCase = true) && dl.startsWith(ALLOWED_DOWNLOAD_PREFIX)
            } ?: assets.firstOrNull { obj ->
                val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val dl = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                name.endsWith(".sha256", ignoreCase = true) && dl.startsWith(ALLOWED_DOWNLOAD_PREFIX)
            }
            val shaUrl = shaAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            Diag.i("update", "fetched release tag=$tag apk=$apkName size=$sizeBytes sha=${shaUrl.isNotBlank()}")
            Outcome.Ok(
                AppReleaseInfo(
                    tagName = tag,
                    versionName = cleanAppVersionName(tag),
                    title = title,
                    notes = notes,
                    apkName = apkName,
                    apkUrl = apkUrl,
                    sha256Url = shaUrl,
                    htmlUrl = htmlUrl,
                    sizeBytes = sizeBytes,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Outcome.Err(t.message ?: "parse error", t)
        }
    }

    private fun fetchFromWebLatestRedirect(): Outcome<AppReleaseInfo> {
        return try {
            val req = Request.Builder()
                .url(WEB_LATEST_URL)
                .header("User-Agent", userAgent())
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                if (resp.code !in 300..399) return Outcome.Err("HTTP ${resp.code}")
                val location = resp.header("Location").orEmpty()
                val idx = location.indexOf("/releases/tag/")
                if (idx < 0) return Outcome.Err("no tag redirect")
                val tag = location.substring(idx + "/releases/tag/".length).substringBefore('?').substringBefore('/').trim()
                if (!TAG_REGEX.matches(tag)) return Outcome.Err("invalid tag $tag")
                val apkName = "zoom-$tag.apk"
                val apkUrl = "${ALLOWED_DOWNLOAD_PREFIX}$tag/$apkName"
                Diag.i("update", "fetched release via redirect tag=$tag")
                Outcome.Ok(
                    AppReleaseInfo(
                        tagName = tag,
                        versionName = cleanAppVersionName(tag),
                        title = "ez60-key $tag",
                        notes = "",
                        apkName = apkName,
                        apkUrl = apkUrl,
                        sha256Url = "$apkUrl.sha256",
                        htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag",
                        sizeBytes = 0L,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Outcome.Err(t.message ?: "redirect error", t)
        }
    }

    private suspend fun fetchExpectedSha256(shaUrl: String): String? {
        for (prefix in MIRROR_PREFIXES) {
            coroutineContext.ensureActive()
            val url = prefix + shaUrl
            val digest = try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent())
                    .build()
                apiClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else parseSha256Text(resp.body?.string().orEmpty())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (digest != null) return digest
        }
        return null
    }

    private suspend fun tryDownloadCandidate(
        url: String,
        part: File,
        expectedSha: String?,
        onProgress: (downloaded: Long, total: Long, percent: Int) -> Unit,
    ): Outcome<String> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent())
                .build()
            downloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Outcome.Err("下载失败 (HTTP ${resp.code})")
                }
                val body = resp.body ?: return Outcome.Err("下载响应为空")
                val total = body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(8192)
                var downloaded = 0L
                var lastNotifyAt = 0L

                body.byteStream().use { input ->
                    FileOutputStream(part).use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            downloaded += n
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastNotifyAt >= 80L) {
                                lastNotifyAt = now
                                val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                                onProgress(downloaded, total, pct)
                            }
                        }
                        out.fd.sync()
                    }
                }

                if (downloaded <= 0L) return Outcome.Err("下载文件为空")
                if (total > 0L && downloaded != total) {
                    return Outcome.Err("安装包下载不完整，请重试")
                }
                val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                if (expectedSha != null && actualHex != expectedSha) {
                    return Outcome.Err("安装包 SHA-256 校验未通过，已拦截安装")
                }
                if (!isValidZoomApk(part)) {
                    return Outcome.Err("安装包包名校验失败，已拦截安装")
                }
                val finalTotal = if (total > 0L) total else downloaded
                onProgress(downloaded, finalTotal, 100)
                Outcome.Ok(actualHex)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Outcome.Err(t.message ?: "下载连接异常", t)
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun saveVerifiedStamp(safeName: String, file: File, sha256: String) {
        prefs.edit()
            .putString("verified_sha_$safeName", sha256)
            .putLong("verified_len_$safeName", file.length())
            .putLong("verified_mtime_$safeName", file.lastModified())
            .apply()
    }

    private fun isValidZoomApk(file: File): Boolean {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, 0)
        }
        return info?.packageName == EXPECTED_RELEASE_PKG
    }

    private fun updatesDir(): File = File(context.cacheDir, "updates")

    private fun safeApkName(raw: String): String {
        val cleaned = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (cleaned.endsWith(".apk", ignoreCase = true) && cleaned.length > 4) cleaned else "zoom-update.apk"
    }

    private fun pruneStaleFiles(dir: File, keepPrefix: String) {
        dir.listFiles()?.forEach { f ->
            if (f.isFile && !f.name.startsWith(keepPrefix)) {
                f.delete()
            }
        }
    }

    private fun userAgent(): String = "ez60-key/${BuildConfig.VERSION_NAME}"

    companion object {
        private const val REPO_OWNER = "1zzzzzlll"
        private const val REPO_NAME = "ez60-key"
        private const val API_LATEST_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        private const val WEB_LATEST_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"
        private const val ALLOWED_DOWNLOAD_PREFIX = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/"
        private val MIRROR_PREFIXES = listOf("", "https://ghfast.top/", "https://gh-proxy.com/")

        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private const val EXPECTED_RELEASE_PKG = "net.neet.zoom"
        private const val NO_STABLE_RELEASE_CODE = "NO_STABLE"
        private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_check_ms"
        private const val KEY_IGNORED_TAG = "ignored_tag"
        private val TAG_REGEX = Regex("""^v?\d+\.\d+\.\d+(?:-[0-9A-Za-z.]+)?$""")
    }
}
