package net.neet.zoom.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.ui.nav.SCENES_ENABLED
import net.neet.zoom.ui.nav.Tab
import kotlin.math.roundToInt

private data class TabEntry(val tab: Tab, val label: String, val icon: ImageVector)

/**
 * 悬浮科技胶囊标签栏：带平滑滑动选中胶囊、顶部高光边与主题发光指示线。
 */
@Composable
fun ZoomTabBar(tab: Tab, onTab: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    val entries = remember {
        buildList {
            add(TabEntry(Tab.Car, "车辆", ZoomIcons.Car))
            if (SCENES_ENABLED) add(TabEntry(Tab.Scene, "场景", ZoomIcons.Scene))
            add(TabEntry(Tab.Energy, "能量", ZoomIcons.Energy))
            add(TabEntry(Tab.Me, "我的", ZoomIcons.Me))
        }
    }
    val selectedIdx = entries.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    val sliderPos by animateFloatAsState(
        targetValue = selectedIdx.toFloat(),
        animationSpec = tween(280, easing = ZoomEase),
        label = "tab-slider",
    )
    val barHeight = (64f * d.uiScale.coerceIn(0.92f, 1.16f)).dp
    val shape = CircleShape

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
            .height(barHeight)
            .shadow(
                elevation = 18.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.45f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (c.isDark) 0.55f else 0.18f),
            )
            .clip(shape)
            .background(c.bar)
            .border(1.dp, if (c.isDark) c.tabRim else c.line, shape)
            .drawBehind {
                if (c.techGlowAlpha > 0f || c.isDark) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.25f to c.accentRim,
                            0.5f to c.ink.copy(alpha = 0.7f),
                            0.75f to c.accentRim,
                            1f to Color.Transparent,
                        ),
                        start = Offset(size.width * 0.18f, 1f),
                        end = Offset(size.width * 0.82f, 1f),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
            .padding(5.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val slotW = maxWidth / entries.size
            val offsetPx = with(androidx.compose.ui.platform.LocalDensity.current) {
                (slotW * sliderPos).toPx().roundToInt()
            }
            Box(
                Modifier
                    .offset { IntOffset(offsetPx, 0) }
                    .width(slotW)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(c.accentSoft)
                    .border(1.dp, c.accentRim, shape),
            )
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                entries.forEach { item ->
                    TabItem(
                        label = item.label,
                        icon = item.icon,
                        on = item.tab == tab,
                        modifier = Modifier.weight(1f),
                        click = { onTab(item.tab) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabItem(
    label: String,
    icon: ImageVector,
    on: Boolean,
    modifier: Modifier = Modifier,
    click: () -> Unit,
) {
    val c = ZoomTheme.colors
    val tint by animateColorAsState(
        if (on) c.ink else c.text3,
        tween(220, easing = ZoomEase),
        label = "tab-tint",
    )
    val scale by animateFloatAsState(
        if (on) 1f else 0.94f,
        tween(220, easing = ZoomEase),
        label = "tab-scale",
    )
    val dotW by animateFloatAsState(
        if (on) 14f else 0f,
        tween(240, easing = ZoomEase),
        label = "tab-dot",
    )
    Column(
        modifier
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = click,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ZoomIcon(if (on) ZoomIcons.filled(icon) else icon, Modifier.size(21.dp), tint)
        Spacer(Modifier.height(2.dp))
        BasicText(
            label,
            style = ZoomType.caption.copy(color = tint, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(2.dp))
        Box(
            Modifier
                .width(dotW.dp)
                .height(2.dp)
                .clip(CircleShape)
                .background(if (on) c.ink else Color.Transparent),
        )
    }
}
