package net.neet.zoom.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.model.Appearance

object ZoomDimens {
    /** 圆角默认常量：舞台 / 底部弹层、卡片、按钮 / 磁贴、药丸。 */
    val rStage: Dp = 26.dp
    val rCard: Dp = 16.dp
    val rCtl: Dp = 11.dp

    val rXl: Dp = rStage
    val rLg: Dp = rCard
    val rMd: Dp = rCtl
    val rSm: Dp = rCtl
    val rXs: Dp = 9.dp

    val cardGap: Dp = 11.dp
    val cardPad: Dp = 14.dp
    val pagePad: Dp = 20.dp
    val tabBar: Dp = 76.dp
    val nav: Dp = 54.dp
    val btn: Dp = 50.dp
    val btnS: Dp = 38.dp

    val cap: TextUnit = 11.sp
    val sm: TextUnit = 13.sp
    val md: TextUnit = 15.sp
    val lg: TextUnit = 17.sp
    val xl: TextUnit = 20.sp
    val xxl: TextUnit = 28.sp
}

@Immutable
data class ZoomDimensSpec(
    val rStage: Dp,
    val rCard: Dp,
    val rCtl: Dp,
    val rXl: Dp,
    val rLg: Dp,
    val rMd: Dp,
    val rSm: Dp,
    val rXs: Dp,
    val cardGap: Dp,
    val cardPad: Dp,
    val pagePad: Dp,
    val tabBar: Dp,
    val nav: Dp,
    val btn: Dp,
    val btnS: Dp,
    val uiScale: Float,
    val iconScale: Float,
    val techIntensity: Int,
    val cap: TextUnit = 11.sp,
    val sm: TextUnit = 13.sp,
    val md: TextUnit = 15.sp,
    val lg: TextUnit = 17.sp,
    val xl: TextUnit = 20.sp,
    val xxl: TextUnit = 28.sp,
)

fun zoomDimens(appearance: Appearance = Appearance()): ZoomDimensSpec {
    val s = appearance.uiScale.coerceIn(0.88f, 1.24f)
    val c = appearance.cornerStyle
    val rCard = c.cardDp.dp
    val rCtl = c.ctlDp.dp
    val rStage = (c.cardDp + 10f).dp
    return ZoomDimensSpec(
        rStage = rStage,
        rCard = rCard,
        rCtl = rCtl,
        rXl = rStage,
        rLg = rCard,
        rMd = rCtl,
        rSm = rCtl,
        rXs = (c.ctlDp - 2f).coerceAtLeast(6f).dp,
        cardGap = (11f * s).dp,
        cardPad = (14f * s).dp,
        pagePad = 20.dp,
        tabBar = (76f * s.coerceIn(0.92f, 1.16f)).dp,
        nav = 54.dp,
        btn = (50f * s.coerceIn(0.90f, 1.16f)).dp,
        btnS = (38f * s.coerceIn(0.90f, 1.16f)).dp,
        uiScale = s,
        iconScale = appearance.iconScale.coerceIn(0.85f, 1.45f),
        techIntensity = appearance.techIntensity.coerceIn(0, 3),
    )
}

val ZoomEase = androidx.compose.animation.core.CubicBezierEasing(0.22f, 0.9f, 0.28f, 1f)

/** 回弹：按钮落定、状态切换时用。 */
val ZoomSpring = androidx.compose.animation.core.CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

val LocalZoomDimens = staticCompositionLocalOf { zoomDimens() }
