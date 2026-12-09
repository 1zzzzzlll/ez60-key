package net.neet.zoom.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.VectorPainter

@Composable
fun ZoomCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(ZoomTheme.dimens.cardPad),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ZoomTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.zoomClickable(scale = 0.98f, onClick = onClick) else Modifier)
            .zoomSurface(c, ZoomTheme.dimens.rCard)
            .padding(padding),
        content = content,
    )
}

/**
 * 从底部升起的抽屉。内容矮就贴着内容高，内容高就限高并可滚。
 *
 * 车漆 / 车辆健康 / PIN 都走这里，底边留白只改这一处。
 *
 * 不要用 `fillMaxHeight(fraction)`：矮内容会撑出一片空白，高内容照样切。
 * 也不要不限高——`Column` 超出可用高度时不会滚，只会被自己的 `clip` 裁掉，
 * 于是最后几行（比如 PIN 键盘最后一排）直接消失。
 *
 * 遮罩画在 Activity 窗口里（见 [ZoomPortal]），才能盖住状态栏后面那一条。
 * 面板本身不透明：没有系统级模糊时，半透明只会把下层页面透上来发糊。
 */
@Composable
fun ZoomBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** 抽屉最多占屏幕多少高度，超过就滚。 */
    maxHeightFraction: Float = 0.9f,
    /** 轻蒙层模式：用于外观与尺寸控制台，方便同时看上方实车变化。 */
    lightScrim: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ZoomTheme.colors
    val bottomPad = sheetBottomPad()
    val density = LocalDensity.current
    val slidePx = with(density) { 52.dp.toPx() }
    val reveal = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(closing) {
        if (closing) {
            reveal.animateTo(0f, tween(170, easing = ZoomEase))
            onDismiss()
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(
                1f,
                spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }
    val close = {
        if (!closing) closing = true
    }
    ZoomPortal {
        BackHandler(onBack = close)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = reveal.value }
                .background(
                    when {
                        lightScrim && c.isDark -> Color(0x66040507)
                        lightScrim -> Color(0x40000000)
                        c.isDark -> Color(0xB3040507)
                        else -> Color(0x66000000)
                    },
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = close,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val cap = maxHeight * maxHeightFraction
            val shape = RoundedCornerShape(28.dp, 28.dp, 0.dp, 0.dp)
            Column(
                modifier
                    .fillMaxWidth()
                    .heightIn(max = cap)
                    .graphicsLayer { translationY = (1f - reveal.value) * slidePx }
                    .clip(shape)
                    .background(c.cardSolid)
                    .border(1.dp, if (c.isDark) c.accentRim.copy(alpha = 0.4f) else c.cardBd, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { },
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 2.dp)
                        .size(40.dp, 4.dp)
                        .clip(CircleShape)
                        .background(c.text3.copy(alpha = 0.55f)),
                )
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp, 12.dp, 18.dp, bottomPad),
                    content = content,
                )
            }
        }
    }
}

/** 导航栏高度 + 手势条余量。现在和页面同一窗口，可以直接读 Compose insets。 */
@Composable
private fun sheetBottomPad(): Dp {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return maxOf(nav, 12.dp) + 36.dp
}

/**
 * 居中弹窗：自己铺满全屏画 scrim，卡片走不透明底。
 */
@Composable
fun ZoomDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(ZoomTheme.dimens.cardPad),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = ZoomTheme.colors
    val reveal = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(closing) {
        if (closing) {
            reveal.animateTo(0f, tween(150, easing = ZoomEase))
            onDismiss()
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(
                1f,
                spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }
    val close = {
        if (!closing) closing = true
    }
    ZoomPortal {
        BackHandler(onBack = close)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = reveal.value }
                .background(if (c.isDark) Color(0xCC040507) else Color(0x66000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = close,
                )
                .safeDrawingPadding()
                .padding(horizontal = ZoomTheme.dimens.pagePad),
            contentAlignment = Alignment.Center,
        ) {
            val cap = maxHeight * 0.92f
            Column(
                modifier
                    .fillMaxWidth()
                    .heightIn(max = cap)
                    .graphicsLayer {
                        val s = 0.96f + 0.04f * reveal.value
                        scaleX = s
                        scaleY = s
                    }
                    .zoomSurfaceOpaque(c, ZoomTheme.dimens.rStage)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .verticalScroll(rememberScrollState())
                    .padding(padding),
                content = content,
            )
        }
    }
}

