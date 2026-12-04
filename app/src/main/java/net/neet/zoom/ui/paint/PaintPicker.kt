package net.neet.zoom.ui.paint

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.ui.res.carDrawable

/** 「主题色 · …」：白黑灰车漆统一用白（浅色页用黑），彩色车漆直接用色号。 */
@Composable
fun paintThemeNote(paint: PaintId): String {
    val c = ZoomTheme.colors
    return if (c.mono) {
        if (c.isDark) "主题色 · 白黑灰车漆统一用白" else "主题色 · 白黑灰车漆统一用黑"
    } else {
        "主题色 · 车漆色号 #%06X".format(Color(paint.swatch).toArgb() and 0xFFFFFF)
    }
}

/** 外观预览：车居中，脚下一条主题色地平线。 */
@Composable
fun PaintPreview(paint: PaintId, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    val plat = c.tint.copy(alpha = if (c.isDark) 0.62f else 0.48f)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(170.dp)
                .drawBehind {
                    val y = size.height - 22.dp.toPx()
                    drawRect(
                        Brush.radialGradient(
                            0f to c.tint.copy(alpha = 0.26f),
                            1f to Color.Transparent,
                            center = Offset(size.width / 2f, size.height * 0.7f),
                            radius = size.width * 0.5f,
                        ),
                    )
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.3f to plat,
                            0.7f to plat,
                            1f to Color.Transparent,
                        ),
                        topLeft = Offset(0f, y),
                        size = Size(size.width, 1.dp.toPx()),
                    )
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Crossfade(paint, label = "lk") { p ->
                Image(
                    painter = androidx.compose.ui.res.painterResource(p.carDrawable()),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(bottom = 14.dp)
                        .size(width = 300.dp, height = 150.dp),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomCenter,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            if (paint.blackTop) "${paint.label} · 黑顶" else paint.label,
            style = ZoomType.headline.copy(color = c.text),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(paintThemeNote(paint), style = ZoomType.subhead.copy(color = c.text2))
    }
}

/** 车漆圆片四列。选中的那颗放大一点，外面隔一圈底色再套一圈主题色。 */
@Composable
fun PaintGrid(current: PaintId, onPaint: (PaintId) -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PaintId.entries.toList().chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { p ->
                    PaintDot(
                        paint = p,
                        on = p == current,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPaint(p)
                        },
                    )
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PaintDot(paint: PaintId, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when {
            pressed -> 0.92f
            on -> 1.06f
            else -> 1f
        },
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
        label = "dot",
    )
    val swatch = Color(paint.swatch)
    Column(
        modifier.clickable(interactionSource = source, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .drawBehind {
                    if (on) {
                        drawCircle(c.live, radius = size.minDimension / 2f + 4.dp.toPx())
                        drawCircle(c.bg, radius = size.minDimension / 2f + 2.dp.toPx())
                    }
                }
                .clip(CircleShape)
                .background(swatch)
                .drawWithContent {
                    drawContent()
                    // 车漆的体积感：上亮下暗，外加一圈极细的高光边。
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.18f),
                            0.45f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.25f),
                        ),
                    )
                    drawCircle(Color.White.copy(alpha = 0.14f), style = Stroke(1.dp.toPx()))
                },
        ) {
            if (paint.blackTop) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(15.dp)
                        .background(BLACK_ROOF),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        BasicText(
            if (paint.blackTop) "${paint.label}\n黑顶" else "${paint.label}\n ",
            style = ZoomType.caption.copy(
                color = if (on) c.text else c.text2,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

/** 小号色点，给「我的」页车漆胶囊用。和 [PaintDot] 同一套体积感，黑顶车型顶部一条黑。 */
@Composable
fun PaintSwatch(paint: PaintId, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier
            .clip(CircleShape)
            .background(Color(paint.swatch))
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.25f),
                    ),
                )
                drawCircle(Color.White.copy(alpha = 0.18f), style = Stroke(1.dp.toPx()))
            },
    ) {
        if (paint.blackTop) {
            // 和 42dp 大色点里 15dp 的车顶同比例。
            Box(Modifier.fillMaxWidth().height(maxHeight * (15f / 42f)).background(BLACK_ROOF))
        }
    }
}

/** 双色车型的黑色车顶。是车漆，不是主题色。 */
private val BLACK_ROOF = Color(0xFF15171B)