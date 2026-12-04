package net.neet.zoom.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num

/** 原型 `.bento`：同一行卡片被撑到同一高度，标题置顶、数值贴底。 */
@Composable
fun ZoomBentoRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(ZoomTheme.dimens.cardGap),
        content = content,
    )
}

@Composable
fun RowScope.ZoomBentoCard(
    title: String,
    icon: ImageVector,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    zh: Boolean = false,
    unit: String? = null,
    bar: Float? = null,
    limit: Float? = null,
    visual: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomCard(
        modifier = modifier
            .weight(1f)
            .fillMaxHeight(),
        onClick = onClick,
        padding = PaddingValues(ZoomTheme.dimens.cardPad),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZoomIcon(icon, Modifier.size(17.dp), c.text2)
            Spacer(Modifier.width(6.dp))
            BasicText(
                title,
                style = ZoomType.subhead.copy(color = c.text2, fontWeight = FontWeight.Medium),
            )
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            buildAnnotatedString {
                append(value)
                if (unit != null) {
                    withStyle(SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.text2, letterSpacing = 0.sp)) {
                        append(" ")
                        append(unit)
                    }
                }
            },
            style = if (zh) {
                ZoomType.title2.copy(color = c.text)
            } else {
                ZoomType.title1.num().copy(color = c.text, fontWeight = FontWeight.SemiBold)
            },
        )
        if (visual != null) {
            Spacer(Modifier.height(8.dp))
            visual()
        } else if (bar != null) {
            Spacer(Modifier.height(9.dp))
            ZoomTickMeter(progress = bar, ticks = 14, charging = false)
        }
        Spacer(Modifier.height(5.dp))
        BasicText(
            subtitle,
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.weight(1f))
    }
}

@Composable
fun ZoomMiniBar(
    progress: Float,
    modifier: Modifier = Modifier,
    limit: Float? = null,
) {
    val c = ZoomTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(CircleShape)
            .background(c.card3),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(5.dp)
                .clip(CircleShape)
                .background(c.live),
        )
        if (limit != null) {
            Box(
                Modifier
                    .fillMaxWidth(limit.coerceIn(0f, 1f))
                    .fillMaxHeight(),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset(y = (-3).dp)
                        .width(1.5.dp)
                        .height(11.dp)
                        .background(c.text3, CircleShape),
                )
            }
        }
    }
}

/**
 * 分段电量表。EV 仪表的读法：有刻度、领先段略高、充电时有一道电流扫过。
 * 一条圆角条看起来像进度条组件；一排短刻度看起来像仪器。
 */
@Composable
fun ZoomTickMeter(
    progress: Float,
    modifier: Modifier = Modifier,
    ticks: Int = 22,
    charging: Boolean = false,
    accent: Color = ZoomTheme.colors.live,
    off: Color = ZoomTheme.colors.card3,
) {
    val p = progress.coerceIn(0f, 1f)
    val onCount = (p * ticks).toInt().coerceIn(0, ticks)
    val sweep = if (charging) {
        val s by rememberInfiniteTransition(label = "tick").animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
            label = "sw",
        )
        s
    } else {
        0f
    }
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val gap = 3.dp.toPx()
        val w = ((size.width - gap * (ticks - 1)) / ticks).coerceAtLeast(1f)
        val baseH = 7.dp.toPx()
        val onH = 11.dp.toPx()
        val leadH = 14.dp.toPx()
        repeat(ticks) { i ->
            val x = i * (w + gap)
            val h = when {
                i == onCount - 1 && onCount > 0 -> leadH
                i < onCount -> onH
                else -> baseH
            }
            val color = when {
                i == onCount - 1 && onCount > 0 -> accent
                i < onCount -> accent.copy(alpha = 0.78f)
                else -> off
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - h),
                size = androidx.compose.ui.geometry.Size(w, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
            )
        }
        if (charging) {
            val sw = size.width * 0.22f
            val sx = (size.width + sw) * sweep - sw
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, accent.copy(alpha = 0.45f), Color.Transparent),
                    startX = sx,
                    endX = sx + sw,
                ),
            )
        }
    }
}

/** 原型 `.g4`：四格（或 N 格）等宽等高。 */
@Composable
fun ZoomTileRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}
