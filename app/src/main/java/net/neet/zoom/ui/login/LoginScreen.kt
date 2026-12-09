package net.neet.zoom.ui.login

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.R
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomInput
import net.neet.zoom.core.designsystem.component.ZoomSegment
import net.neet.zoom.core.designsystem.component.zoomPress
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.ui.paint.PaintGrid
import net.neet.zoom.ui.paint.PaintPreview

private class CenterReveal(private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val extra = size.width * 0.04f
        val half = size.width / 2f
        val w = half * progress + extra * progress
        return Outline.Rectangle(Rect(half - w, 0f, half + w, size.height))
    }
}

@Composable
fun LoginScreen(
    state: LoginUiState,
    themeMode: ThemeMode,
    paint: PaintId,
    onPhone: (String) -> Unit,
    onCode: (String) -> Unit,
    onSend: () -> Unit,
    onLogin: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onPaint: (PaintId) -> Unit,
    onOpenAppearance: (() -> Unit)? = null,
) {
    var play by remember { mutableIntStateOf(0) }
    var themeOpen by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val wing = painterResource(R.drawable.wing_body).intrinsicSize
    var headerH by remember { mutableStateOf(110.dp) }
    var formH by remember { mutableStateOf(0.dp) }
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp),
        ) {
            // 纵向放不下整车（键盘弹起、小屏）时收起标题，车保持原尺寸。
            // 只拿车和表单的原始高度来比，和标题收没收无关，不会来回跳。
            val carH = maxWidth * WING_WIDTH * (wing.height / wing.width)
            val showHeader = maxHeight - formH - carH - 16.dp >= headerH
            Column(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = showHeader,
                    enter = fadeIn(tween(220)) + expandVertically(tween(260, easing = ZoomEase)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(260, easing = ZoomEase)),
                ) {
                    LoginHeader(
                        onLogo = {
                            if (onOpenAppearance != null) onOpenAppearance() else themeOpen = true
                        },
                        modifier = Modifier.onSizeChanged { headerH = with(density) { it.height.toDp() } },
                    )
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    LoginHudBackdrop()
                    WingScene(play, Modifier.zoomPress(onTap = { play++ }))
                }
                LoginForm(
                    state = state,
                    onPhone = onPhone,
                    onCode = onCode,
                    onSend = onSend,
                    onLogin = onLogin,
                    modifier = Modifier.onSizeChanged { formH = with(density) { it.height.toDp() } },
                )
            }
        }
        if (themeOpen) {
            ThemeSheet(
                mode = themeMode,
                paint = paint,
                onTheme = onTheme,
                onPaint = onPaint,
                onDismiss = { themeOpen = false },
            )
        }
    }
}

private const val WING_WIDTH = 0.76f

/** 开门时车后那圈冷白光，是灯光本身的颜色，不随车漆变。 */
private val WING_HALO = Color(0x38D2E6FF)

@Composable
private fun LoginHeader(onLogo: () -> Unit, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    Column(modifier.padding(start = 8.dp, end = 8.dp, top = 32.dp)) {
        BasicText(
            buildAnnotatedString {
                append("zoom")
                withStyle(SpanStyle(color = c.ink)) { append(".") }
            },
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onLogo,
            ),
            style = ZoomType.title1.copy(color = c.text, fontSize = 42.sp, letterSpacing = (-1.6).sp),
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            "EZ-60 CONNECTED DIGITAL COCKPIT",
            style = ZoomType.caption.copy(color = c.ink, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(
            "Soul of motion.",
            style = ZoomType.subhead.copy(color = c.text2, letterSpacing = 0.6.sp),
        )
    }
}

@Composable
private fun LoginHudBackdrop() {
    val c = ZoomTheme.colors
    val radar = rememberInfiniteTransition(label = "login-radar")
    val r1 by radar.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "r1",
    )
    val r2 by radar.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "r2",
    )
    Canvas(Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxR = size.minDimension * 0.46f
        val pad = 16.dp.toPx()
        val cornerLen = 14.dp.toPx()
        val bClr = c.accentRim.copy(alpha = 0.55f)
        val sw = 1.2.dp.toPx()
        // 四角轻量 HUD 线框标尺
        drawLine(bClr, Offset(pad, pad), Offset(pad + cornerLen, pad), sw)
        drawLine(bClr, Offset(pad, pad), Offset(pad, pad + cornerLen), sw)
        drawLine(bClr, Offset(size.width - pad, pad), Offset(size.width - pad - cornerLen, pad), sw)
        drawLine(bClr, Offset(size.width - pad, pad), Offset(size.width - pad, pad + cornerLen), sw)
        drawLine(bClr, Offset(pad, size.height - pad), Offset(pad + cornerLen, size.height - pad), sw)
        drawLine(bClr, Offset(pad, size.height - pad), Offset(pad, size.height - pad - cornerLen), sw)
        drawLine(bClr, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - cornerLen, size.height - pad), sw)
        drawLine(bClr, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - cornerLen), sw)

        // 双波段细微 HUD 雷达扩散环
        listOf(r1, (r2 + 0.5f) % 1f).forEach { t ->
            drawCircle(
                color = c.live.copy(alpha = (1f - t) * 0.26f),
                radius = maxR * (0.38f + 0.62f * t),
                center = center,
                style = Stroke(1.dp.toPx()),
            )
        }
    }
}

