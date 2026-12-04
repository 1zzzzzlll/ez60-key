package net.neet.zoom.core.designsystem.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object ZoomDimens {
    /** 圆角只有 4 种：舞台 / 底部弹层、卡片、按钮 / 磁贴、药丸（全圆角，用 CircleShape）。 */
    val rStage: Dp = 28.dp
    val rCard: Dp = 20.dp
    val rCtl: Dp = 14.dp

    /** 旧名，映射到上面 3 档；页面迁移完后删除。 */
    val rXl: Dp = rStage
    val rLg: Dp = rCard
    val rMd: Dp = rCtl
    val rSm: Dp = rCtl
    val rXs: Dp = 9.dp

    val cardGap: Dp = 12.dp
    val cardPad: Dp = 16.dp
    val pagePad: Dp = 20.dp
    val tabBar: Dp = 76.dp
    val nav: Dp = 54.dp
    val btn: Dp = 52.dp
    val btnS: Dp = 40.dp

    /** 旧字号名，对齐到 [ZoomType] 的 7 级；新代码直接用 ZoomType。 */
    val cap: TextUnit = 11.sp
    val sm: TextUnit = 13.sp
    val md: TextUnit = 15.sp
    val lg: TextUnit = 17.sp
    val xl: TextUnit = 20.sp
    val xxl: TextUnit = 28.sp
}

val ZoomEase = androidx.compose.animation.core.CubicBezierEasing(0.22f, 0.9f, 0.28f, 1f)

/** 回弹：按钮落定、状态切换时用。 */
val ZoomSpring = androidx.compose.animation.core.CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)

val LocalZoomDimens = staticCompositionLocalOf { ZoomDimens }