enum class ZoomButtonStyle { Primary, Secondary, Quiet }

@Composable
fun ZoomButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ZoomButtonStyle = ZoomButtonStyle.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    small: Boolean = false,
    /** > 0 时改成按满这么久才触发，按住期间填一层进度。给「点错了收不回来」的按钮用。 */
    holdMillis: Long = 0L,
    holdText: String = text,
) {
    val c = ZoomTheme.colors
    val h = if (small) ZoomTheme.dimens.btnS else ZoomTheme.dimens.btn
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
    var holding by remember { mutableStateOf(false) }
    val holdProgress by animateFloatAsState(
        if (holding) 1f else 0f,
        tween(if (holding) holdMillis.toInt() else 90, easing = ZoomEase),
        label = "zbtnhold",
    )
    val fg = when (style) {
        ZoomButtonStyle.Primary -> c.onLive
        ZoomButtonStyle.Secondary -> c.text
        ZoomButtonStyle.Quiet -> c.ink
    }
    Row(
        modifier
            .height(h)
            .then(if (enabled) Modifier else Modifier.graphicsLayer { alpha = 0.38f })
            .then(
                when {
                    !enabled -> Modifier
                    holdMillis > 0L -> Modifier.zoomPress(
                        holdMillis = holdMillis,
                        onHolding = { holding = it },
                        onTap = {},
                        onHold = onClick,
                    )
                    else -> Modifier.zoomClickable(onClick = onClick)
                },
            )
            .then(
                when (style) {
                    ZoomButtonStyle.Primary -> Modifier.clip(shape).background(c.live)
                    ZoomButtonStyle.Secondary -> Modifier.clip(shape).background(c.card2)
                    ZoomButtonStyle.Quiet -> Modifier
                },
            )
            .drawBehind {
                if (holdProgress > 0f) {
                    drawRect(fg.copy(alpha = 0.16f), size = size.copy(width = size.width * holdProgress))
                }
            }
            .padding(horizontal = if (small) 16.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            ZoomIcon(icon, Modifier.size(18.dp), fg)
            Spacer(Modifier.width(8.dp))
        }
        androidx.compose.foundation.text.BasicText(
            text = if (holding) holdText else text,
            style = (if (small) ZoomType.subhead else ZoomType.body).copy(color = fg, fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
fun ZoomIconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    round: Boolean = false,
) {
    val c = ZoomTheme.colors
    Box(
        modifier
            .size(40.dp)
            .zoomClickable(scale = 0.92f, onClick = onClick)
            .zoomSurface(c, if (round) 20.dp else ZoomTheme.dimens.rCtl),
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(icon, Modifier.size(20.dp), c.text)
    }
}

@Composable
fun ZoomIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = ZoomTheme.colors.text,
    scaleWithUser: Boolean = true,
) {
    val iconScale = if (scaleWithUser) ZoomTheme.dimens.iconScale.coerceIn(0.85f, 1.35f) else 1f
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = null,
        modifier = modifier.graphicsLayer {
            scaleX = iconScale
            scaleY = iconScale
        },
        colorFilter = ColorFilter.tint(tint),
    )
}

@Composable
fun ZoomInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
    Box(
        modifier
            .height(52.dp)
            .clip(shape)
            .background(c.well)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            androidx.compose.foundation.text.BasicText(
                placeholder,
                style = ZoomType.body.copy(color = c.text3),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            textStyle = ZoomType.body.copy(color = c.text),
            cursorBrush = SolidColor(c.ink),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

enum class PillKind { Neutral, Accent, Positive, Attn, Alert }

@Composable
fun ZoomPill(
    text: String,
    kind: PillKind = PillKind.Neutral,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val c = ZoomTheme.colors
    val color = when (kind) {
        PillKind.Neutral -> c.text2
        PillKind.Accent -> c.ink
        PillKind.Positive -> c.positive
        PillKind.Attn -> c.attn
        PillKind.Alert -> c.alert
    }
    val bg = when (kind) {
        PillKind.Neutral -> c.card2
        else -> color.copy(alpha = 0.14f)
    }
    Row(
        modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(bg)
            .padding(start = if (icon != null) 10.dp else 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            ZoomIcon(icon, Modifier.size(15.dp), color)
            Spacer(Modifier.width(6.dp))
        }
        androidx.compose.foundation.text.BasicText(
            text,
            maxLines = 1,
            style = ZoomType.subhead.copy(color = color, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
fun ZoomSection(
    title: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 26.dp, bottom = 10.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.text.BasicText(
            title,
            style = ZoomType.headline.copy(color = c.text),
        )
        Spacer(Modifier.weight(1f))
        if (action != null) {
            androidx.compose.foundation.text.BasicText(
                action,
                modifier = Modifier.clickable(enabled = onAction != null, onClick = { onAction?.invoke() }),
                style = ZoomType.subhead.copy(color = c.text2),
            )
        }
    }
}

@Composable
fun ZoomPageHeader(title: String, subtitle: String? = null) {
    val c = ZoomTheme.colors
    Column(Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 16.dp)) {
        androidx.compose.foundation.text.BasicText(
            title,
            style = ZoomType.title1.copy(color = c.text),
        )
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            androidx.compose.foundation.text.BasicText(
                subtitle,
                style = ZoomType.subhead.copy(color = c.text2),
            )
        }
    }
}

@Composable
fun ZoomListRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    showChevron: Boolean = true,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(
                Modifier
                    .padding(start = if (icon != null) 48.dp else 0.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(c.line),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = onClick != null,
                    onClick = { onClick?.invoke() },
                )
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Box(
                    Modifier
                        .size(36.dp)
                        .zoomChip(c, 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ZoomIcon(icon, Modifier.size(20.dp), c.text)
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                androidx.compose.foundation.text.BasicText(
                    title,
                    style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(1.dp))
                    androidx.compose.foundation.text.BasicText(
                        subtitle,
                        style = ZoomType.subhead.copy(color = c.text2),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.invoke(this)
            if (showChevron) {
                ZoomIcon(ZoomIcons.Chev, Modifier.size(18.dp), c.text3)
            }
        }
    }
}

@Composable
fun ZoomSwitch(on: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val c = ZoomTheme.colors
    val t by animateFloatAsState(
        if (on) 1f else 0f,
        spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "sw",
    )
    val track = androidx.compose.ui.graphics.lerp(c.card3, c.live, t.coerceIn(0f, 1f))
    // 白黑灰车漆在深色页的主题色是白，白轨道上的白钮会看不见。
    val knob = if (on && c.mono && c.isDark) Color(0xFF0A0B0D) else Color.White
    Box(
        modifier
            .size(51.dp, 31.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            ),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(CircleShape)
                .background(track),
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = 2.dp + 20.dp * t, y = 2.dp)
                .size(27.dp)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(knob),
        )
    }
}

@Composable
fun ZoomSegment(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
    Row(
        modifier
            .height(38.dp)
            .clip(shape)
            .background(c.card2)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by androidx.compose.animation.animateColorAsState(
                if (on) c.live else c.live.copy(alpha = 0f),
                tween(200, easing = ZoomEase),
                label = "seg",
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(11.dp))
                    .background(bg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.text.BasicText(
                    label,
                    style = ZoomType.subhead.num().copy(
                        color = if (on) c.onLive else c.text2,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
fun ZoomNavBar(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(ZoomTheme.dimens.nav)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ZoomIconButton(ZoomIcons.Back, onBack, round = true)
            Spacer(Modifier.weight(1f))
            trailing()
        }
        androidx.compose.foundation.text.BasicText(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 56.dp),
            style = ZoomType.headline.copy(color = c.text),
        )
    }
}

@Composable
fun ZoomTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    on: Boolean = false,
    caption: String? = null,
    holdMillis: Long = 0,
    onClick: () -> Unit,
    onHold: (() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    var holding by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        if (holding) 1f else 0f,
        tween(if (holding) holdMillis.toInt().coerceAtLeast(1) else 80),
        label = "hold",
    )
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCard)
    // 格子本身就是状态。中间那个灰圆不承载数据、不承载材质，是「半成品」最大的来源。
    Column(
        modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .defaultMinSize(minHeight = 92.dp)
            .zoomPress(
                holdMillis = holdMillis,
                onHolding = { holding = it },
                onTap = onClick,
                onHold = onHold,
            )
            .then(
                if (on) {
                    Modifier
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(c.live.copy(alpha = 0.20f), c.live.copy(alpha = 0.07f))))
                        .border(1.dp, c.live.copy(alpha = 0.38f), shape)
                } else {
                    Modifier.zoomSurface(c, ZoomTheme.dimens.rCard)
                },
            )
            .drawBehind {
                if (progress > 0f) {
                    drawRect(c.live.copy(alpha = 0.16f), size = size.copy(width = size.width * progress))
                }
            }
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.Start,
    ) {
        ZoomIcon(if (on) ZoomIcons.filled(icon) else icon, Modifier.size(22.dp), if (on) c.ink else c.text2)
        Column {
            androidx.compose.foundation.text.BasicText(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold),
            )
            if (caption != null) {
                androidx.compose.foundation.text.BasicText(
                    caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = ZoomType.caption.copy(color = if (on) c.ink else c.text3),
                )
            }
        }
    }
}