@Composable
private fun LoginForm(
    state: LoginUiState,
    onPhone: (String) -> Unit,
    onCode: (String) -> Unit,
    onSend: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZoomTheme.colors
    Column(modifier) {
        ZoomCard {
            ZoomInput(state.phone, onPhone, "手机号", keyboardType = KeyboardType.Phone)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZoomInput(
                    state.code,
                    onCode,
                    "短信验证码",
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.width(10.dp))
                ZoomButton(
                    text = when {
                        state.sending -> "发送中"
                        state.countdown > 0 -> "${state.countdown}s"
                        else -> "获取验证码"
                    },
                    onClick = onSend,
                    style = ZoomButtonStyle.Secondary,
                    enabled = !state.sending && state.countdown == 0,
                )
            }
            Spacer(Modifier.height(14.dp))
            ZoomButton(
                text = if (state.loggingIn) "正在登录…" else "进入 zoom",
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.loggingIn,
            )
            if (state.error != null) {
                Spacer(Modifier.height(10.dp))
                BasicText(state.error, style = ZoomType.subhead.copy(color = c.alert))
            }
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            "登录即表示同意《用户协议》与《隐私政策》",
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            style = ZoomType.caption.copy(color = c.text3, textAlign = TextAlign.Center, lineHeight = 18.sp),
        )
    }
}

@Composable
private fun ThemeSheet(
    mode: ThemeMode,
    paint: PaintId,
    onTheme: (ThemeMode) -> Unit,
    onPaint: (PaintId) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomBottomSheet(onDismiss = onDismiss) {
        BasicText("主题", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(14.dp))
        ZoomSegment(
            listOf("浅色", "深色", "跟随系统"),
            when (mode) {
                ThemeMode.Light -> 0
                ThemeMode.Dark -> 1
                ThemeMode.System -> 2
            },
        ) {
            onTheme(listOf(ThemeMode.Light, ThemeMode.Dark, ThemeMode.System)[it])
        }
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("车漆", Modifier.weight(1f), style = ZoomType.headline.copy(color = c.text))
            BasicText("官方 8 色", style = ZoomType.subhead.copy(color = c.text3))
        }
        Spacer(Modifier.height(4.dp))
        PaintPreview(paint)
        Spacer(Modifier.height(18.dp))
        PaintGrid(paint, onPaint)
    }
}

@Composable
private fun WingScene(token: Int, modifier: Modifier = Modifier) {
    val body = remember { Animatable(0f) }
    val blade = remember { Animatable(0f) }
    val halo = remember { Animatable(0f) }
    LaunchedEffect(token) {
        val replay = token > 0
        if (!replay) {
            body.snapTo(0f)
            blade.snapTo(0f)
            halo.snapTo(0f)
            launch {
                delay(120)
                body.animateTo(1f, tween(1550, easing = CubicBezierEasing(0.22f, 0.9f, 0.28f, 1f)))
            }
            launch {
                delay(780)
                blade.animateTo(1f, tween(1450, easing = CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f)))
            }
            launch {
                delay(1150)
                halo.animateTo(1f, tween(1200, easing = CubicBezierEasing(0.22f, 0.9f, 0.28f, 1f)))
            }
        } else {
            blade.snapTo(0f)
            halo.snapTo(0f)
            launch {
                delay(40)
                blade.animateTo(1f, tween(1450, easing = CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f)))
            }
            launch {
                delay(280)
                halo.animateTo(1f, tween(1200, easing = CubicBezierEasing(0.22f, 0.9f, 0.28f, 1f)))
            }
        }
    }
    val brightness = 0.4f + 0.6f * body.value
    val matrix = ColorMatrix().apply {
        setToScale(brightness, brightness, brightness, 1f)
    }
    Box(modifier.fillMaxWidth(WING_WIDTH), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.wing_body),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(),
            contentScale = ContentScale.FillWidth,
            alpha = body.value,
            colorFilter = ColorFilter.colorMatrix(matrix),
        )
        Image(
            painter = painterResource(R.drawable.wing_blade),
            contentDescription = null,
            modifier = Modifier
                .matchParentSize()
                .clip(CenterReveal(blade.value)),
            contentScale = ContentScale.FillWidth,
            alpha = if (blade.value <= 0f) 0f else 1f,
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            WING_HALO.copy(alpha = 0.22f * halo.value),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
    }
}
