package net.neet.zoom.core.wearsync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccentSyncCodecTest {

    @Test
    fun `颜色编码后再解码得到同样的两个颜色`() {
        val accent = SyncedAccent(dark = 0xFF6B7B, light = 0xBE1226)

        assertEquals(accent, AccentSyncCodec.decode(AccentSyncCodec.encode(accent)))
    }

    @Test
    fun `内容损坏时返回空`() {
        assertNull(AccentSyncCodec.decode("not json".toByteArray()))
        assertNull(AccentSyncCodec.decode(byteArrayOf()))
    }

    @Test
    fun `带有本版本不认识的字段时仍然可以解码`() {
        val bytes = """{"dark":255,"light":1234,"later_field":"x"}""".toByteArray()

        assertEquals(SyncedAccent(dark = 255, light = 1234), AccentSyncCodec.decode(bytes))
    }

    @Test
    fun `缺少浅色外观的颜色时解不出来`() {
        assertNull(AccentSyncCodec.decode("""{"dark":255}""".toByteArray()))
    }
}
