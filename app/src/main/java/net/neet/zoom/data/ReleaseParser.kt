package net.neet.zoom.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.AppReleaseInfo
import net.neet.zoom.core.model.cleanAppVersionName

// 手机应用和手表应用的发布在同一个仓库里，标签以 watch- 开头的是手表应用的发布。
internal object ReleaseParser {
    const val REPO_OWNER = "1zzzzzlll"
    const val REPO_NAME = "ez60-key"
    const val ALLOWED_DOWNLOAD_PREFIX = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/"
    const val NO_STABLE_RELEASE_CODE = "NO_STABLE"

    private val json = Json { ignoreUnknownKeys = true }
    val PHONE_TAG = Regex("""^v?\d+\.\d+\.\d+(?:-[0-9A-Za-z.]+)?$""")

    fun isPhoneReleaseTag(tag: String): Boolean = PHONE_TAG.matches(tag)

    fun parseRelease(raw: String): Outcome<AppReleaseInfo> {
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

    /** 发布列表按时间从新到旧排列，取其中最新的一个手机应用的正式发布。 */
    fun parseNewestPhoneRelease(raw: String): Outcome<AppReleaseInfo> {
        val releases = try {
            json.parseToJsonElement(raw).jsonArray
        } catch (t: Throwable) {
            return Outcome.Err(t.message ?: "parse error", t)
        }
        for (element in releases) {
            val item = element as? JsonObject ?: continue
            if (!isPhoneReleaseTag(item["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty())) continue
            val parsed = parseRelease(item.toString())
            if (parsed is Outcome.Ok) return parsed
        }
        return Outcome.Err("missing phone release")
    }
}
