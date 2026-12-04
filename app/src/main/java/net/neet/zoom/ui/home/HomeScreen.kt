package net.neet.zoom.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomIconButton
import net.neet.zoom.core.designsystem.component.ZoomPullRefresh
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.component.zoomPress
import net.neet.zoom.core.designsystem.component.zoomSurface
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomColors
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomNumFamily
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.ConfirmLevel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.applyControl
import net.neet.zoom.core.model.confirmVia
import net.neet.zoom.ui.res.carDrawable
import java.util.Locale

private enum class Quick { Lock, Ac, Window, Trunk, Find, Sentry }

@Composable
fun HomeScreen(
    session: Session?,
    carNickname: String = "",
    vehicle: VehicleSnapshot,
    paint: PaintId,
    ble: BleLinkState,
    bleKeyReady: Boolean = false,
    /** 蓝牙 RKE 可用。为真时高风险控车的确认降级成单击，见 [ControlCmd.confirmVia]。 */
    bleRke: Boolean = false,
    hud: HudState = HudState(),
    /** PIN 键盘开着：指令还没真正发出去，按钮要继续转圈等它。 */
    pinOpen: Boolean = false,
    onBell: () -> Unit,
    onAll: () -> Unit,
    onClimate: () -> Unit,
    onEnergy: () -> Unit,
    onGuard: () -> Unit,
    onHealth: () -> Unit,
    onCmd: (ControlCmd) -> Unit,
    /** 锁钮是按显示态取反的，交给 AppViewModel 先核对显示态还准不准。 */
    onLockToggle: (ControlCmd) -> Unit = onCmd,
    onSentry: (Boolean) -> Unit = {},
    onNav: () -> Unit,
    onPaint: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current

    // 乐观更新：点下去先按目标态画，外圈转到回执为止。
    // 成功后 AppViewModel 会把同样的目标态写进车况并钉住，这里只管「在路上」这一段。
    var pending by remember { mutableStateOf<Pair<Quick, ControlRequest>?>(null) }
    var sawRun by remember { mutableStateOf(false) }
    var popKey by remember { mutableStateOf<Quick?>(null) }
    var popToken by remember { mutableIntStateOf(0) }
    var sweepToken by remember { mutableIntStateOf(0) }
    var flashToken by remember { mutableIntStateOf(0) }
    val hudNow by rememberUpdatedState(hud)
    LaunchedEffect(pending, hud.running, pinOpen) {
        val p = pending ?: return@LaunchedEffect
        when {
            hud.running -> sawRun = true
            sawRun -> {
                sawRun = false
                if (hudNow.done && !hudNow.failed) {
                    popKey = p.first
                    popToken++
                    sweepToken++
                    if (p.first == Quick.Find) flashToken++
                    // 回执先到、车况后写：立刻撤掉乐观态会闪回旧状态一帧。
                    delay(1200)
                }
                pending = null
            }
            pinOpen -> Unit
            else -> {
                // 没跑起来：被拦下（比如 PIN 取消、不支持），别让按钮一直骗人。
                // 锁钮下发前可能要先现读一次车况（最多 2.5 秒），这段要继续转圈。
                delay(if (p.first == Quick.Lock) 3_000 else 1_500)
                pending = null
            }
        }
    }
    val shown = pending?.second?.let { vehicle.applyControl(it) } ?: vehicle

    fun fire(key: Quick, request: ControlRequest, send: () -> Unit) {
        if (pending != null) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        pending = key to request
        sawRun = false
        send()
    }

    fun send(key: Quick, cmd: ControlCmd) {
        fire(key, ControlRequest(cmd)) { if (key == Quick.Lock) onLockToggle(cmd) else onCmd(cmd) }
    }

    var confirm by remember { mutableStateOf<Pair<Quick, ControlCmd>?>(null) }
    fun tap(key: Quick, cmd: ControlCmd) {
        if (cmd.confirmVia(bleRke) == ConfirmLevel.Hold) {
            confirm = key to cmd
        } else {
            send(key, cmd)
        }
    }

    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        Ambient(listState)
        ZoomPullRefresh(
            refreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = zoomPanePadding(tabs = true),
            ) {
                item { TopBar(session, carNickname, shown, onBell) }
                item {
                    Column {
                        Hero(
                            vehicle = shown,
                            paint = paint,
                            sweepToken = sweepToken,
                            flashToken = flashToken,
                            onPaint = onPaint,
                        )
                        HeroMeta(shown, ble)
                    }
                }
                item(key = "quick") {
                    QuickRow(
                        v = shown,
                        busy = pending?.first,
                        popKey = popKey,
                        popToken = popToken,
                        onTap = ::tap,
                        onFind = {
                            fire(Quick.Find, ControlRequest(ControlCmd.RemoteSearchCar)) {
                                onCmd(ControlCmd.RemoteSearchCar)
                            }
                        },
                    )
                }
                item(key = "status") {
                    StatusList(
                        v = shown,
                        sentryBusy = pending?.first == Quick.Sentry,
                        onAll = onAll,
                        onClimate = onClimate,
                        onEnergy = onEnergy,
                        onGuard = onGuard,
                        onSentry = { on ->
                            val args = mapOf("sts" to if (on) "1" else "0", "lv" to vehicle.sentryLv.toString())
                            fire(Quick.Sentry, ControlRequest(ControlCmd.SetSentryMode, args)) { onSentry(on) }
                        },
                        onNav = onNav,
                        onHealth = onHealth,
                    )
                }
            }
        }
    }

    confirm?.let { (key, cmd) ->
        val (title, sub) = when (cmd) {
            ControlCmd.OpenWindow -> "打开车窗？" to "四门车窗降下透气，离车前记得关闭"
            ControlCmd.OpenTrunk -> "打开尾门？" to "请确认车尾附近没有人或障碍物"
            else -> "${cmd.label}？" to "远程操作，确认后下发"
        }
        ConfirmSheet(
            title = title,
            sub = sub,
            ok = cmd.label,
            onDismiss = { confirm = null },
            onOk = {
                confirm = null
                send(key, cmd)
            },
        )
    }
}

