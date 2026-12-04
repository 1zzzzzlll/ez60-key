package net.neet.zoom.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import net.neet.zoom.core.model.PaintId
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * 车漆决定的主题色。
 *
 * - 有彩漆：[live] 就是车漆色号，按钮、开关、主按钮的底色原样用。
 * - 白黑灰：没有色相可取，深色页用白，浅色页用黑（白按钮放在白底上看不见）。
 *
 * [ink] 给文字和小图标：色相和彩度不动，漆色在深色页太暗、或在浅色页太浅时只调亮度。
 * [tint] 是舞台光（顶部氛围、地平线、流光）。
 */
@Immutable
data class PaintTone(
    val live: Color,
    val onLive: Color,
    val ink: Color,
    val tint: Color,
    val mono: Boolean,
)

fun paintTone(paint: PaintId, dark: Boolean): PaintTone {
    val swatch = Color(paint.swatch)
    val o = swatch.toOklch()
    if (o.c < MONO_CHROMA) {
        return if (dark) {
            PaintTone(MONO_DARK, Color(0xFF0A0B0D), MONO_DARK, Color(0xFFD5DCE6), mono = true)
        } else {
            PaintTone(MONO_LIGHT, Color.White, MONO_LIGHT, Color(0xFF8C96A6), mono = true)
        }
    }
    val ink = when {
        dark && o.l < 0.72f -> oklch(0.74f, o.c, o.h)
        !dark && o.l > 0.62f -> oklch(0.50f, o.c, o.h)
        else -> swatch
    }
    val onLive = if (o.l > 0.65f) Color(0xFF0A0B0D) else Color.White
    return PaintTone(swatch, onLive, ink, ink, mono = false)
}

private const val MONO_CHROMA = 0.04f
private val MONO_DARK = Color(0xFFF5F6F8)
private val MONO_LIGHT = Color(0xFF16181D)

internal data class Oklch(val l: Float, val c: Float, val h: Float)

internal fun Color.toOklch(): Oklch {
    fun lin(v: Float) = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    val r = lin(red)
    val g = lin(green)
    val b = lin(blue)
    val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    val ll = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
    val aa = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
    val bb = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
    val h = Math.toDegrees(atan2(bb, aa).toDouble()).toFloat().let { if (it < 0) it + 360f else it }
    return Oklch(ll, hypot(aa, bb), h)
}

/** 超出 sRGB 时保持亮度和色相，往下收彩度。 */
internal fun oklch(l: Float, c: Float, h: Float): Color {
    var lo = 0f
    var hi = c
    var best = toSrgb(l, 0f, h) ?: return Color(l, l, l)
    toSrgb(l, c, h)?.let { return it }
    repeat(18) {
        val mid = (lo + hi) / 2f
        val rgb = toSrgb(l, mid, h)
        if (rgb != null) { best = rgb; lo = mid } else hi = mid
    }
    return best
}

private fun toSrgb(l: Float, c: Float, h: Float): Color? {
    val rad = Math.toRadians(h.toDouble())
    val a = c * cos(rad).toFloat()
    val b = c * sin(rad).toFloat()
    val l3 = (l + 0.3963377774f * a + 0.2158037573f * b).pow(3)
    val m3 = (l - 0.1055613458f * a - 0.0638541728f * b).pow(3)
    val s3 = (l - 0.0894841775f * a - 1.2914855480f * b).pow(3)
    val r = 4.0767416621f * l3 - 3.3077115913f * m3 + 0.2309699292f * s3
    val g = -1.2684380046f * l3 + 2.6097574011f * m3 - 0.3413193965f * s3
    val bl = -0.0041960863f * l3 - 0.7034186147f * m3 + 1.7076147010f * s3
    val eps = 1e-4f
    if (listOf(r, g, bl).any { it < -eps || it > 1f + eps }) return null
    fun gam(v: Float): Float {
        val x = v.coerceIn(0f, 1f)
        return if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1f / 2.4f) - 0.055f
    }
    return Color(gam(r), gam(g), gam(bl))
}
