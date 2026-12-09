package net.neet.zoom.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.TechTheme

@Immutable
data class ZoomColors(
    val isDark: Boolean,
    /** 主题强调色 / 车漆主题色，按钮 / 开关 / 选中态的底色。 */
    val live: Color,
    val onLive: Color,
    /** 主题次强调色，用于流光与双色渐变。 */
    val accent2: Color,
    /** 主题高光边框色。 */
    val accentRim: Color,
    /** 主题色用在文字和小图标上的版本，保证读得清。 */
    val ink: Color,
    /** 舞台光：顶部氛围、地平线、流光。 */
    val tint: Color,
    /** 白黑灰车漆且选择车漆共生时为单色主题。 */
    val mono: Boolean,
    val accentSoft: Color,
    val onAccent: Color,
    val bg: Color,
    val bgTop: Color,
    val cardSolid: Color,
    val card2: Color,
    val card3: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val line: Color,
    val line2: Color,
    val sunkBd: Color,
    val track: Color,
    /** 充电中、已连接。 */
    val positive: Color,
    /** 未锁、未关。 */
    val attn: Color,
    /** 故障。 */
    val alert: Color,
    /** 红底 / 绿底上的图标。 */
    val onAlert: Color,
    val onPositive: Color,
    val knob: Color,
    val glass: Color,
    /** 玻璃面：从上到下的渐变 + 1px 边。深色页靠它分层，不用阴影。 */
    val glassTop: Color,
    val glassBottom: Color,
    val glassBd: Color,
    /** 圆按钮、图标底座的凹槽色。 */
    val well: Color,
    val cardBd: Color,
    val accentWash: Color,
    /** 远控 HUD / Toast 的底，比卡面高一档，避免和卡片糊在一起。 */
    val inverse: Color,
    val onInverse: Color,
    val onInverse2: Color,
    /** 反色面上的分隔与图标底座。反色面两套主题都是深的，所以这条恒为浅色。 */
    val inverseLine: Color,
    /** 悬浮 Tab 栏的底与高光边框。 */
    val bar: Color,
    val tabRim: Color,
    /** 首页车底的地面投影。深色页是氛围光晕，浅色页是冷灰阴影。 */
    val carShadow: Color,
    val glow: Color,
    /** 科技微点阵透明度与顶部环境光强度，随 techIntensity (0..3) 变化。 */
    val techGridAlpha: Float,
    val techGlowAlpha: Float,
)

private data class ThemeSpec(
    val live: Color,
    val accent2: Color,
    val inkDark: Color,
    val inkLight: Color,
    val bgDark: Color,
    val bgLight: Color,
    val mono: Boolean = false,
)

private fun resolveThemeSpec(paint: PaintId, techTheme: TechTheme, isDark: Boolean): ThemeSpec =
    when (techTheme) {
        TechTheme.Cyber -> ThemeSpec(
            live = Color(0xFF00D2E6),
            accent2 = Color(0xFF3B82F6),
            inkDark = Color(0xFF38E8FF),
            inkLight = Color(0xFF0284C7),
            bgDark = Color(0xFF090C11),
            bgLight = Color(0xFFF3F5F8),
        )
        TechTheme.Crimson -> ThemeSpec(
            live = Color(0xFFE1263B),
            accent2 = Color(0xFFFB7185),
            inkDark = Color(0xFFFF6B7B),
            inkLight = Color(0xFFBE1226),
            bgDark = Color(0xFF0C090A),
            bgLight = Color(0xFFF6F2F3),
        )
        TechTheme.Nebula -> ThemeSpec(
            live = Color(0xFF9333EA),
            accent2 = Color(0xFFC084FC),
            inkDark = Color(0xFFC4B5FD),
            inkLight = Color(0xFF7E22CE),
            bgDark = Color(0xFF09080F),
            bgLight = Color(0xFFF4F2F8),
        )
        TechTheme.Stealth -> ThemeSpec(
            live = Color(0xFF10B981),
            accent2 = Color(0xFF06B6D4),
            inkDark = Color(0xFF34D399),
            inkLight = Color(0xFF059669),
            bgDark = Color(0xFF050608),
            bgLight = Color(0xFFF0F4F2),
        )
        TechTheme.Paint -> {
            val tone = paintTone(paint, isDark)
            ThemeSpec(
                live = tone.live,
                accent2 = tone.tint,
                inkDark = tone.ink,
                inkLight = tone.ink,
                bgDark = Color(0xFF0A0C10),
                bgLight = Color(0xFFF2F4F7),
                mono = tone.mono,
            )
        }
    }

