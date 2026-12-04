package net.neet.zoom.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import net.neet.zoom.core.model.PaintId

@Immutable
data class ZoomColors(
    val isDark: Boolean,
    /** 车漆主题色，按钮 / 开关 / 选中态的底色。见 [PaintTone]。 */
    val live: Color,
    val onLive: Color,
    /** 主题色用在文字和小图标上的版本，保证读得清。 */
    val ink: Color,
    /** 舞台光：顶部氛围、地平线、流光。 */
    val tint: Color,
    /** 白黑灰车漆，主题色是黑白单色。 */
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
    /** 悬浮 Tab 栏的底：比页面背景实一点，透一点点内容。 */
    val bar: Color,
    /** 首页车底的地面投影。深色页是车漆色的光晕，浅色页是冷灰阴影。 */
    val carShadow: Color,
    val glow: Color,
)

fun zoomColors(dark: Boolean, paint: PaintId, loginLock: Boolean = false): ZoomColors {
    val isDark = loginLock || dark
    val tone = paintTone(paint, isDark)
    val onInk = if (tone.ink.luminance() > 0.4f) Color(0xFF0A0B0D) else Color.White
    return if (isDark) {
        val text = Color(0xFFF5F6F8)
        ZoomColors(
            isDark = true,
            live = tone.live,
            onLive = tone.onLive,
            ink = tone.ink,
            tint = tone.tint,
            mono = tone.mono,
            accentSoft = tone.ink.copy(alpha = 0.14f),
            onAccent = onInk,
            bg = if (loginLock) Color(0xFF050607) else Color(0xFF08090B),
            bgTop = if (loginLock) Color(0xFF050607) else Color(0xFF08090B),
            cardSolid = Color(0xFF141518),
            card2 = Color(0xFF1C1E22),
            card3 = Color(0xFF25282D),
            text = text,
            text2 = text.copy(alpha = 0.60f),
            text3 = text.copy(alpha = 0.38f),
            line = Color(0x14FFFFFF),
            line2 = Color(0x24FFFFFF),
            sunkBd = Color(0x0EFFFFFF),
            track = Color(0x24FFFFFF),
            positive = Color(0xFF3DD68C),
            attn = Color(0xFFF5A524),
            alert = Color(0xFFF2555A),
            onAlert = Color.White,
            onPositive = Color(0xFF06130C),
            knob = Color.White,
            glass = Color(0xFF141518),
            glassTop = Color(0x13FFFFFF),
            glassBottom = Color(0x07FFFFFF),
            glassBd = Color(0x16FFFFFF),
            well = Color(0x12FFFFFF),
            cardBd = Color(0x16FFFFFF),
            accentWash = tone.live.copy(alpha = 0.13f),
            inverse = Color(0xFF24262B),
            onInverse = text,
            onInverse2 = text.copy(alpha = 0.60f),
            inverseLine = Color(0x14FFFFFF),
            bar = Color(0xF5202226),
            carShadow = tone.tint.copy(alpha = 0.55f),
            glow = tone.tint,
        )
    } else {
        val text = Color(0xFF0E0F12)
        val onDark = Color(0xFFF5F6F8)
        ZoomColors(
            isDark = false,
            live = tone.live,
            onLive = tone.onLive,
            ink = tone.ink,
            tint = tone.tint,
            mono = tone.mono,
            accentSoft = tone.ink.copy(alpha = 0.10f),
            onAccent = onInk,
            bg = Color(0xFFEDF0F4),
            bgTop = Color(0xFFEDF0F4),
            cardSolid = Color.White,
            card2 = Color(0xFFECEEF1),
            card3 = Color(0xFFE1E4E8),
            text = text,
            text2 = text.copy(alpha = 0.58f),
            text3 = text.copy(alpha = 0.38f),
            line = Color(0x140E0F12),
            line2 = Color(0x240E0F12),
            sunkBd = Color(0x0D0E0F12),
            track = Color(0x1F0E0F12),
            positive = Color(0xFF12A150),
            attn = Color(0xFFC27803),
            alert = Color(0xFFD92D20),
            onAlert = Color.White,
            onPositive = Color(0xFF06130C),
            knob = Color.White,
            glass = Color.White,
            glassTop = Color.White,
            glassBottom = Color(0xCCFFFFFF),
            glassBd = Color(0x0D0F172A),
            well = Color(0xFFEEF1F5),
            cardBd = Color(0x0D0F172A),
            accentWash = Color.Transparent,
            inverse = Color(0xFF121317),
            onInverse = onDark,
            onInverse2 = onDark.copy(alpha = 0.62f),
            inverseLine = Color(0x14FFFFFF),
            bar = Color(0xF7FFFFFF),
            carShadow = Color(0x520F192D),
            glow = tone.tint,
        )
    }
}

fun ZoomColors.backgroundBrush(): Brush = Brush.verticalGradient(listOf(bgTop, bg))

fun ZoomColors.glassBrush(): Brush = Brush.verticalGradient(listOf(glassTop, glassBottom))

val LocalZoomColors = staticCompositionLocalOf { zoomColors(true, PaintId.RedBt) }