/** 车漆色的顶光，跟着列表一起滚走；往上多铺一截盖住状态栏。 */
@Composable
private fun Ambient(listState: LazyListState) {
    val c = ZoomTheme.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val color = c.tint.copy(alpha = if (c.isDark) 0.26f else 0.34f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(620.dp + top)
            .offset(y = -top)
            .graphicsLayer {
                translationY = if (listState.firstVisibleItemIndex == 0) {
                    -listState.firstVisibleItemScrollOffset.toFloat()
                } else {
                    -size.height
                }
            },
    ) {
        // radial-gradient(130% 62% at 50% 0%)：横向半径 1.3W，纵向 0.62H，用缩放把圆压成椭圆。
        val rx = size.width * 1.3f
        val ry = size.height * 0.62f
        scale(1f, ry / rx, pivot = Offset(size.width / 2f, 0f)) {
            drawRect(
                Brush.radialGradient(
                    0f to color,
                    0.72f to color.copy(alpha = 0f),
                    center = Offset(size.width / 2f, 0f),
                    radius = rx,
                ),
                topLeft = Offset.Zero,
                size = Size(size.width, size.height * rx / ry),
            )
        }
    }
}

@Composable
private fun TopBar(session: Session?, carNickname: String, v: VehicleSnapshot, onBell: () -> Unit) {
    val c = ZoomTheme.colors
    val warn = when {
        !v.doorsLocked -> "未锁车"
        !v.windowsClosed -> "车窗未关"
        v.trunkOpen -> "尾门未关"
        v.sunroofOpen -> "遮阳帘未关"
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                carNickname.ifBlank { session?.displayName ?: "我的爱车" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = ZoomType.headline.copy(color = c.text, letterSpacing = 0.01.em),
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dot = when {
                    v.stale -> c.text3
                    warn != null -> c.attn
                    else -> c.positive
                }
                Box(
                    Modifier
                        .size(12.dp)
                        .drawBehind {
                            if (!v.stale) drawCircle(dot.copy(alpha = 0.18f), radius = 6.dp.toPx())
                            drawCircle(dot, radius = 3.dp.toPx())
                        },
                )
                Spacer(Modifier.width(4.dp))
                AnimatedText(
                    warn ?: "已锁车 · 门窗已关",
                    ZoomType.subhead.copy(color = if (warn != null) c.attn else c.text2),
                )
            }
        }
        ZoomIconButton(ZoomIcons.Bell, onBell, round = true)
    }
}

/** 页面左右有 pagePad 的留白，舞台要顶到屏幕边。 */
private fun Modifier.bleed(h: Dp) = layout { m, cons ->
    val extra = h.roundToPx() * 2
    val w = cons.maxWidth + extra
    val p = m.measure(cons.copy(minWidth = w, maxWidth = w))
    layout(cons.maxWidth, p.height) { p.place(-extra / 2, 0) }
}