fun zoomColors(
    dark: Boolean,
    paint: PaintId,
    techTheme: TechTheme = TechTheme.Cyber,
    techIntensity: Int = 2,
    loginLock: Boolean = false,
): ZoomColors {
    val isDark = loginLock || dark
    val lv = techIntensity.coerceIn(0, 3)
    val techGridAlpha = when (lv) {
        0 -> 0f
        1 -> 0.03f
        2 -> 0.055f
        else -> 0.095f
    }
    val techGlowAlpha = when (lv) {
        0 -> 0f
        1 -> 0.08f
        2 -> 0.16f
        else -> 0.25f
    }
    val bdAlphaBoost = lv * 0.025f

    val spec = resolveThemeSpec(paint, techTheme, isDark)
    val ink = if (isDark) spec.inkDark else spec.inkLight
    val tint = if (spec.mono) {
        paintTone(paint, isDark).tint
    } else {
        ink
    }
    val onLive = if (spec.live.luminance() > 0.56f) Color(0xFF041318) else Color.White
    val onInk = if (ink.luminance() > 0.42f) Color(0xFF07090C) else Color.White

    return if (isDark) {
        val text = Color(0xFFF3F5F8)
        val bdColor = Color.White.copy(alpha = (0.08f + bdAlphaBoost).coerceAtMost(0.20f))
        ZoomColors(
            isDark = true,
            live = spec.live,
            onLive = onLive,
            accent2 = spec.accent2,
            accentRim = spec.live.copy(alpha = 0.44f),
            ink = ink,
            tint = tint,
            mono = spec.mono,
            accentSoft = ink.copy(alpha = 0.14f),
            onAccent = onInk,
            bg = if (loginLock) Color(0xFF050607) else spec.bgDark,
            bgTop = if (loginLock) Color(0xFF050607) else spec.bgDark,
            cardSolid = Color(0xFF121620),
            card2 = Color(0xFF1A202D),
            card3 = Color(0xFF232B3A),
            text = text,
            text2 = text.copy(alpha = 0.64f),
            text3 = text.copy(alpha = 0.42f),
            line = Color(0x16FFFFFF),
            line2 = Color(0x28FFFFFF),
            sunkBd = Color(0x10FFFFFF),
            track = Color(0x24FFFFFF),
            positive = Color(0xFF10B981),
            attn = Color(0xFFF59E0B),
            alert = Color(0xFFF43F5E),
            onAlert = Color.White,
            onPositive = Color(0xFF03150D),
            knob = Color.White,
            glass = Color(0xFF121620),
            glassTop = Color(0x16FFFFFF),
            glassBottom = Color(0x09FFFFFF),
            glassBd = bdColor,
            well = Color(0x11FFFFFF),
            cardBd = bdColor,
            accentWash = spec.live.copy(alpha = 0.14f),
            inverse = Color(0xFF1D2230),
            onInverse = text,
            onInverse2 = text.copy(alpha = 0.64f),
            inverseLine = Color(0x18FFFFFF),
            bar = Color(0xF5151923),
            tabRim = spec.live.copy(alpha = 0.36f),
            carShadow = tint.copy(alpha = 0.48f),
            glow = tint,
            techGridAlpha = techGridAlpha,
            techGlowAlpha = techGlowAlpha,
        )
    } else {
        val text = Color(0xFF0E131B)
        val onDark = Color(0xFFF5F6F8)
        val bdColor = Color(0xFF0E131B).copy(alpha = (0.07f + bdAlphaBoost * 0.6f).coerceAtMost(0.16f))
        ZoomColors(
            isDark = false,
            live = spec.live,
            onLive = onLive,
            accent2 = spec.accent2,
            accentRim = spec.live.copy(alpha = 0.34f),
            ink = ink,
            tint = tint,
            mono = spec.mono,
            accentSoft = spec.live.copy(alpha = 0.11f),
            onAccent = onInk,
            bg = spec.bgLight,
            bgTop = spec.bgLight,
            cardSolid = Color.White,
            card2 = Color(0xFFE9EEF5),
            card3 = Color(0xFFDFE5EE),
            text = text,
            text2 = text.copy(alpha = 0.62f),
            text3 = text.copy(alpha = 0.42f),
            line = Color(0x140E131B),
            line2 = Color(0x240E131B),
            sunkBd = Color(0x0D0E131B),
            track = Color(0x1F0E131B),
            positive = Color(0xFF059669),
            attn = Color(0xFFD97706),
            alert = Color(0xFFE11D48),
            onAlert = Color.White,
            onPositive = Color.White,
            knob = Color.White,
            glass = Color.White,
            glassTop = Color.White,
            glassBottom = Color(0xD9FFFFFF),
            glassBd = bdColor,
            well = Color(0xFFEDF1F7),
            cardBd = bdColor,
            accentWash = Color.Transparent,
            inverse = Color(0xFF121620),
            onInverse = onDark,
            onInverse2 = onDark.copy(alpha = 0.66f),
            inverseLine = Color(0x18FFFFFF),
            bar = Color(0xF8FFFFFF),
            tabRim = spec.live.copy(alpha = 0.28f),
            carShadow = Color(0x470F192D),
            glow = tint,
            techGridAlpha = techGridAlpha,
            techGlowAlpha = techGlowAlpha,
        )
    }
}

fun ZoomColors.backgroundBrush(): Brush = Brush.verticalGradient(listOf(bgTop, bg))

fun ZoomColors.glassBrush(): Brush = Brush.verticalGradient(listOf(glassTop, glassBottom))

val LocalZoomColors = staticCompositionLocalOf { zoomColors(true, PaintId.RedBt) }
