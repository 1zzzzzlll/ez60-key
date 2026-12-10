package net.neet.zoom.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.AppReleaseInfo

class ReleaseParserTest {
    private fun release(
        tag: String,
        vararg assets: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
    ): String {
        val list = assets.joinToString(",") {
            """{"name":"$it","browser_download_url":"https://github.com/1zzzzzlll/ez60-key/releases/download/$tag/$it","size":100}"""
        }
        return """{"tag_name":"$tag","name":"zoom $tag","draft":$draft,"prerelease":$prerelease,"assets":[$list]}"""
    }

    @Test
    fun `最新版是手机应用的发布时直接采用`() {
        val out = ReleaseParser.parseRelease(release("v0.2.8", "zoom-v0.2.8.apk", "zoom-v0.2.8.apk.sha256"))

        val info = assertIs<Outcome.Ok<AppReleaseInfo>>(out).value
        assertEquals("v0.2.8", info.tagName)
        assertEquals("zoom-v0.2.8.apk", info.apkName)
        assertEquals("https://github.com/1zzzzzlll/ez60-key/releases/download/v0.2.8/zoom-v0.2.8.apk.sha256", info.sha256Url)
    }

    @Test
    fun `最新版是手表应用的发布时 从发布列表里取最新的手机发布`() {
        val list = listOf(
            release("watch-v0.1.0", "ez60-watch-v0.1.0.apk"),
            release("v0.2.8", "zoom-v0.2.8.apk"),
            release("v0.2.7", "zoom-v0.2.7.apk"),
        ).joinToString(",", "[", "]")

        val out = ReleaseParser.parseNewestPhoneRelease(list)

        assertEquals("v0.2.8", assertIs<Outcome.Ok<AppReleaseInfo>>(out).value.tagName)
    }

    @Test
    fun `发布列表里跳过草稿和预发布`() {
        val list = listOf(
            release("watch-v0.1.0", "ez60-watch-v0.1.0.apk"),
            release("v0.3.0", "zoom-v0.3.0.apk", draft = true),
            release("v0.2.9", "zoom-v0.2.9.apk", prerelease = true),
            release("v0.2.8", "zoom-v0.2.8.apk"),
        ).joinToString(",", "[", "]")

        val out = ReleaseParser.parseNewestPhoneRelease(list)

        assertEquals("v0.2.8", assertIs<Outcome.Ok<AppReleaseInfo>>(out).value.tagName)
    }

    @Test
    fun `发布列表里没有手机应用的发布时返回错误`() {
        val list = listOf(release("watch-v0.1.0", "ez60-watch-v0.1.0.apk")).joinToString(",", "[", "]")

        assertIs<Outcome.Err>(ReleaseParser.parseNewestPhoneRelease(list))
        assertIs<Outcome.Err>(ReleaseParser.parseNewestPhoneRelease("not json"))
    }

    @Test
    fun `只有版本号形式的标签才算手机应用的发布`() {
        assertTrue(ReleaseParser.isPhoneReleaseTag("v0.2.8"))
        assertTrue(ReleaseParser.isPhoneReleaseTag("0.2.8"))
        assertFalse(ReleaseParser.isPhoneReleaseTag("watch-v0.1.0"))
        assertFalse(ReleaseParser.isPhoneReleaseTag(""))
    }
}