private val CAR_W = 410.dp
private val CAR_OUT = 140.dp
private val CAR_LIFT = 6.dp
private val FLOOR_Y = 22.dp

@Composable
private fun Hero(
    vehicle: VehicleSnapshot,
    paint: PaintId,
    sweepToken: Int,
    flashToken: Int,
    onPaint: () -> Unit,
) {
    val c = ZoomTheme.colors
    val plat = c.tint.copy(alpha = if (c.isDark) 0.62f else 0.48f)
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(sweepToken) {
        if (sweepToken == 0) return@LaunchedEffect
        sweep.snapTo(0f)
        sweep.animateTo(1f, tween(1100, easing = CubicBezierEasing(0.45f, 0.05f, 0.25f, 1f)))
        sweep.snapTo(0f)
    }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(flashToken) {
        if (flashToken == 0) return@LaunchedEffect
        flash.snapTo(0f)
        flash.animateTo(
            0f,
            keyframes {
                durationMillis = 1000
                0f at 0
                1f at 150
                0f at 400
                1f at 600
                0f at 1000
            },
        )
    }

    Box(
        Modifier
            .fillMaxWidth()
            .bleed(ZoomTheme.dimens.pagePad)
            .height(if (vehicle.hasFuel) 356.dp else 330.dp)
            .clipToBounds(),
    ) {
        // 地平线 + 车下的光，画在车后面。
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height - FLOOR_Y.toPx()
            val glowH = 52.dp.toPx()
            scale(1f, (glowH / 2f) / (size.width * 0.6f), pivot = Offset(size.width * 0.62f + size.width * 0.1f, y)) {
                drawCircle(
                    Brush.radialGradient(
                        0f to plat.copy(alpha = plat.alpha * 0.28f),
                        0.7f to Color.Transparent,
                        center = Offset(size.width * 0.72f, y),
                        radius = size.width * 0.6f,
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.72f, y),
                )
            }
            drawRect(
                Brush.horizontalGradient(
                    0f to Color.Transparent,
                    0.3f to plat.copy(alpha = plat.alpha * 0.55f),
                    0.7f to plat,
                    1f to plat.copy(alpha = plat.alpha * 0.6f),
                ),
                topLeft = Offset(0f, y),
                size = Size(size.width, 1.dp.toPx()),
            )

            val carLeft = size.width - CAR_W.toPx() + CAR_OUT.toPx()
            val gl = carLeft + CAR_W.toPx() * 0.06f
            val gr = carLeft + CAR_W.toPx() * 0.80f
            val gh = (if (c.isDark) 28.dp else 18.dp).toPx()
            val gb = size.height - (if (c.isDark) 2.dp else 6.dp).toPx()
            val shadow = c.carShadow
            val gcx = (gl + gr) / 2f
            val gcy = gb - gh / 2f
            val grx = (gr - gl) / 2f
            scale(1f, (gh / 2f) / grx, pivot = Offset(gcx, gcy)) {
                drawCircle(
                    Brush.radialGradient(
                        0f to shadow,
                        1f to Color.Transparent,
                        center = Offset(gcx, gcy),
                        radius = grx,
                    ),
                    radius = grx,
                    center = Offset(gcx, gcy),
                )
            }

            val p = sweep.value
            if (p > 0f) {
                val sw = 140.dp.toPx()
                val x = -160.dp.toPx() + (size.width + 190.dp.toPx()) * p
                val a = when {
                    p < 0.15f -> p / 0.15f
                    p > 0.85f -> (1f - p) / 0.15f
                    else -> 1f
                }
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, plat.copy(alpha = 0.5f * a), Color.Transparent),
                        startX = x - 20.dp.toPx(),
                        endX = x + sw + 20.dp.toPx(),
                    ),
                    topLeft = Offset(x - 20.dp.toPx(), y - 7.dp.toPx()),
                    size = Size(sw + 40.dp.toPx(), 15.dp.toPx()),
                )
                drawRoundRect(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            plat.copy(alpha = a),
                            Color.White.copy(alpha = a),
                            plat.copy(alpha = a),
                            Color.Transparent,
                        ),
                        startX = x,
                        endX = x + sw,
                    ),
                    topLeft = Offset(x, y - 1.dp.toPx()),
                    size = Size(sw, 3.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }

        // 车头特写：车宽固定，右侧故意伸出屏幕，只露一大半车身。
        Crossfade(
            targetState = paint,
            animationSpec = tween(450, easing = ZoomEase),
            label = "car",
            modifier = Modifier
                .fillMaxSize()
                .layout { m, cons ->
                    val w = CAR_W.roundToPx()
                    val p = m.measure(Constraints(minWidth = w, maxWidth = w))
                    layout(cons.maxWidth, cons.maxHeight) {
                        p.place(cons.maxWidth - w + CAR_OUT.roundToPx(), cons.maxHeight - p.height - CAR_LIFT.roundToPx())
                    }
                },
        ) { pid ->
            val f = flash.value
            Image(
                painter = painterResource(pid.carDrawable()),
                contentDescription = "EZ-60，长按换车漆",
                modifier = Modifier
                    .fillMaxWidth()
                    .zoomPress(holdMillis = 600, onTap = {}, onHold = onPaint),
                contentScale = ContentScale.FillWidth,
                colorFilter = if (f > 0f) {
                    val k = 1f + 0.4f * f
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(k, k, k, 1f) })
                } else {
                    null
                },
            )
        }

        RangeBlock(vehicle, Modifier.padding(start = 24.dp, top = if (vehicle.hasFuel) 4.dp else 14.dp))
    }
}

