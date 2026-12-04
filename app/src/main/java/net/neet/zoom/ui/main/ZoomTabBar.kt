package net.neet.zoom.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.ui.nav.SCENES_ENABLED
import net.neet.zoom.ui.nav.Tab

/**
 * 悬浮胶囊。页面底部留白见 `zoomPanePadding`：胶囊 64 + 下边距 12 + 余量，改高度要一起改。
 *
 * 没有背景模糊（API 31 以下拿不到，31 以上 Compose 也只能糊自己），
 * 所以底色几乎不透明，否则滚到下面的字会透上来打架。
 */
@Composable
fun ZoomTabBar(tab: Tab, onTab: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    val shape = CircleShape
    Row(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 12.dp)
            .height(64.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.4f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (c.isDark) 0.5f else 0.18f),
            )
            .clip(shape)
            .background(c.bar)
            .border(1.dp, c.line, shape)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabItem("车辆", ZoomIcons.Car, tab == Tab.Car) { onTab(Tab.Car) }
        if (SCENES_ENABLED) TabItem("场景", ZoomIcons.Scene, tab == Tab.Scene) { onTab(Tab.Scene) }
        TabItem("能量", ZoomIcons.Energy, tab == Tab.Energy) { onTab(Tab.Energy) }
        TabItem("我的", ZoomIcons.Me, tab == Tab.Me) { onTab(Tab.Me) }
    }
}

@Composable
private fun RowScope.TabItem(
    label: String,
    icon: ImageVector,
    on: Boolean,
    click: () -> Unit,
) {
    val c = ZoomTheme.colors
    val iconTint by animateColorAsState(
        if (on) c.ink else c.text3,
        tween(220, easing = ZoomEase),
        label = "tab-icon",
    )
    val textTint by animateColorAsState(
        if (on) c.text else c.text3,
        tween(220, easing = ZoomEase),
        label = "tab-text",
    )
    val scale by animateFloatAsState(
        if (on) 1f else 0.94f,
        tween(220, easing = ZoomEase),
        label = "tab-scale",
    )
    Column(
        Modifier
            .weight(1f)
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
        ZoomIcon(if (on) ZoomIcons.filled(icon) else icon, Modifier.size(24.dp), iconTint)
        Spacer(Modifier.height(3.dp))
        BasicText(
            label,
            style = ZoomType.caption.copy(color = textTint, fontWeight = FontWeight.SemiBold),
        )
    }
}
