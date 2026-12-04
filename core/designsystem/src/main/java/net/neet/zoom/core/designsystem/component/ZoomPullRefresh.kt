package net.neet.zoom.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme

@Composable
fun ZoomPullRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = ZoomTheme.colors
    val density = LocalDensity.current
    val thresholdPx = with(density) { 110.dp.toPx() }
    val pullPx = remember { mutableFloatStateOf(0f) }
    val refreshingState = rememberUpdatedState(refreshing)
    val onRefreshState = rememberUpdatedState(onRefresh)

    val connection = remember(thresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (refreshingState.value) return Offset.Zero
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y >= 0f || pullPx.floatValue <= 0f) return Offset.Zero
                val consumed = minOf(pullPx.floatValue, -available.y)
                pullPx.floatValue -= consumed
                return Offset(0f, -consumed)
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (refreshingState.value) return Offset.Zero
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y <= 0f) return Offset.Zero
                val next = (pullPx.floatValue + available.y).coerceAtMost(thresholdPx * 2.2f)
                val eaten = next - pullPx.floatValue
                pullPx.floatValue = next
                return Offset(0f, eaten)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullPx.floatValue <= 0f && !refreshingState.value) return Velocity.Zero
                if (!refreshingState.value) {
                    if (pullPx.floatValue > thresholdPx) onRefreshState.value()
                    pullPx.floatValue = 0f
                }
                return available
            }
        }
    }

    LaunchedEffect(refreshing) {
        if (!refreshing) pullPx.floatValue = 0f
    }

    val indicatorPx = if (refreshing) {
        with(density) { 44.dp.toPx() }
    } else {
        (pullPx.floatValue * 0.55f).coerceAtMost(with(density) { 86.dp.toPx() })
    }
    val spin by rememberInfiniteTransition(label = "ptr").animateFloat(
        0f,
        360f,
        infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "spin",
    )
    val label = when {
        refreshing -> "正在同步车况…"
        pullPx.floatValue > thresholdPx -> "松手刷新"
        else -> "下拉刷新"
    }

    Column(modifier.nestedScroll(connection)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(with(density) { indicatorPx.toDp() }),
            contentAlignment = Alignment.Center,
        ) {
            if (indicatorPx > 8f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    ZoomIcon(
                        ZoomIcons.Sync,
                        Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = if (refreshing) spin else 0f },
                        c.text2,
                    )
                    BasicText(
                        label,
                        style = TextStyle(color = c.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}
