package net.neet.zoom.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import net.neet.zoom.core.model.PaintId
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaintToneTest {
    @Test
    fun neutralPaintsAreMonochrome() {
        for (p in listOf(PaintId.White, PaintId.WhiteBt, PaintId.Black, PaintId.Steel, PaintId.MoonBt)) {
            val dark = paintTone(p, dark = true)
            val light = paintTone(p, dark = false)
            assertTrue(dark.mono, "$p")
            assertEquals(Color(0xFFF5F6F8), dark.live, "$p dark")
            assertEquals(Color(0xFF16181D), light.live, "$p light")
        }
    }

    @Test
    fun colouredPaintsUseTheSwatchAsIs() {
        for (p in listOf(PaintId.BlueBt, PaintId.RedBt, PaintId.Purple)) {
            for (dark in listOf(true, false)) {
                val t = paintTone(p, dark)
                assertFalse(t.mono, "$p")
                assertEquals(Color(p.swatch), t.live, "$p dark=$dark")
            }
        }
    }

    @Test
    fun inkKeepsHueAndOnlyMovesLightness() {
        val swatch = Color(PaintId.Purple.swatch).toOklch()
        val ink = paintTone(PaintId.Purple, dark = true).ink.toOklch()
        assertTrue(abs(ink.l - 0.74f) < 0.01f, "l=${ink.l}")
        assertTrue(abs(ink.h - swatch.h) < 2f, "h=${ink.h} vs ${swatch.h}")
        assertTrue(abs(ink.c - swatch.c) < 0.01f, "c=${ink.c} vs ${swatch.c}")
    }

    @Test
    fun inkStaysWhenAlreadyReadable() {
        assertEquals(Color(PaintId.BlueBt.swatch), paintTone(PaintId.BlueBt, dark = true).ink)
        assertEquals(Color(PaintId.RedBt.swatch), paintTone(PaintId.RedBt, dark = false).ink)
    }

    @Test
    fun outOfGamutInkShrinksChroma() {
        // 魂动红提到 L=0.74 超出 sRGB，必须收彩度而不是溢出。
        val ink = paintTone(PaintId.RedBt, dark = true).ink
        listOf(ink.red, ink.green, ink.blue).forEach { assertTrue(it in 0f..1f) }
        assertTrue(abs(ink.toOklch().l - 0.74f) < 0.01f)
    }

    @Test
    fun oklchRoundTrips() {
        val c = Color(0xFF8FBDD1)
        val o = c.toOklch()
        val back = oklch(o.l, o.c, o.h)
        assertTrue(abs(back.red - c.red) < 0.004f && abs(back.green - c.green) < 0.004f && abs(back.blue - c.blue) < 0.004f)
    }
}
