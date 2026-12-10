package net.neet.zoom.wear.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class WatchRelease(val tag: String, val version: String, val apkName: String, val apkUrl: String, val sha256Url: String)

object WatchReleases {
    const val TAG_PREFIX = "watch-v"

    private const val APK_PREFIX = "ez60-watch-"
    private const val CHECKSUM_SUFFIX = ".sha256"
    private val tagPattern = Regex("""^watch-v\d+\.\d+\.\d+$""")

    /**
     * 从 GitHub 的发布列表里取手表应用的新版本。列表按时间从新到旧，只看第一个正式发布：
     * 它没有手表安装包时不能退回更早的发布，否则会把旧版本当成新版本装上去。
     */
    fun parse(jsonText: String, downloadPrefix: String): WatchRelease? = runCatching {
        val releases = Json.parseToJsonElement(jsonText) as? JsonArray ?: return null
        for (element in releases) {
            val release = element as? JsonObject ?: continue
            if (release.flag("draft") || release.flag("prerelease")) continue
            val tag = release.text("tag_name")
            if (!tagPattern.matches(tag)) continue
            val assets = (release["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            val apk = assets.firstOrNull { asset ->
                val name = asset.text("name")
                name.startsWith(APK_PREFIX, ignoreCase = true) &&
                    name.endsWith(".apk", ignoreCase = true) &&
                    !name.contains("unsigned", ignoreCase = true) &&
                    asset.text("browser_download_url").startsWith(downloadPrefix)
            } ?: return null
            val apkName = apk.text("name")
            val checksumUrl = assets
                .firstOrNull { it.text("name").equals(apkName + CHECKSUM_SUFFIX, ignoreCase = true) }
                ?.text("browser_download_url")
                ?.takeIf { it.startsWith(downloadPrefix) }
                .orEmpty()
            return WatchRelease(
                tag = tag,
                version = tag.removePrefix(TAG_PREFIX),
                apkName = apkName,
                apkUrl = apk.text("browser_download_url"),
                sha256Url = checksumUrl,
            )
        }
        null
    }.getOrNull()

    // 镜像站出错时可能也返回 200，只有能读成列表的内容才算拿到了发布列表。
    fun isReleaseList(jsonText: String): Boolean =
        runCatching { Json.parseToJsonElement(jsonText) is JsonArray }.getOrDefault(false)

    // 调试版的版本名带着 -dev 后缀，比较版本时只看前面的版本号。
    fun installedVersion(versionName: String): String = versionName.substringBefore('-').trim()

    private fun JsonObject.flag(key: String): Boolean = this[key]?.jsonPrimitive?.booleanOrNull == true

    private fun JsonObject.text(key: String): String = this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
}
