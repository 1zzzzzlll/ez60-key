package net.neet.zoom.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.theme.ZoomColors
import net.neet.zoom.core.designsystem.theme.ZoomDimens
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.glassBrush

/** 页面内边距：左右 20；底部给悬浮标签栏或二级页安全导航条留出充足滚动空间。 */
@Composable
fun zoomPanePadding(tabs: Boolean = true): PaddingValues {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(
        start = ZoomTheme.dimens.pagePad,
        end = ZoomTheme.dimens.pagePad,
        bottom = (if (tabs) 118.dp else 44.dp) + nav,
    )
}

/**
 * 玻璃卡。深色：极淡的白色渐变 + 1px 边，不用阴影，靠明度分层。
 * 浅色：纯白 + 一档冷色柔和阴影。
 */
fun Modifier.zoomSurface(
    colors: ZoomColors,
    radius: Dp = ZoomDimens.rCard,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .then(
            if (colors.isDark) Modifier
            else Modifier.shadow(10.dp, shape, ambientColor = Color(0x141E325A), spotColor = Color(0x1F1E325A)),
        )
        .clip(shape)
        .background(colors.glassBrush())
        .border(1.dp, colors.glassBd, shape)
}

/** 凹槽：图标底座、分段控件槽、地图底。 */
fun Modifier.zoomInset(colors: ZoomColors, radius: Dp = ZoomDimens.rCtl): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(colors.well)
}

/** 浮在页面上的面板（弹层、菜单）：先铺不透明底，再叠玻璃，避免透出下层内容。 */
fun Modifier.zoomSurfaceOpaque(colors: ZoomColors, radius: Dp = ZoomDimens.rCard): Modifier =
    clip(RoundedCornerShape(radius))
        .background(colors.cardSolid)
        .zoomSurface(colors, radius)

fun Modifier.zoomChip(colors: ZoomColors, radius: Dp = ZoomDimens.rCtl): Modifier =
    clip(RoundedCornerShape(radius)).background(colors.card2)
