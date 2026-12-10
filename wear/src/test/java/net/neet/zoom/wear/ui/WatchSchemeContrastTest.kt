package net.neet.zoom.wear.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import net.neet.zoom.wear.data.WatchAccentColour
import kotlin.test.Test
import kotlin.test.assertTrue

class WatchSchemeContrastTest {

    @Test
    fun `四种固定颜色的深浅两套配色 强调色与按钮文字的对比度都够`() {
        for (colour in WatchAccentColour.entries) {
            assertReadable("$colour dark", watchDarkScheme(colour.dark))
            assertReadable("$colour light", watchLightScheme(colour.light))
        }
    }

    @Test
    fun `任意灰度的强调色 深浅两套配色的对比度都够`() {
        for (value in 0..255 step 5) {
            val grey = 0xFF000000L or (value.toLong() shl 16) or (value.toLong() shl 8) or value.toLong()
            assertReadable("grey $value dark", watchDarkScheme(grey))
            assertReadable("grey $value light", watchLightScheme(grey))
        }
    }

    private fun assertReadable(name: String, scheme: androidx.wear.compose.material3.ColorScheme) {
        val ratio = contrast(scheme.primary, scheme.onPrimary)
        assertTrue(ratio >= 4.5f, "$name contrast $ratio")
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }
}
