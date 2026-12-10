package net.neet.zoom.wear.update

import net.neet.zoom.core.model.isNewerAppVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchReleasesTest {
    private val prefix = UpdateEndpoints.GitHub.downloadPrefix
    private val apk = "ez60-watch-watch-v0.2.0.apk"

    private fun release(
        tag: String = "watch-v0.2.0",
        draft: Boolean = false,
        prerelease: Boolean = false,
        assets: List<String> = emptyList(),
    ): String = buildString {
        append("{\"tag_name\":\"$tag\",\"draft\":$draft,\"prerelease\":$prerelease,\"assets\":[")
        assets.forEachIndexed { index, name ->
            if (index > 0) append(',')
            append("{\"name\":\"$name\",\"browser_download_url\":\"${prefix}$tag/$name\"}")
        }
        append("]}")
    }

    private fun list(vararg releases: String): String = releases.joinToString(prefix = "[", postfix = "]")

    @Test
    fun `取第一个正式发布里手表版本的安装包和校验文件`() {
        val text = list(
            release(tag = "v0.2.5", assets = listOf("zoom-v0.2.5.apk")),
            release(assets = listOf("ez60-watch-watch-v0.2.0.apk.sha256", apk, "zoom-v0.2.0.apk")),
            release(tag = "watch-v0.1.0", assets = listOf("ez60-watch-watch-v0.1.0.apk")),
        )

        assertEquals(
            WatchRelease(
                tag = "watch-v0.2.0",
                version = "0.2.0",
                apkName = apk,
                apkUrl = "${prefix}watch-v0.2.0/$apk",
                sha256Url = "${prefix}watch-v0.2.0/$apk.sha256",
            ),
            WatchReleases.parse(text, prefix),
        )
    }

    @Test
    fun `草稿和预发布都不算`() {
        val text = list(
            release(tag = "watch-v0.3.0", draft = true, assets = listOf("ez60-watch-watch-v0.3.0.apk")),
            release(tag = "watch-v0.2.0", prerelease = true, assets = listOf(apk)),
            release(tag = "watch-v0.1.0", assets = listOf("ez60-watch-watch-v0.1.0.apk")),
        )

        assertEquals("watch-v0.1.0", WatchReleases.parse(text, prefix)?.tag)
    }

    @Test
    fun `标签不是 watch-v 加三个数字的不算`() {
        val text = list(
            release(tag = "watch-v0.3"),
            release(tag = "watch-v0.3.0-beta", assets = listOf("ez60-watch-watch-v0.3.0-beta.apk")),
            release(tag = "v0.3.0", assets = listOf("ez60-watch-watch-v0.3.0.apk")),
            release(assets = listOf(apk)),
        )

        assertEquals("watch-v0.2.0", WatchReleases.parse(text, prefix)?.tag)
    }

    @Test
    fun `未签名的安装包和不在发布页下载地址下的安装包都不算`() {
        assertNull(WatchReleases.parse(list(release(assets = listOf("ez60-watch-watch-v0.2.0-unsigned.apk"))), prefix))

        val elsewhere = release(assets = listOf(apk)).replace(prefix, "https://example.invalid/")
        assertNull(WatchReleases.parse(list(elsewhere), prefix))
    }

    @Test
    fun `最新的手表发布没有安装包时不退回旧的发布`() {
        val text = list(
            release(tag = "watch-v0.3.0", assets = listOf("zoom-v0.3.0.apk")),
            release(assets = listOf(apk)),
        )

        assertNull(WatchReleases.parse(text, prefix))
    }

    @Test
    fun `没有校验文件时校验地址留空`() {
        val release = WatchReleases.parse(list(release(assets = listOf(apk))), prefix)

        assertEquals("", release?.sha256Url)
    }

    @Test
    fun `安装包和校验文件的名称不分大小写`() {
        val text = list(release(assets = listOf("EZ60-WATCH-WATCH-V0.2.0.APK.sha256", "EZ60-WATCH-WATCH-V0.2.0.APK")))

        assertEquals("EZ60-WATCH-WATCH-V0.2.0.APK", WatchReleases.parse(text, prefix)?.apkName)
        assertEquals(
            "${prefix}watch-v0.2.0/EZ60-WATCH-WATCH-V0.2.0.APK.sha256",
            WatchReleases.parse(text, prefix)?.sha256Url,
        )
    }

    @Test
    fun `内容不是发布列表时返回空`() {
        assertNull(WatchReleases.parse("not json", prefix))
        assertNull(WatchReleases.parse("""{"message":"API rate limit exceeded"}""", prefix))
        assertNull(WatchReleases.parse("[]", prefix))
    }

    @Test
    fun `只有能读成列表的回答才算检查成功`() {
        assertTrue(WatchReleases.isReleaseList("[]"))
        assertTrue(WatchReleases.isReleaseList(list(release(assets = listOf(apk)))))
        assertFalse(WatchReleases.isReleaseList("not json"))
        assertFalse(WatchReleases.isReleaseList("""{"message":"API rate limit exceeded"}"""))
    }

    @Test
    fun `调试版的版本名只取后缀前面的部分`() {
        assertEquals("0.1.0", WatchReleases.installedVersion("0.1.0-dev"))
        assertEquals("0.1.0", WatchReleases.installedVersion("0.1.0"))
    }

    @Test
    fun `调试版与正式版按同样的版本号比较`() {
        val release = WatchRelease("watch-v0.2.0", "0.2.0", apk, "", "")

        assertTrue(isNewerAppVersion(WatchReleases.installedVersion("0.1.0-dev"), release.version))
        assertTrue(isNewerAppVersion(WatchReleases.installedVersion("0.1.0"), release.version))
        assertFalse(isNewerAppVersion(WatchReleases.installedVersion("0.2.0-dev"), release.version))
        assertFalse(isNewerAppVersion(WatchReleases.installedVersion("0.2.1"), release.version))
    }
}
