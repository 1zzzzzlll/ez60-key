package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateTest {
    @Test
    fun versionComparisonHandlesStandardAndDevSuffixes() {
        assertTrue(isNewerAppVersion("0.2.3", "v0.2.4"))
        assertFalse(isNewerAppVersion("0.2.4", "v0.2.4"))
        assertFalse(isNewerAppVersion("0.2.4-dev", "v0.2.4"))
        assertTrue(isNewerAppVersion("0.2.4-dev", "v0.2.5"))
        assertFalse(isNewerAppVersion("0.2.4", "v0.2.3"))
        assertTrue(isNewerAppVersion("0.2.4", "v0.2.4.1"))
        assertFalse(isNewerAppVersion("0.2.5", "v0.2.5-beta1"))
        assertTrue(isNewerAppVersion("0.2.5-beta1", "v0.2.5"))
        assertFalse(isNewerAppVersion("0.2.4", ""))
        assertFalse(isNewerAppVersion("0.2.4", "latest"))
    }

    @Test
    fun parseSha256HandlesStandardAndBomInput() {
        val hex = "a3f0123456789abcdef0123456789abcdef0123456789abcdef0123456789abc"
        assertEquals(64, hex.length)
        assertEquals(hex, parseSha256Text("$hex  zoom-v0.2.4.apk\n"))
        assertEquals(hex, parseSha256Text("\uFEFF${hex.uppercase()} *zoom-v0.2.4.apk"))
        assertNull(parseSha256Text("invalid-hash zoom-v0.2.4.apk"))
    }

    @Test
    fun cleanReleaseNotesFormatsHeadingsAndLinks() {
        val raw = """
            ## ez60-key v0.2.4 (`versionCode = 64`)
            基于上游 [NEETLee/zoom](https://github.com/NEETLee/zoom)

            ### 本次更新
            - **GitHub 自动更新**
        """.trimIndent()
        val expected = """
            基于上游 NEETLee/zoom

            【本次更新】
            - GitHub 自动更新
        """.trimIndent()
        assertEquals(expected, cleanReleaseNotes(raw))
    }
}