@Composable
fun HoldButton(
    text: String,
    holdLabel: String = "长按确认",
    millis: Long = 800,
    modifier: Modifier = Modifier,
    onConfirm: () -> Unit,
) {
    val c = ZoomTheme.colors
    var holding by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        if (holding) 1f else 0f,
        tween(if (holding) millis.toInt() else 90, easing = ZoomEase),
        label = "hbtn",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(ZoomTheme.dimens.btn)
            .clip(RoundedCornerShape(ZoomTheme.dimens.rCtl))
            .background(c.live)
            .zoomPress(
                holdMillis = millis,
                onHolding = { holding = it },
                onTap = {},
                onHold = onConfirm,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress)
                .background(c.onLive.copy(alpha = 0.16f)),
        )
        androidx.compose.foundation.text.BasicText(
            if (holding) holdLabel else text,
            modifier = Modifier.align(Alignment.Center),
            style = ZoomType.body.copy(color = c.onLive, fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
fun ZoomSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    step: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val c = ZoomTheme.colors
    val t = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(valueRange, step) {
                fun snap(x: Float): Float {
                    val raw = valueRange.start + (x / size.width).coerceIn(0f, 1f) * (valueRange.endInclusive - valueRange.start)
                    val stepped = ((raw - valueRange.start) / step).roundToInt() * step + valueRange.start
                    return stepped.coerceIn(valueRange.start, valueRange.endInclusive)
                }
                while (true) {
                    val down = awaitPointerEventScope { awaitFirstDown() }
                    onValueChange(snap(down.position.x))
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            change.consume()
                            onValueChange(snap(change.position.x))
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(c.card3),
        )
        Box(
            Modifier
                .fillMaxWidth(t)
                .height(6.dp)
                .clip(CircleShape)
                .background(c.live),
        )
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val x = (maxWidth - 24.dp) * t
            Box(
                Modifier
                    .padding(start = x)
                    .size(24.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}