/**
 * 通道和同步时间放到地平线下面单独一行：塞在续航数字下面时，
 * 「85% · 云端控车 · 同步于 15:44:46」会一路伸到车顶底下。总里程同理，跟在通道后面。
 */
@Composable
private fun HeroMeta(v: VehicleSnapshot, ble: BleLinkState) {
    val c = ZoomTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp - ZoomTheme.dimens.pagePad, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val odo = odometerKm(v.totalOdometer)?.let { "总里程 $it km" }
        BasicText(
            listOfNotNull(if (v.charging) chargeNote(v) else channelLabel(ble), odo).joinToString(" · "),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            style = ZoomType.footnote.copy(color = if (v.charging) c.positive else c.text2),
        )
        // 光一个「16:57:14」看不出是什么时间，还容易被当成当前时刻。
        v.syncedAt.ifBlank { null }?.let {
            BasicText(
                "同步于 $it",
                maxLines = 1,
                style = ZoomType.footnote.num().copy(color = c.text3, fontWeight = FontWeight.Normal),
            )
        }
    }
}

@Composable
private fun RangeBlock(v: VehicleSnapshot, modifier: Modifier) {
    val c = ZoomTheme.colors
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                if (v.hasFuel) "综合续航" else "可续航",
                style = ZoomType.footnote.copy(color = c.text2, fontWeight = FontWeight.Normal),
            )
            Spacer(Modifier.width(8.dp))
            BasicText(
                "RANGE",
                style = ZoomType.caption.num().copy(color = c.text3, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.em),
            )
        }
        Spacer(Modifier.height(if (v.hasFuel) 4.dp else 8.dp))
        BasicText(
            buildAnnotatedString {
                append(v.totalRangeMile.toString())
                withStyle(
                    SpanStyle(
                        fontFamily = ZoomNumFamily,
                        fontSize = ZoomTheme.dimens.lg,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp,
                        color = c.text2,
                    ),
                ) { append(" km") }
            },
            style = ZoomType.hero.copy(color = c.text),
        )
        Spacer(Modifier.height(if (v.hasFuel) 4.dp else 10.dp))
        if (v.hasFuel) {
            val evStyle = ZoomType.footnote.num().copy(
                color = if (v.charging) c.positive else c.text,
                fontWeight = FontWeight.SemiBold,
            )
            val fuelStyle = ZoomType.footnote.num().copy(
                color = c.text2,
                fontWeight = FontWeight.Medium,
            )
            val dotStyle = ZoomType.footnote.copy(color = c.text3)
            Row(verticalAlignment = Alignment.CenterVertically) {
                BatteryGlyph(v.socDsp / 100f, c)
                Spacer(Modifier.width(6.dp))
                BasicText(
                    "${v.socDsp}%",
                    Modifier.width(40.dp),
                    maxLines = 1,
                    softWrap = false,
                    style = evStyle,
                )
                BasicText("·", style = dotStyle)
                Spacer(Modifier.width(6.dp))
                BasicText("${v.remainedPowerMile}km", maxLines = 1, softWrap = false, style = evStyle)
            }
            Spacer(Modifier.height(4.dp))
            val fuelPct = v.fuelPercent
            Row(verticalAlignment = Alignment.CenterVertically) {
                FuelGlyph((fuelPct ?: 100) / 100f, c)
                Spacer(Modifier.width(6.dp))
                BasicText(
                    fuelPct?.let { "$it%" } ?: "—",
                    Modifier.width(40.dp),
                    maxLines = 1,
                    softWrap = false,
                    style = fuelStyle,
                )
                BasicText("·", style = dotStyle)
                Spacer(Modifier.width(6.dp))
                BasicText("${v.remainedOilMile}km", maxLines = 1, softWrap = false, style = fuelStyle)
            }
        } else {
            // 纯电车型用细长电量条 + 柔和百分比，呼应上方细体续航数字，避免生硬突兀。
            Row(verticalAlignment = Alignment.CenterVertically) {
                val level = (v.socDsp / 100f).coerceIn(0f, 1f)
                val fill = if (v.charging) c.positive else c.tint
                Canvas(Modifier.size(64.dp, 4.dp)) {
                    val r = size.height / 2f
                    drawRoundRect(
                        color = c.line,
                        size = size,
                        cornerRadius = CornerRadius(r, r),
                    )
                    val w = (size.width * level).coerceAtLeast(if (level > 0f) size.height else 0f)
                    if (w > 0f) {
                        drawRoundRect(
                            color = fill,
                            size = Size(w, size.height),
                            cornerRadius = CornerRadius(r, r),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "${v.socDsp}%",
                    style = ZoomType.footnote.num().copy(
                        color = if (v.charging) c.positive else c.text2,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

/** 车况 `totalOdometer` 是带一位小数的公里数（如 16157.6），首页只给整公里、千分位。没同步到就不显示。 */
internal fun odometerKm(raw: String): String? {
    val km = raw.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return null
    if (km <= 0.0) return null
    return "%,d".format(Locale.ROOT, km.toLong())
}

private fun channelLabel(ble: BleLinkState): String = when (ble) {
    BleLinkState.Connected -> "近车蓝牙"
    BleLinkState.Nearby -> "已靠近"
    else -> "云端控车"
}

@Composable
private fun BatteryGlyph(level: Float, c: ZoomColors) {
    Canvas(Modifier.size(25.dp, 11.dp)) {
        val bw = 22.dp.toPx()
        val sw = 1.4.dp.toPx()
        drawRoundRect(
            c.text2,
            topLeft = Offset(sw / 2, sw / 2),
            size = Size(bw - sw, size.height - sw),
            cornerRadius = CornerRadius(3.5.dp.toPx()),
            style = Stroke(sw),
        )
        val inset = sw + 1.2.dp.toPx()
        drawRoundRect(
            c.text,
            topLeft = Offset(inset, inset),
            size = Size((bw - inset * 2) * level.coerceIn(0f, 1f), size.height - inset * 2),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
        )
        drawRoundRect(
            c.text2,
            topLeft = Offset(bw + 0.6.dp.toPx(), 3.dp.toPx()),
            size = Size(1.6.dp.toPx(), size.height - 6.dp.toPx()),
            cornerRadius = CornerRadius(1.dp.toPx()),
        )
    }
}

@Composable
private fun FuelGlyph(level: Float, c: ZoomColors) {
    Canvas(Modifier.size(25.dp, 15.dp)) {
        val sw = 1.4.dp.toPx()
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bodyLeft = 5.dp.toPx()
        val bodyTop = 1.5.dp.toPx()
        val bodyW = 9.5.dp.toPx()
        val bodyH = 12.dp.toPx()

        // 加油机机身
        drawRoundRect(
            color = c.text2,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = stroke,
        )
        // 底座横线
        drawLine(
            color = c.text2,
            start = Offset(3.5.dp.toPx(), bodyTop + bodyH),
            end = Offset(bodyLeft + bodyW + 1.5.dp.toPx(), bodyTop + bodyH),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
        // 顶部油表窗
        drawRoundRect(
            color = c.text2,
            topLeft = Offset(bodyLeft + 2.dp.toPx(), bodyTop + 2.2.dp.toPx()),
            size = Size(bodyW - 4.dp.toPx(), 3.dp.toPx()),
            cornerRadius = CornerRadius(0.8.dp.toPx()),
        )
        // 机身下方按油量比例填充的油量条
        val barMaxW = bodyW - 4.dp.toPx()
        val barW = (barMaxW * level.coerceIn(0f, 1f)).coerceAtLeast(1.2.dp.toPx())
        drawRoundRect(
            color = c.ink,
            topLeft = Offset(bodyLeft + 2.dp.toPx(), bodyTop + 7.4.dp.toPx()),
            size = Size(barW, 2.2.dp.toPx()),
            cornerRadius = CornerRadius(0.8.dp.toPx()),
        )
        // 右侧油管与油枪
        val hose = Path().apply {
            val rightX = bodyLeft + bodyW
            moveTo(rightX, bodyTop + 4.4.dp.toPx())
            lineTo(rightX + 2.1.dp.toPx(), bodyTop + 4.4.dp.toPx())
            lineTo(rightX + 2.1.dp.toPx(), bodyTop + 9.4.dp.toPx())
            lineTo(rightX + 5.0.dp.toPx(), bodyTop + 9.4.dp.toPx())
            lineTo(rightX + 5.0.dp.toPx(), bodyTop + 3.0.dp.toPx())
            lineTo(rightX + 3.4.dp.toPx(), bodyTop + 1.1.dp.toPx())
        }
        drawPath(hose, color = c.text2, style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun chargeNote(v: VehicleSnapshot): String = when {
    v.charging -> formatPower(v.chargePower)?.let { "充电中 · $it" } ?: "充电中"
    v.gunConnected -> "已插枪 · 未开始充电"
    !v.chargeTasksSynced -> "预约未同步"
    v.chargeReserveOn -> "预约 ${v.chargeWindowText}"
    v.chargeWindowText.isNotBlank() -> "未启用 · ${v.chargeWindowText}"
    else -> "未预约充电"
}

/**
 * 五个圆钮，状态原地变化，界面高度不随状态跳。
 *
 * 锁是单钮切换：按当前显示态发反操作。显示态可能落后（刚回前台时尤其），
 * 反方向（显示已锁、其实没锁）会把「想锁车」变成解锁，所以显示态不可信时
 * AppViewModel.toggleLock 会先现读一次再决定发不发。
 */
@Composable
private fun QuickRow(
    v: VehicleSnapshot,
    busy: Quick?,
    popKey: Quick?,
    popToken: Int,
    onTap: (Quick, ControlCmd) -> Unit,
    onFind: () -> Unit,
) {
    val locked = v.doorsLocked
    val winOpen = !v.windowsClosed
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        QuickButton(
            icon = ZoomIcons.LockFill,
            altIcon = ZoomIcons.Unlock,
            label = if (locked) "已锁" else "已解锁",
            alt = !locked,
            warn = !locked,
            busy = busy == Quick.Lock,
            pop = if (popKey == Quick.Lock) popToken else 0,
            onClick = { onTap(Quick.Lock, if (locked) ControlCmd.UnLockDoor else ControlCmd.LockDoor) },
        )
        QuickButton(
            icon = ZoomIcons.Ac,
            altIcon = ZoomIcons.AcFill,
            spinAlt = true,
            label = if (v.airOn) "${v.airTempText.ifBlank { "—" }}°" else "空调",
            alt = v.airOn,
            on = v.airOn,
            busy = busy == Quick.Ac,
            pop = if (popKey == Quick.Ac) popToken else 0,
            onClick = { onTap(Quick.Ac, if (v.airOn) ControlCmd.CloseAir else ControlCmd.OpenAir) },
        )
        QuickButton(
            icon = ZoomIcons.Win,
            altIcon = ZoomIcons.WinFill,
            label = if (winOpen) "已打开" else "车窗",
            alt = winOpen,
            on = winOpen,
            busy = busy == Quick.Window,
            pop = if (popKey == Quick.Window) popToken else 0,
            onClick = { onTap(Quick.Window, if (winOpen) ControlCmd.CloseWindow else ControlCmd.OpenWindow) },
        )
        QuickButton(
            icon = ZoomIcons.Trunk,
            label = if (v.trunkOpen) "已打开" else "尾门",
            alt = v.trunkOpen,
            on = v.trunkOpen,
            busy = busy == Quick.Trunk,
            pop = if (popKey == Quick.Trunk) popToken else 0,
            onClick = { onTap(Quick.Trunk, if (v.trunkOpen) ControlCmd.CloseTrunk else ControlCmd.OpenTrunk) },
        )
        QuickButton(
            icon = ZoomIcons.Find,
            label = "寻车",
            busy = busy == Quick.Find,
            pop = if (popKey == Quick.Find) popToken else 0,
            onClick = onFind,
        )
    }
}

@Composable
private fun QuickButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    altIcon: ImageVector = icon,
    spinAlt: Boolean = false,
    alt: Boolean = false,
    on: Boolean = false,
    warn: Boolean = false,
    busy: Boolean = false,
    pop: Int = 0,
) {
    val c = ZoomTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed) 0.88f else 1f,
        if (pressed) tween(120, easing = ZoomEase) else spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
        label = "qpress",
    )
    val popScale = remember { Animatable(1f) }
    LaunchedEffect(pop) {
        if (pop == 0) return@LaunchedEffect
        popScale.animateTo(1f, keyframes { durationMillis = 550; 1f at 0; 1.1f at 190; 1f at 550 })
    }
    val swap by animateFloatAsState(
        if (alt) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow),
        label = "qswap",
    )
    val tone = when {
        on -> c.live
        warn -> c.attn
        else -> Color.Transparent
    }
    val fill by androidx.compose.animation.animateColorAsState(
        when {
            on -> c.live
            warn -> c.attn.copy(alpha = 0.16f)
            else -> Color.Transparent
        },
        tween(350, easing = ZoomEase),
        label = "qfill",
    )
    val fg by androidx.compose.animation.animateColorAsState(
        when {
            on -> c.onLive
            warn -> c.attn
            else -> c.text
        },
        tween(350, easing = ZoomEase),
        label = "qfg",
    )
    val loop = rememberInfiniteTransition(label = "q")
    val ring by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "ring")
    val fan by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "fan")
    val ringAlpha by animateFloatAsState(if (busy) 1f else 0f, tween(300, easing = ZoomEase), label = "ringA")
    val ringColor = when {
        on -> c.text
        warn -> c.attn
        else -> c.live
    }

    Column(
        Modifier.clickable(interactionSource = source, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 光晕和转圈外圈都比按钮大 6dp，直接画出边界，不占布局，五个钮才排得下。
        Box(
            Modifier
                .size(60.dp)
                .graphicsLayer {
                    val s = press * popScale.value
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    if (on) drawCircle(tone.copy(alpha = 0.13f), radius = 36.dp.toPx())
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(60.dp)
                    .then(
                        if (on || warn) {
                            Modifier
                                .clip(CircleShape)
                                .background(fill)
                                .then(if (warn) Modifier.border(1.dp, c.attn.copy(alpha = 0.42f), CircleShape) else Modifier)
                        } else {
                            Modifier.zoomSurface(c, 30.dp)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ZoomIcon(
                    icon,
                    Modifier
                        .size(25.dp)
                        .graphicsLayer {
                            alpha = 1f - swap.coerceIn(0f, 1f)
                            val s = 1f - 0.5f * swap
                            scaleX = s
                            scaleY = s
                            rotationZ = 35f * swap
                        },
                    fg,
                )
                if (altIcon !== icon || alt) {
                    ZoomIcon(
                        altIcon,
                        Modifier
                            .size(25.dp)
                            .graphicsLayer {
                                alpha = swap.coerceIn(0f, 1f)
                                val s = 0.5f + 0.5f * swap
                                scaleX = s
                                scaleY = s
                                rotationZ = -35f * (1f - swap) + if (spinAlt && alt) fan else 0f
                            },
                        fg,
                    )
                }
            }
            if (ringAlpha > 0f) {
                Canvas(Modifier.size(60.dp)) {
                    val w = 2.5.dp.toPx()
                    val r = size.minDimension / 2f + 6.dp.toPx() - w / 2f
                    rotate(ring) {
                        drawArc(
                            Brush.sweepGradient(
                                0f to Color.Transparent,
                                0.55f to Color.Transparent,
                                0.78f to ringColor.copy(alpha = 0.35f * ringAlpha),
                                0.99f to ringColor.copy(alpha = ringAlpha),
                                1f to Color.Transparent,
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(center.x - r, center.y - r),
                            size = Size(r * 2, r * 2),
                            style = Stroke(w),
                        )
                    }
                }
            }
        }
        AnimatedText(
            label,
            ZoomType.footnote.copy(
                color = when {
                    on -> c.ink
                    warn -> c.attn
                    else -> c.text2
                },
            ),
            Modifier
                .padding(top = 9.dp)
                .height(16.dp),
        )
    }
}

@Composable
private fun AnimatedText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(320, easing = ZoomEase)) + slideInVertically(tween(320, easing = ZoomEase)) { it / 3 }) togetherWith
                fadeOut(tween(120))
        },
        label = "atext",
        modifier = modifier,
    ) { t ->
        BasicText(t, maxLines = 1, style = style)
    }
}

@Composable
private fun StatusList(
    v: VehicleSnapshot,
    sentryBusy: Boolean,
    onAll: () -> Unit,
    onClimate: () -> Unit,
    onEnergy: () -> Unit,
    onGuard: () -> Unit,
    onSentry: (Boolean) -> Unit,
    onNav: () -> Unit,
    onHealth: () -> Unit,
) {
    val c = ZoomTheme.colors
    val cabin = parseC(v.vehicleTemperature)?.toInt()?.toString() ?: "—"
    Column(Modifier.padding(top = 22.dp)) {
        HomeRow(ZoomIcons.Grid, "控制", "车窗 · 遮阳帘 · 寻车 · 全部车控", onAll)
        HomeRow(
            ZoomIcons.Ac,
            "空调",
            if (v.airOn) "运行中 · 设定 ${v.airTempText.ifBlank { "—" }}°" else "车内 $cabin° · 已关闭",
            onClimate,
        )
        HomeRow(ZoomIcons.Energy, "充电", "${v.socDsp}% · ${chargeNote(v)}", onEnergy)
        val sentryOn = v.sentry == 1
        HomeRow(
            ZoomIcons.Shield,
            "哨兵",
            if (sentryOn) "守护中 · 灵敏度${listOf("低", "中", "高")[v.sentryLv.coerceIn(0, 2)]}" else "已关闭",
            onGuard,
            trailing = {
                Box(Modifier.graphicsLayer { alpha = if (sentryBusy) 0.6f else 1f }) {
                    ZoomSwitch(sentryOn) { onSentry(!sentryOn) }
                }
            },
        )
        HomeRow(
            ZoomIcons.Pin,
            "位置",
            when {
                v.address.isBlank() -> "暂无定位"
                v.validGps == 1 -> v.address
                else -> "${v.address} · 定位可能陈旧"
            },
            onNav,
            trailing = { ZoomIcon(ZoomIcons.Nav, Modifier.size(18.dp), c.text3) },
        )
        val tyres = v.health.tyres
        val meanKpa = tyres.map { it.kpa }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
        HomeRow(
            ZoomIcons.Heart,
            "车况",
            when {
                !v.health.synced -> "下拉同步车况后显示"
                !v.health.allClear -> v.health.summary
                meanKpa != null -> "胎压 $meanKpa kPa · 无报警"
                else -> "报警位 ${v.health.alarms.size} 项全部正常"
            },
            onHealth,
            alert = v.health.synced && !v.health.allClear,
        )
    }
}

@Composable
private fun HomeRow(
    icon: ImageVector,
    title: String,
    sub: String,
    onClick: () -> Unit,
    alert: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val bg by androidx.compose.animation.animateColorAsState(
        if (pressed) c.well else c.well.copy(alpha = 0f),
        tween(200),
        label = "rowbg",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .layout { m, cons ->
                // 按下的底色比文字宽出 6dp，文字仍与页面对齐。
                val ext = 6.dp.roundToPx()
                val p = m.measure(cons.copy(minWidth = cons.maxWidth + ext * 2, maxWidth = cons.maxWidth + ext * 2))
                layout(cons.maxWidth, p.height) { p.place(-ext, 0) }
            }
            .clip(RoundedCornerShape(ZoomTheme.dimens.rCtl))
            .background(bg)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZoomIcon(icon, Modifier.size(24.dp), if (alert) c.alert else c.text2)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = ZoomType.body.copy(color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp))
            AnimatedText(
                sub,
                ZoomType.subhead.copy(color = if (alert) c.alert else c.text2),
            )
        }
        Spacer(Modifier.width(10.dp))
        if (trailing != null) trailing() else ZoomIcon(ZoomIcons.Chev, Modifier.size(18.dp), c.text3)
    }
}

@Composable
private fun ConfirmSheet(title: String, sub: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = ZoomTheme.colors
    ZoomBottomSheet(onDismiss = onDismiss) {
        BasicText(title, style = ZoomType.title2.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(sub, style = ZoomType.subhead.copy(color = c.text2))
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZoomButton("取消", onDismiss, Modifier.weight(1f), ZoomButtonStyle.Secondary)
            ZoomButton(ok, onOk, Modifier.weight(1f))
        }
    }
}

private fun parseC(raw: String): Float? {
    val t = raw.trim().trimEnd('°').trim()
    if (t.isBlank()) return null
    if (t.equals("LO", true)) return 18f
    if (t.equals("HI", true)) return 32f
    return t.filter { it.isDigit() || it == '.' }.toFloatOrNull()
}

private fun formatPower(raw: String): String? {
    val t = raw.trim()
    if (t.isBlank() || t == "0" || t == "0.0") return null
    return if (t.contains("kW", ignoreCase = true)) t else "$t kW"
}
