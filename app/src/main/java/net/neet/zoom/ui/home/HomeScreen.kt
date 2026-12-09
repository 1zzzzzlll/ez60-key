package net.neet.zoom.ui.home

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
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
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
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
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.designsystem.component.ZoomIcon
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
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HomeModule
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.QuickButtons
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.supportedOn
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.core.model.applyControl
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.ui.paint.PaintSwatch
import net.neet.zoom.ui.res.carDrawable
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private enum class QuickKey {
    Lock, Ac, Window, Slit, Trunk, Sunroof, Sentry, Find, Flash, Whistle, FrontDefrost, RearDefrost, ChargeGun
}

private fun WidgetButton.toQuickKey(): QuickKey = when (this) {
    WidgetButton.LockToggle -> QuickKey.Lock
    WidgetButton.AirToggle -> QuickKey.Ac
    WidgetButton.FindCar -> QuickKey.Find
    WidgetButton.FlashLight -> QuickKey.Flash
    WidgetButton.Whistle -> QuickKey.Whistle
    WidgetButton.WindowToggle -> QuickKey.Window
    WidgetButton.WindowSlit -> QuickKey.Slit
    WidgetButton.TrunkToggle -> QuickKey.Trunk
    WidgetButton.SunroofToggle -> QuickKey.Sunroof
    WidgetButton.SentryToggle -> QuickKey.Sentry
    WidgetButton.FrontDefrost -> QuickKey.FrontDefrost
    WidgetButton.RearDefrost -> QuickKey.RearDefrost
    WidgetButton.UnlockChargeGun -> QuickKey.ChargeGun
}

private sealed interface BentoRowSpec {
    data object FullQuick : BentoRowSpec
    data class PairRow(val items: List<HomeModule>) : BentoRowSpec
}

private fun buildBentoRows(modules: List<HomeModule>): List<BentoRowSpec> {
    val rows = mutableListOf<BentoRowSpec>()
    val pending = mutableListOf<HomeModule>()
    for (mod in modules) {
        if (mod == HomeModule.Quick) {
            if (pending.isNotEmpty()) {
                rows.add(BentoRowSpec.PairRow(pending.toList()))
                pending.clear()
            }
            rows.add(BentoRowSpec.FullQuick)
        } else {
            pending.add(mod)
            if (pending.size == 2) {
                rows.add(BentoRowSpec.PairRow(pending.toList()))
                pending.clear()
            }
        }
    }
    if (pending.isNotEmpty()) {
        rows.add(BentoRowSpec.PairRow(pending.toList()))
    }
    return rows
}

private fun currentQuickRowSlot(modules: List<HomeModule>): Int {
    val idx = modules.indexOf(HomeModule.Quick).coerceAtLeast(0)
    return ((idx + 1) / 2).coerceIn(0, (modules.size - 1) / 2)
}

private fun assembleBentoOrder(nonQuick: List<HomeModule>, quickRowSlot: Int): List<HomeModule> {
    val maxSlot = (nonQuick.size + 1) / 2
    val insertAt = (quickRowSlot.coerceIn(0, maxSlot) * 2).coerceAtMost(nonQuick.size)
    return buildList(nonQuick.size + 1) {
        addAll(nonQuick.subList(0, insertAt))
        add(HomeModule.Quick)
        addAll(nonQuick.subList(insertAt, nonQuick.size))
    }
}

@Composable
fun HomeScreen(
    session: Session?,
    carNickname: String = "",
    vehicle: VehicleSnapshot,
    paint: PaintId,
    ble: BleLinkState,
    bleKeyReady: Boolean = false,
    bleRke: Boolean = false,
    hud: HudState = HudState(),
    pinOpen: Boolean = false,
    appearance: Appearance = Appearance(),
    features: CarFeatures = CarFeatures.Empty,
    hasAlerts: Boolean = false,
    onBell: () -> Unit,
    onAll: () -> Unit,
    onClimate: () -> Unit,
    onEnergy: () -> Unit,
    onGuard: () -> Unit,
    onHealth: () -> Unit,
    onCmd: (ControlCmd) -> Unit,
    onCmdArgs: (ControlCmd, Map<String, String>) -> Unit = { cmd, _ -> onCmd(cmd) },
    onLockToggle: (ControlCmd) -> Unit = onCmd,
    onSentry: (Boolean) -> Unit = {},
    onNav: () -> Unit,
    onPaint: () -> Unit,
    onReorderModules: (List<HomeModule>) -> Unit = {},
    onReorderQuick: (List<WidgetButton>) -> Unit = {},
    onEditQuick: () -> Unit = {},
    acTemp: Int = vehicle.resolvedAirTemp(),
    onAcTempChange: (Int) -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    val haptic = LocalHapticFeedback.current

    var pending by remember { mutableStateOf<Pair<QuickKey, ControlRequest>?>(null) }
    var sawRun by remember { mutableStateOf(false) }
    var popKey by remember { mutableStateOf<QuickKey?>(null) }
    var popToken by remember { mutableIntStateOf(0) }
    var sweepToken by remember { mutableIntStateOf(0) }
    var flashToken by remember { mutableIntStateOf(0) }
    val hudNow by rememberUpdatedState(hud)

    LaunchedEffect(pending, hud.running, hud.queued, pinOpen) {
        val p = pending ?: return@LaunchedEffect
        when {
            // 排在别的指令后面也算没跑完：乐观预览要留到它真正执行完
            hud.running || hud.queued.any { it.cmd == p.second.cmd } -> sawRun = true
            sawRun -> {
                sawRun = false
                if (hudNow.done && !hudNow.failed) {
                    popKey = p.first
                    popToken++
                    sweepToken++
                    if (p.first == QuickKey.Find || p.first == QuickKey.Flash) flashToken++
                    delay(1200)
                }
                pending = null
            }
            pinOpen -> Unit
            else -> {
                delay(if (p.first == QuickKey.Lock) 3_000 else 1_500)
                pending = null
            }
        }
    }

    val shown = pending?.second?.let { vehicle.applyControl(it) } ?: vehicle

    fun fire(key: QuickKey, request: ControlRequest, send: () -> Unit) {
        if (pending != null) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        pending = key to request
        sawRun = false
        send()
    }

    // 首页空调调温防抖下发：与空调二级页双向同步显示温度，停顿 700ms 后统一下发 OpenAir。
    var homeTemp by remember(acTemp) { mutableIntStateOf(acTemp) }
    var tempStepSeq by remember { mutableIntStateOf(0) }
    val latestHomeTemp by rememberUpdatedState(homeTemp)
    LaunchedEffect(tempStepSeq) {
        if (tempStepSeq == 0) return@LaunchedEffect
        delay(700)
        onCmdArgs(ControlCmd.OpenAir, mapOf("temperature" to latestHomeTemp.toString()))
    }

    // 快捷控车按钮点击后直接下发执行，不弹二次确认框。
    fun tapQuick(btn: WidgetButton) {
        when (btn) {
            WidgetButton.LockToggle -> {
                val cmd = if (shown.doorsLocked) ControlCmd.UnLockDoor else ControlCmd.LockDoor
                fire(QuickKey.Lock, ControlRequest(cmd)) { onLockToggle(cmd) }
            }
            WidgetButton.AirToggle -> {
                tempStepSeq = 0
                val cmd = if (shown.airOn) ControlCmd.CloseAir else ControlCmd.OpenAir
                val args = if (cmd == ControlCmd.OpenAir) {
                    mapOf("temperature" to latestHomeTemp.toString())
                } else {
                    emptyMap()
                }
                fire(QuickKey.Ac, ControlRequest(cmd, args)) { onCmdArgs(cmd, args) }
            }
            WidgetButton.FindCar -> {
                fire(QuickKey.Find, ControlRequest(ControlCmd.RemoteSearchCar)) { onCmd(ControlCmd.RemoteSearchCar) }
            }
            WidgetButton.FlashLight -> {
                fire(QuickKey.Flash, ControlRequest(ControlCmd.FlashLight)) { onCmd(ControlCmd.FlashLight) }
            }
            WidgetButton.Whistle -> {
                fire(QuickKey.Whistle, ControlRequest(ControlCmd.Whistle)) { onCmd(ControlCmd.Whistle) }
            }
            WidgetButton.WindowToggle -> {
                val cmd = if (shown.windowsOpen) ControlCmd.CloseWindow else ControlCmd.OpenWindow
                fire(QuickKey.Window, ControlRequest(cmd)) { onCmd(cmd) }
            }
            WidgetButton.WindowSlit -> {
                val cmd = if (shown.windowsOpen) ControlCmd.CloseWindow else ControlCmd.WindowSlit
                fire(QuickKey.Slit, ControlRequest(cmd)) { onCmd(cmd) }
            }
            WidgetButton.TrunkToggle -> {
                val cmd = if (shown.trunkOpen) ControlCmd.CloseTrunk else ControlCmd.OpenTrunk
                fire(QuickKey.Trunk, ControlRequest(cmd)) { onCmd(cmd) }
            }
            WidgetButton.SunroofToggle -> {
                val cmd = if (shown.sunroofOpen) ControlCmd.CloseDormer else ControlCmd.OpenDormer
                fire(QuickKey.Sunroof, ControlRequest(cmd)) { onCmd(cmd) }
            }
            WidgetButton.SentryToggle -> {
                val target = shown.sentry != 1
                val args = mapOf("sts" to if (target) "1" else "0", "lv" to shown.sentryLv.toString())
                fire(QuickKey.Sentry, ControlRequest(ControlCmd.SetSentryMode, args)) { onSentry(target) }
            }
            WidgetButton.FrontDefrost -> {
                val args = mapOf("frontDefrostStatus" to if (shown.frontDefrostOn) "1" else "2")
                fire(QuickKey.FrontDefrost, ControlRequest(ControlCmd.OpenAir, args)) {
                    onCmdArgs(ControlCmd.OpenAir, args)
                }
            }
            WidgetButton.RearDefrost -> {
                val args = mapOf("openOrClose" to if (shown.rearDefrostOn) "0" else "1")
                fire(QuickKey.RearDefrost, ControlRequest(ControlCmd.RearDefrostCtl, args)) {
                    onCmdArgs(ControlCmd.RearDefrostCtl, args)
                }
            }
            WidgetButton.UnlockChargeGun -> {
                fire(QuickKey.ChargeGun, ControlRequest(ControlCmd.UnlockChargingGun)) {
                    onCmd(ControlCmd.UnlockChargingGun)
                }
            }
        }
    }

    var reorderMode by remember { mutableStateOf(false) }
    val currentModules by rememberUpdatedState(appearance.homeModules)

    fun moveModule(mod: HomeModule, dir: Int) {
        val list = currentModules
        val nonQuick = list.filter { it != HomeModule.Quick }.toMutableList()
        val quickSlot = currentQuickRowSlot(list)
        val maxSlot = (nonQuick.size + 1) / 2
        val updated = if (mod == HomeModule.Quick) {
            val nextSlot = (quickSlot + dir).coerceIn(0, maxSlot)
            if (nextSlot == quickSlot) return
            assembleBentoOrder(nonQuick, nextSlot)
        } else {
            val nIdx = nonQuick.indexOf(mod)
            if (nIdx !in nonQuick.indices) return
            val nNext = nIdx + dir
            when {
                nNext in nonQuick.indices -> {
                    val tmp = nonQuick[nIdx]
                    nonQuick[nIdx] = nonQuick[nNext]
                    nonQuick[nNext] = tmp
                    assembleBentoOrder(nonQuick, quickSlot)
                }
                nIdx == 0 && dir < 0 && quickSlot == 0 -> assembleBentoOrder(nonQuick, 1)
                nIdx == nonQuick.lastIndex && dir > 0 && quickSlot == maxSlot -> {
                    assembleBentoOrder(nonQuick, (maxSlot - 1).coerceAtLeast(0))
                }
                else -> return
            }
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onReorderModules(updated)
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
                verticalArrangement = Arrangement.spacedBy(d.cardGap),
            ) {
                item(key = "topbar") {
                    TopBar(
                        session = session,
                        carNickname = carNickname,
                        v = shown,
                        paint = paint,
                        hasAlerts = hasAlerts,
                        onOpenAppearance = onPaint,
                        onBell = onBell,
                    )
                }
                item(key = "hero") {
                    Column {
                        Hero(
                            vehicle = shown,
                            paint = paint,
                            sweepToken = sweepToken,
                            flashToken = flashToken,
                            onPaint = onPaint,
                        )
                        HeroMeta(shown, ble, bleRke)
                    }
                }
                item(key = "bento-grid") {
                    BentoModulesGrid(
                        modules = appearance.homeModules,
                        gap = d.cardGap,
                        reorderMode = reorderMode,
                        onEnterReorderMode = { reorderMode = true },
                        onReorderModules = onReorderModules,
                    ) { mod, isDragging, idx ->
                        if (mod == HomeModule.Quick) {
                            QuickModuleCard(
                                v = shown,
                                slots = appearance.quickButtons.supportedOn(features),
                                busy = pending?.first,
                                popKey = popKey,
                                popToken = popToken,
                                reorderMode = reorderMode,
                                canMovePrev = idx > 0,
                                canMoveNext = idx in 0 until appearance.homeModules.lastIndex,
                                onMovePrev = { moveModule(HomeModule.Quick, -1) },
                                onMoveNext = { moveModule(HomeModule.Quick, 1) },
                                onTapQuick = ::tapQuick,
                                onReorderQuick = onReorderQuick,
                                onEditQuick = onEditQuick,
                                isModuleDragging = isDragging,
                            )
                        } else {
                            BentoModuleCard(
                                mod = mod,
                                v = shown,
                                bleRke = bleRke,
                                homeTemp = homeTemp,
                                sentryBusy = pending?.first == QuickKey.Sentry,
                                reorderMode = reorderMode,
                                canMovePrev = idx > 0,
                                canMoveNext = idx in 0 until appearance.homeModules.lastIndex,
                                onMovePrev = { moveModule(mod, -1) },
                                onMoveNext = { moveModule(mod, 1) },
                                onStepTemp = { delta ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val next = (homeTemp + delta).coerceIn(18, 32)
                                    homeTemp = next
                                    onAcTempChange(next)
                                    tempStepSeq++
                                },
                                onToggleAc = { tapQuick(WidgetButton.AirToggle) },
                                onToggleSentry = { target ->
                                    val args = mapOf(
                                        "sts" to if (target) "1" else "0",
                                        "lv" to shown.sentryLv.toString(),
                                    )
                                    fire(QuickKey.Sentry, ControlRequest(ControlCmd.SetSentryMode, args)) {
                                        onSentry(target)
                                    }
                                },
                                onClick = {
                                    if (!reorderMode) {
                                        when (mod) {
                                            HomeModule.Climate -> onClimate()
                                            HomeModule.Energy -> onEnergy()
                                            HomeModule.Guard -> onGuard()
                                            HomeModule.Control -> onAll()
                                            HomeModule.Location -> onNav()
                                            HomeModule.Health -> onHealth()
                                            HomeModule.Quick -> Unit
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                item(key = "reorder-bar") {
                    ModuleReorderFooter(
                        reorderMode = reorderMode,
                        onToggleReorder = { reorderMode = !reorderMode },
                        onResetOrder = {
                            reorderMode = false
                            onReorderModules(HomeModule.Default)
                        },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = reorderMode,
            enter = fadeIn(tween(220, easing = ZoomEase)) + slideInVertically(tween(240, easing = ZoomEase)) { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = (64f * d.uiScale.coerceIn(0.92f, 1.16f)).dp + 22.dp,
                )
                .zIndex(30f),
        ) {
            FloatingReorderBar(
                onResetOrder = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    reorderMode = false
                    onReorderModules(HomeModule.Default)
                },
                onDone = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    reorderMode = false
                },
            )
        }
    }
}

/**
 * 支持平滑 2D 弹簧位移动画与落位预览槽的 Bento 模块网格：
 * 固定以 [HomeModule.entries] 顺序驻留组合树，调序时不重建节点、不打断拖拽手势。
 */
@Composable
private fun BentoModulesGrid(
    modules: List<HomeModule>,
    gap: Dp,
    reorderMode: Boolean,
    onEnterReorderMode: () -> Unit,
    onReorderModules: (List<HomeModule>) -> Unit,
    itemContent: @Composable (mod: HomeModule, isDragging: Boolean, idx: Int) -> Unit,
) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cardShape = RoundedCornerShape(d.rCard)

    val stableModules = remember { HomeModule.entries.toList() }
    val targetRects = remember { mutableStateMapOf<HomeModule, Rect>() }
    val posAnims = remember {
        HomeModule.entries.associateWith { Animatable(Offset.Zero, Offset.VectorConverter) }
    }
    val initialized = remember { mutableStateMapOf<HomeModule, Boolean>() }
    val ghostPos = remember { Animatable(Offset.Zero, Offset.VectorConverter) }

    var draggingMod by remember { mutableStateOf<HomeModule?>(null) }
    var dragVisualPos by remember { mutableStateOf(Offset.Zero) }
    var lastSwapMs by remember { mutableLongStateOf(0L) }

    val latestModules by rememberUpdatedState(modules)
    val latestReorderMode by rememberUpdatedState(reorderMode)
    val latestEnterReorder by rememberUpdatedState(onEnterReorderMode)
    val latestOnReorder by rememberUpdatedState(onReorderModules)

    // 目标矩形变更时，为所有非拖拽模块播放柔和的 2D 弹簧位移动画
    stableModules.forEach { mod ->
        val dest = targetRects[mod]?.topLeft
        LaunchedEffect(dest) {
            val target = dest ?: return@LaunchedEffect
            if (initialized[mod] != true) {
                posAnims.getValue(mod).snapTo(target)
                initialized[mod] = true
            } else if (draggingMod != mod) {
                posAnims.getValue(mod).animateTo(
                    target,
                    spring(dampingRatio = 0.76f, stiffness = 210f),
                )
            }
        }
    }

    // 落位虚影框随目标槽位平滑移动
    val activeDragMod = draggingMod
    val ghostDest = activeDragMod?.let { targetRects[it]?.topLeft }
    LaunchedEffect(activeDragMod, ghostDest) {
        val target = ghostDest ?: return@LaunchedEffect
        ghostPos.animateTo(
            target,
            spring(dampingRatio = 0.78f, stiffness = 240f),
        )
    }

    val scales = stableModules.associateWith { mod ->
        animateFloatAsState(
            targetValue = if (draggingMod == mod) 1.045f else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f),
            label = "modScale_${mod.key}",
        ).value
    }
    val elevationsDp = stableModules.associateWith { mod ->
        animateFloatAsState(
            targetValue = if (draggingMod == mod) 14f else 0f,
            animationSpec = tween(180),
            label = "modElev_${mod.key}",
        ).value
    }
    val alphas = stableModules.associateWith { mod ->
        animateFloatAsState(
            targetValue = if (draggingMod != null && draggingMod != mod) 0.86f else 1f,
            animationSpec = tween(180),
            label = "modAlpha_${mod.key}",
        ).value
    }

    val quickHeaderPx = with(density) { 54.dp.toPx() }
    val minPairPx = with(density) { 120.dp.toPx().toInt() }

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startOffset = down.position
                    val hit = targetRects.entries.firstOrNull { (_, r) -> r.contains(startOffset) }?.key
                        ?: return@awaitEachGesture
                    if (hit == HomeModule.Quick && !latestReorderMode) {
                        val quickRect = targetRects[HomeModule.Quick]
                        if (quickRect != null && startOffset.y - quickRect.top > quickHeaderPx) {
                            return@awaitEachGesture
                        }
                    }

                    val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    val startRect = targetRects[hit] ?: return@awaitEachGesture

                    draggingMod = hit
                    dragVisualPos = startRect.topLeft
                    val grabOffsetY = (startOffset.y - startRect.top).coerceIn(0f, startRect.height)
                    lastSwapMs = SystemClock.uptimeMillis()
                    scope.launch { ghostPos.snapTo(startRect.topLeft) }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    latestEnterReorder()

                    var activePointer = longPress.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == activePointer }
                            ?: event.changes.firstOrNull { it.pressed }
                            ?: break
                        activePointer = change.id
                        if (change.changedToUpIgnoreConsumed() || !change.pressed) break

                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            change.consume()
                            dragVisualPos += if (hit == HomeModule.Quick) {
                                Offset(delta.x * 0.15f, delta.y)
                            } else {
                                delta
                            }
                            val now = SystemClock.uptimeMillis()
                            val curRect = targetRects[hit]
                            if (now - lastSwapMs >= 240L && curRect != null) {
                                val rows = buildBentoRows(latestModules)
                                val nonQuick = latestModules.filter { it != HomeModule.Quick }
                                val updated = if (hit == HomeModule.Quick) {
                                    // 整行模块按手指当前 Y 落入哪一双列行带判定，不受两张半卡中间间隙及卡片高度差影响
                                    val dragPointerY = dragVisualPos.y + grabOffsetY
                                    val targetRowIdx = rows.indexOfFirst { row ->
                                        if (row !is BentoRowSpec.PairRow) return@indexOfFirst false
                                        val rowRects = row.items.mapNotNull { targetRects[it] }
                                        if (rowRects.isEmpty()) return@indexOfFirst false
                                        val top = rowRects.minOf { it.top }
                                        val bottom = rowRects.maxOf { it.bottom }
                                        val padY = (bottom - top) * 0.15f
                                        dragPointerY in (top + padY)..(bottom - padY)
                                    }
                                    if (targetRowIdx >= 0) {
                                        assembleBentoOrder(nonQuick, targetRowIdx)
                                    } else {
                                        null
                                    }
                                } else {
                                    val dragCenter = dragVisualPos + Offset(curRect.width / 2f, curRect.height / 2f)
                                    val target = targetRects.entries.firstOrNull { (k, rect) ->
                                        if (k == hit) return@firstOrNull false
                                        val padX = rect.width * 0.15f
                                        val padY = rect.height * 0.15f
                                        Rect(
                                            left = rect.left + padX,
                                            top = rect.top + padY,
                                            right = rect.right - padX,
                                            bottom = rect.bottom - padY,
                                        ).contains(dragCenter)
                                    }?.key
                                    when {
                                        target == HomeModule.Quick -> {
                                            val hitRowIdx = rows.indexOfFirst {
                                                it is BentoRowSpec.PairRow && hit in it.items
                                            }
                                            if (hitRowIdx >= 0) assembleBentoOrder(nonQuick, hitRowIdx) else null
                                        }
                                        target != null -> {
                                            val list = nonQuick.toMutableList()
                                            val fromIdx = list.indexOf(hit)
                                            val toIdx = list.indexOf(target)
                                            if (fromIdx in list.indices && toIdx in list.indices && fromIdx != toIdx) {
                                                val moved = list.removeAt(fromIdx)
                                                list.add(toIdx, moved)
                                                assembleBentoOrder(list, currentQuickRowSlot(latestModules))
                                            } else {
                                                null
                                            }
                                        }
                                        else -> null
                                    }
                                }
                                if (updated != null && updated != latestModules) {
                                    lastSwapMs = now
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnReorder(updated)
                                }
                            }
                        }
                    }

                    val releasePos = dragVisualPos
                    scope.launch {
                        posAnims[hit]?.snapTo(releasePos)
                        draggingMod = null
                        val dest = targetRects[hit]?.topLeft ?: releasePos
                        posAnims[hit]?.animateTo(
                            dest,
                            spring(dampingRatio = 0.78f, stiffness = 240f),
                        )
                    }
                }
            },
    ) {
        if (activeDragMod != null) {
            val ghostRect = targetRects[activeDragMod]
            if (ghostRect != null) {
                Box(
                    Modifier
                        .zIndex(1f)
                        .size(
                            with(density) { ghostRect.width.toDp() },
                            with(density) { ghostRect.height.toDp() },
                        )
                        .graphicsLayer {
                            translationX = ghostPos.value.x
                            translationY = ghostPos.value.y
                        }
                        .clip(cardShape)
                        .background(c.accentSoft.copy(alpha = 0.25f))
                        .border(1.5.dp, c.ink.copy(alpha = 0.45f), cardShape),
                )
            }
        }

        Layout(
            content = {
                stableModules.forEach { mod ->
                    key(mod) {
                        val isDrag = draggingMod == mod
                        val idx = modules.indexOf(mod)
                        Box(
                            Modifier.then(
                                if (isDrag) Modifier.border(1.5.dp, c.ink, cardShape) else Modifier,
                            ),
                        ) {
                            itemContent(mod, isDrag, idx)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().zIndex(2f),
        ) { measurables, constraints ->
            val totalW = constraints.maxWidth
            val gapPx = gap.roundToPx()
            val halfW = ((totalW - gapPx) / 2).coerceAtLeast(1)
            val measurableByMod = stableModules.zip(measurables).toMap()

            val rows = buildBentoRows(modules)
            val placeables = mutableMapOf<HomeModule, androidx.compose.ui.layout.Placeable>()
            val newRects = mutableMapOf<HomeModule, Rect>()

            var y = 0
            rows.forEachIndexed { rowIdx, row ->
                if (rowIdx > 0) y += gapPx
                when (row) {
                    BentoRowSpec.FullQuick -> {
                        val m = measurableByMod[HomeModule.Quick]
                        if (m != null) {
                            val p = m.measure(Constraints(minWidth = totalW, maxWidth = totalW, minHeight = 0, maxHeight = Constraints.Infinity))
                            placeables[HomeModule.Quick] = p
                            newRects[HomeModule.Quick] = Rect(0f, y.toFloat(), p.width.toFloat(), (y + p.height).toFloat())
                            y += p.height
                        }
                    }
                    is BentoRowSpec.PairRow -> {
                        val ms = row.items.mapNotNull { mod -> measurableByMod[mod]?.let { mod to it } }
                        if (ms.isNotEmpty()) {
                            val intrinsicH = ms.maxOf { (_, m) ->
                                runCatching { m.maxIntrinsicHeight(halfW) }.getOrDefault(0)
                            }
                            if (intrinsicH > 0) {
                                val rowH = intrinsicH.coerceAtLeast(minPairPx)
                                ms.forEachIndexed { colIdx, (mod, m) ->
                                    val x = colIdx * (halfW + gapPx)
                                    val p = m.measure(Constraints.fixed(halfW, rowH))
                                    placeables[mod] = p
                                    newRects[mod] = Rect(x.toFloat(), y.toFloat(), (x + halfW).toFloat(), (y + rowH).toFloat())
                                }
                                y += rowH
                            } else {
                                val raw = ms.map { (mod, m) ->
                                    mod to m.measure(Constraints(minWidth = halfW, maxWidth = halfW, minHeight = minPairPx, maxHeight = Constraints.Infinity))
                                }
                                val rowH = raw.maxOf { it.second.height }.coerceAtLeast(minPairPx)
                                raw.forEachIndexed { colIdx, (mod, p) ->
                                    val x = colIdx * (halfW + gapPx)
                                    placeables[mod] = p
                                    newRects[mod] = Rect(x.toFloat(), y.toFloat(), (x + halfW).toFloat(), (y + rowH).toFloat())
                                }
                                y += rowH
                            }
                        }
                    }
                }
            }

            // 仅在布局矩形实际变化时回写，避免重复触发重测
            newRects.forEach { (mod, rect) ->
                if (targetRects[mod] != rect) targetRects[mod] = rect
            }

            layout(totalW, y.coerceAtLeast(1)) {
                stableModules.forEach { mod ->
                    val p = placeables[mod] ?: return@forEach
                    val rect = newRects[mod] ?: return@forEach
                    val isDrag = draggingMod == mod
                    val visual = when {
                        isDrag -> dragVisualPos
                        initialized[mod] == true -> posAnims.getValue(mod).value
                        else -> rect.topLeft
                    }
                    val sc = scales[mod] ?: 1f
                    val el = (elevationsDp[mod] ?: 0f) * density.density
                    val al = alphas[mod] ?: 1f
                    p.placeWithLayer(0, 0, zIndex = if (isDrag) 20f else 2f) {
                        translationX = visual.x
                        translationY = visual.y
                        scaleX = sc
                        scaleY = sc
                        alpha = al
                        shadowElevation = el
                        shape = cardShape
                        clip = false
                    }
                }
            }
        }
    }
}

@Composable
private fun Ambient(listState: LazyListState) {
    val c = ZoomTheme.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val alpha = if (c.isDark) (0.20f + c.techGlowAlpha * 0.6f) else 0.28f
    val color = c.tint.copy(alpha = alpha.coerceIn(0.08f, 0.42f))
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(600.dp + top)
            .offset(y = -top)
            .graphicsLayer {
                translationY = if (listState.firstVisibleItemIndex == 0) {
                    -listState.firstVisibleItemScrollOffset.toFloat()
                } else {
                    -size.height
                }
            },
    ) {
        val rx = size.width * 1.3f
        val ry = size.height * 0.60f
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
private fun TopBar(
    session: Session?,
    carNickname: String,
    v: VehicleSnapshot,
    paint: PaintId,
    hasAlerts: Boolean,
    onOpenAppearance: () -> Unit,
    onBell: () -> Unit,
) {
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
            .padding(top = 10.dp, bottom = 2.dp),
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
                            if (!v.stale) drawCircle(dot.copy(alpha = 0.20f), radius = 6.dp.toPx())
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
        // 右上角直接触发「外观与尺寸控制台」的质感车漆圆点按钮
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(c.well)
                .border(1.dp, c.accentRim, CircleShape)
                .clickable(onClick = onOpenAppearance),
            contentAlignment = Alignment.Center,
        ) {
            PaintSwatch(paint, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(c.well)
                .border(1.dp, c.line, CircleShape)
                .clickable(onClick = onBell),
            contentAlignment = Alignment.Center,
        ) {
            ZoomIcon(ZoomIcons.Bell, Modifier.size(18.dp), c.text)
            if (hasAlerts) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.alert),
                )
            }
        }
    }
}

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
    val isCharging = vehicle.charging
    val plat = if (isCharging) c.positive.copy(alpha = if (c.isDark) 0.72f else 0.56f) else c.tint.copy(alpha = if (c.isDark) 0.62f else 0.48f)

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

    // 充电脉冲动画：仅在充电中激活，待机时零 GPU 开销。
    val pulseTrans = if (isCharging) rememberInfiniteTransition(label = "pulseGun") else null
    val boltPhase by (pulseTrans?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1160, easing = LinearEasing), RepeatMode.Restart),
        label = "bolts",
    ) ?: remember { mutableStateOf(0f) })
    val sparkPhase by (pulseTrans?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(840, easing = LinearEasing), RepeatMode.Restart),
        label = "sparks",
    ) ?: remember { mutableStateOf(0f) })
    val kickPhase by (pulseTrans?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(580, easing = LinearEasing), RepeatMode.Restart),
        label = "kick",
    ) ?: remember { mutableStateOf(0f) })
    val bloomPulse by (pulseTrans?.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1050, easing = ZoomEase), RepeatMode.Reverse),
        label = "bloom",
    ) ?: remember { mutableStateOf(0f) })

    Box(
        Modifier
            .fillMaxWidth()
            .bleed(ZoomTheme.dimens.pagePad)
            .height(if (vehicle.hasFuel) 368.dp else 320.dp)
            .clipToBounds(),
    ) {
        // 地平线 + 车底阴影 + 充电地面微光
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height - FLOOR_Y.toPx()
            val glowH = 52.dp.toPx()
            scale(1f, (glowH / 2f) / (size.width * 0.6f), pivot = Offset(size.width * 0.72f, y)) {
                drawCircle(
                    Brush.radialGradient(
                        0f to plat.copy(alpha = plat.alpha * (if (isCharging) 0.36f else 0.28f)),
                        0.72f to Color.Transparent,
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
            val shadow = if (isCharging) c.positive.copy(alpha = 0.52f) else c.carShadow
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

            // 控车指令触发地平线扫光
            val p = sweep.value
            if (p > 0f) {
                val sw = 140.dp.toPx()
                val x = -160.dp.toPx() + (size.width + 190.dp.toPx()) * p
                val a = when {
                    p < 0.15f -> p / 0.15f
                    p > 0.85f -> (1f - p) / 0.15f
                    else -> 1f
                }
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

        // 车辆本体放置（保持 HomeScreen.kt 原生比例）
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
                        p.place(
                            cons.maxWidth - w + CAR_OUT.roundToPx(),
                            cons.maxHeight - p.height - CAR_LIFT.roundToPx(),
                        )
                    }
                },
        ) { pid ->
            val f = flash.value
            Image(
                painter = painterResource(pid.carDrawable()),
                contentDescription = "EZ-60，点击或长按打开外观控制台",
                modifier = Modifier
                    .fillMaxWidth()
                    .zoomPress(holdMillis = 480, onTap = onPaint, onHold = onPaint),
                contentScale = ContentScale.FillWidth,
                colorFilter = if (f > 0f) {
                    val k = 1f + 0.4f * f
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(k, k, k, 1f) })
                } else {
                    null
                },
            )
        }

        // 科幻双轨脉冲电枪 + 分段高能光弹充能特效
        if (isCharging) {
            Canvas(Modifier.fillMaxSize()) {
                val mx = 84.dp.toPx()
                val my = size.height - 64.dp.toPx()
                val tx = size.width - CAR_W.toPx() + CAR_OUT.toPx() + 58.dp.toPx()
                val ty = size.height - 77.dp.toPx()
                val dx = tx - mx
                val dy = ty - my
                val angleDeg = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()

                // 微弱引导轨道
                drawLine(
                    color = Color(0xFF10B981).copy(alpha = 0.14f),
                    start = Offset(mx, my),
                    end = Offset(tx, ty),
                    strokeWidth = 6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFF6EE7B7).copy(alpha = 0.24f),
                    start = Offset(mx, my),
                    end = Offset(tx, ty),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 10f), -boltPhase * 32f),
                    cap = StrokeCap.Round,
                )

                // 4 段错峰发射的高速脉冲光弹
                listOf(0f, 0.25f, 0.50f, 0.75f).forEach { offset ->
                    val t = (boltPhase + offset) % 1f
                    val alpha = when {
                        t < 0.1f -> t / 0.1f
                        t > 0.88f -> (1f - t) / 0.12f
                        else -> 1f
                    }.coerceIn(0f, 1f)
                    val cx = mx + dx * t
                    val cy = my + dy * t
                    rotate(angleDeg, pivot = Offset(cx, cy)) {
                        val bw = 22.dp.toPx()
                        val bh = 2.6.dp.toPx()
                        drawRoundRect(
                            color = Color(0xFF10B981).copy(alpha = 0.42f * alpha),
                            topLeft = Offset(cx - bw * 0.55f, cy - 2.4.dp.toPx()),
                            size = Size(bw * 1.1f, 4.8.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx()),
                        )
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0xFF10B981).copy(alpha = alpha),
                                    Color(0xFFA7F3D0).copy(alpha = alpha),
                                    Color.White.copy(alpha = alpha),
                                ),
                                startX = cx - bw / 2f,
                                endX = cx + bw / 2f,
                            ),
                            topLeft = Offset(cx - bw / 2f, cy - bh / 2f),
                            size = Size(bw, bh),
                            cornerRadius = CornerRadius(bh / 2f),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = 1.6.dp.toPx(),
                            center = Offset(cx + bw * 0.42f, cy),
                        )
                    }
                }

                // 2 道飞掠弧线细碎火花
                listOf(-1f to 0f, 1f to 0.5f).forEach { (dir, phaseOff) ->
                    val st = (sparkPhase + phaseOff) % 1f
                    val sAlpha = (1f - kotlin.math.abs(st - 0.5f) * 2f).coerceIn(0f, 1f)
                    val sx = mx + dx * st
                    val arcLift = sin(st * PI).toFloat() * 7.dp.toPx() * dir
                    val sy = my + dy * st + arcLift
                    drawCircle(
                        color = Color(0xFFA7F3D0).copy(alpha = sAlpha * 0.9f),
                        radius = 1.4.dp.toPx(),
                        center = Offset(sx, sy),
                    )
                }

                // 枪口电弧脉冲闪烁
                val muzzleFlash = 0.45f + 0.55f * sin(kickPhase * 2 * PI).toFloat().coerceAtLeast(0f)
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = muzzleFlash),
                        0.45f to Color(0xFF6EE7B7).copy(alpha = 0.72f * muzzleFlash),
                        1f to Color.Transparent,
                        center = Offset(mx, my),
                        radius = 10.dp.toPx(),
                    ),
                    radius = 10.dp.toPx(),
                    center = Offset(mx, my),
                )

                // 车头受能光晕与冲击波纹
                drawCircle(
                    Brush.radialGradient(
                        0f to Color(0xFFA7F3D0).copy(alpha = 0.85f * bloomPulse),
                        0.48f to Color(0xFF10B981).copy(alpha = 0.30f * bloomPulse),
                        1f to Color.Transparent,
                        center = Offset(tx, ty),
                        radius = 16.dp.toPx(),
                    ),
                    radius = 16.dp.toPx(),
                    center = Offset(tx, ty),
                )
                listOf(0f, 0.5f).forEach { ringOff ->
                    val rt = (boltPhase + ringOff) % 1f
                    val rAlpha = (1f - rt).coerceIn(0f, 1f) * 0.65f
                    drawCircle(
                        color = Color(0xFF6EE7B7).copy(alpha = rAlpha),
                        radius = (4f + rt * 11f).dp.toPx(),
                        center = Offset(tx, ty),
                        style = Stroke(1.3.dp.toPx()),
                    )
                }
                drawCircle(Color.White, radius = 2.2.dp.toPx(), center = Offset(tx, ty))
            }

            // 左下角独立科幻双轨电枪主体 + 底部紧凑功率
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val kickImpulse = if (kickPhase < 0.25f) sin((kickPhase / 0.25f) * PI).toFloat() else 0f
                Canvas(
                    Modifier
                        .size(68.dp, 40.dp)
                        .graphicsLayer {
                            translationX = -kickImpulse * 1.6.dp.toPx()
                            rotationZ = -7.5f - kickImpulse * 0.7f
                        },
                ) {
                    val sx = size.width / 68f
                    val sy = size.height / 40f

                    // 斜握把
                    val grip = Path().apply {
                        moveTo(18f * sx, 22f * sy)
                        lineTo(11.5f * sx, 36.5f * sy)
                        lineTo(18.5f * sx, 37.8f * sy)
                        lineTo(25.5f * sx, 23f * sy)
                        close()
                    }
                    drawPath(grip, Color(0xFF1E293B))
                    drawPath(grip, Color(0xFF475569), style = Stroke(1.1f * sx, join = StrokeJoin.Round))
                    drawLine(
                        Color(0xFF34D399).copy(alpha = 0.55f),
                        Offset(15.2f * sx, 35f * sy),
                        Offset(19.6f * sx, 25.5f * sy),
                        strokeWidth = 1f * sx,
                        cap = StrokeCap.Round,
                    )

                    // 扳机护圈与扳机
                    val guard = Path().apply {
                        moveTo(24f * sx, 23f * sy)
                        lineTo(26f * sx, 28.5f * sy)
                        lineTo(31.5f * sx, 28.5f * sy)
                        lineTo(33f * sx, 23f * sy)
                    }
                    drawPath(guard, Color(0xFF64748B), style = Stroke(1.2f * sx, join = StrokeJoin.Round))
                    drawLine(
                        Color(0xFF34D399),
                        Offset(26.5f * sx, 23.2f * sy),
                        Offset(28.8f * sx, 27.2f * sy),
                        strokeWidth = 1.4f * sx,
                        cap = StrokeCap.Round,
                    )

                    // 机匣主体
                    val body = Path().apply {
                        moveTo(10f * sx, 13.5f * sy)
                        lineTo(15f * sx, 9.5f * sy)
                        lineTo(36f * sx, 9.5f * sy)
                        lineTo(42f * sx, 12f * sy)
                        lineTo(42f * sx, 23.2f * sy)
                        lineTo(16.5f * sx, 23.2f * sy)
                        lineTo(10f * sx, 19.5f * sy)
                        close()
                    }
                    drawPath(
                        body,
                        Brush.linearGradient(
                            listOf(Color(0xFF334155), Color(0xFF1E293B), Color(0xFF0F172A)),
                            Offset.Zero,
                            Offset(size.width, size.height),
                        ),
                    )
                    drawPath(body, Color(0xFF64748B), style = Stroke(1.15f * sx, join = StrokeJoin.Round))

                    // 六角形高能等离子电容核
                    val hex = Path().apply {
                        moveTo(19f * sx, 14f * sy)
                        lineTo(23.5f * sx, 12f * sy)
                        lineTo(28f * sx, 14f * sy)
                        lineTo(28f * sx, 18.2f * sy)
                        lineTo(23.5f * sx, 20.2f * sy)
                        lineTo(19f * sx, 18.2f * sy)
                        close()
                    }
                    drawPath(hex, Color(0xFF064E3B))
                    drawPath(hex, Color(0xFF34D399), style = Stroke(1.1f * sx))
                    drawCircle(Color(0xFFA7F3D0), radius = 2.1f * sx, center = Offset(23.5f * sx, 16.1f * sy))

                    // 上下分体电磁导轨
                    val upperRail = Path().apply {
                        moveTo(40f * sx, 10.2f * sy)
                        lineTo(59.5f * sx, 11.4f * sy)
                        lineTo(64.5f * sx, 13.2f * sy)
                        lineTo(58f * sx, 14.5f * sy)
                        lineTo(40f * sx, 14.5f * sy)
                        close()
                    }
                    val lowerRail = Path().apply {
                        moveTo(40f * sx, 18.7f * sy)
                        lineTo(58f * sx, 18.7f * sy)
                        lineTo(64.5f * sx, 20f * sy)
                        lineTo(59.5f * sx, 21.8f * sy)
                        lineTo(40f * sx, 22.8f * sy)
                        close()
                    }
                    drawPath(upperRail, Color(0xFF1E293B))
                    drawPath(upperRail, Color(0xFF6EE7B7).copy(alpha = 0.7f), style = Stroke(0.95f * sx, join = StrokeJoin.Round))
                    drawPath(lowerRail, Color(0xFF1E293B))
                    drawPath(lowerRail, Color(0xFF6EE7B7).copy(alpha = 0.7f), style = Stroke(0.95f * sx, join = StrokeJoin.Round))

                    // 导轨间发光等离子芯通道
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF10B981), Color(0xFFA7F3D0), Color.White),
                            startX = 33f * sx,
                            endX = 61.5f * sx,
                        ),
                        topLeft = Offset(33f * sx, 14.9f * sy),
                        size = Size(28.5f * sx, 3.2f * sy),
                        cornerRadius = CornerRadius(1.6f * sy),
                    )

                    // 3 道倾斜散热发光线圈
                    listOf(44f to 10.4f, 49f to 10.7f, 54f to 11.0f).forEach { (lx, ly) ->
                        drawLine(
                            Color(0xFF6EE7B7),
                            Offset(lx * sx, ly * sy),
                            Offset((lx - 1.5f) * sx, 14.2f * sy),
                            strokeWidth = 1.35f * sx,
                            cap = StrokeCap.Round,
                        )
                    }
                    // 双枪口放电尖端
                    drawLine(Color(0xFFA7F3D0), Offset(63f * sx, 13.4f * sy), Offset(66.8f * sx, 14.1f * sy), 1.4f * sx, StrokeCap.Round)
                    drawLine(Color(0xFFA7F3D0), Offset(63f * sx, 19.8f * sy), Offset(66.8f * sx, 19.1f * sy), 1.4f * sx, StrokeCap.Round)
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(c.positive.copy(alpha = bloomPulse)),
                    )
                    BasicText(
                        formatPower(vehicle.chargePower) ?: "快充中",
                        style = ZoomType.caption.num().copy(
                            color = c.positive,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }

        RangeBlock(
            vehicle,
            Modifier.padding(start = 24.dp, top = if (vehicle.hasFuel) 2.dp else 10.dp),
        )
    }
}

@Composable
private fun HeroMeta(v: VehicleSnapshot, ble: BleLinkState, bleRke: Boolean) {
    val c = ZoomTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val odo = odometerKm(v.totalOdometer)?.let { "总里程 $it km" }
        BasicText(
            listOfNotNull(if (v.charging) chargeNote(v) else channelLabel(ble, bleRke), odo).joinToString(" · "),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            style = ZoomType.footnote.copy(color = if (v.charging) c.positive else c.text2),
        )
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
    val fuelAccent = Color(0xFFF59E0B)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                if (v.hasFuel) "综合续航" else "可续航",
                style = ZoomType.footnote.copy(color = c.text2, fontWeight = FontWeight.Normal),
            )
            Spacer(Modifier.width(7.dp))
            BasicText(
                "RANGE",
                style = ZoomType.caption.num().copy(
                    color = c.text3,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.em,
                ),
            )
            if (v.hasFuel) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    BasicText(
                        "增程",
                        style = ZoomType.caption.copy(color = c.ink, fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
        Spacer(Modifier.height(if (v.hasFuel) 2.dp else 6.dp))
        BasicText(
            buildAnnotatedString {
                append(v.totalRangeMile.toString())
                withStyle(
                    SpanStyle(
                        fontFamily = ZoomNumFamily,
                        fontSize = if (v.hasFuel) 17.sp else ZoomTheme.dimens.lg,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp,
                        color = c.text2,
                    ),
                ) { append(" km") }
            },
            style = ZoomType.hero.copy(
                color = c.text,
                fontSize = if (v.hasFuel) 62.sp else 74.sp,
                lineHeight = if (v.hasFuel) 58.sp else 70.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
        )
        Spacer(Modifier.height(if (v.hasFuel) 8.dp else 10.dp))

        if (v.hasFuel) {
            val evClr = if (v.charging) c.positive else c.ink
            val evBarClr = if (v.charging) c.positive else c.live
            // 统一电与油图标的 18dp 徽章底框与 12dp 矢量尺寸
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (v.charging) c.positive.copy(alpha = 0.16f) else c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        ZoomIcon(ZoomIcons.Energy, Modifier.size(12.dp), evClr, scaleWithUser = false)
                    }
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        "${v.socDsp}% · ${v.remainedPowerMile} km",
                        maxLines = 1,
                        softWrap = false,
                        style = ZoomType.caption.num().copy(
                            color = if (v.charging) c.positive else c.text,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                EnergyTrackBar(v.socDsp / 100f, evBarClr, c.well, Modifier.width(116.dp))
            }
            Spacer(Modifier.height(6.dp))
            val fuelPct = v.fuelPercent
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(fuelAccent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        FuelPumpIcon(fuelAccent, Modifier.size(12.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        "${fuelPct?.let { "$it%" } ?: "—"} · ${v.remainedOilMile} km",
                        maxLines = 1,
                        softWrap = false,
                        style = ZoomType.caption.num().copy(color = c.text2, fontWeight = FontWeight.Medium),
                    )
                }
                EnergyTrackBar((fuelPct ?: 0) / 100f, fuelAccent, c.well, Modifier.width(116.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EnergyTrackBar(
                    v.socDsp / 100f,
                    if (v.charging) c.positive else c.live,
                    c.well,
                    Modifier.width(120.dp),
                )
                Spacer(Modifier.width(8.dp))
                BasicText(
                    "${v.socDsp}%",
                    style = ZoomType.footnote.num().copy(
                        color = if (v.charging) c.positive else c.text2,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
private fun EnergyTrackBar(
    progress: Float,
    fill: Color,
    track: Color,
    modifier: Modifier = Modifier,
) {
    val p = progress.coerceIn(0f, 1f)
    Box(
        modifier
            .height(3.5.dp)
            .clip(CircleShape)
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(p)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(fill),
        )
    }
}

@Composable
private fun FuelPumpIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val sw = size.minDimension * 0.11f
        val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val bl = size.width * 0.18f
        val bt = size.height * 0.12f
        val bw = size.width * 0.46f
        val bh = size.height * 0.76f
        drawRoundRect(
            color = tint,
            topLeft = Offset(bl, bt),
            size = Size(bw, bh),
            cornerRadius = CornerRadius(sw),
            style = stroke,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(bl + bw * 0.22f, bt + bh * 0.16f),
            size = Size(bw * 0.56f, bh * 0.24f),
            cornerRadius = CornerRadius(sw * 0.5f),
        )
        val hose = Path().apply {
            val rx = bl + bw
            moveTo(rx, bt + bh * 0.35f)
            lineTo(rx + size.width * 0.16f, bt + bh * 0.35f)
            lineTo(rx + size.width * 0.16f, bt + bh * 0.78f)
            lineTo(rx + size.width * 0.28f, bt + bh * 0.78f)
            lineTo(rx + size.width * 0.28f, bt + bh * 0.20f)
        }
        drawPath(hose, tint, style = stroke)
    }
}

private data class QuickButtonView(
    val icon: ImageVector,
    val title: String,
    val sub: String,
    val active: Boolean,
    val warn: Boolean,
)

private fun WidgetButton.toQuickView(v: VehicleSnapshot): QuickButtonView = when (this) {
    WidgetButton.LockToggle -> {
        val locked = v.doorsLocked
        QuickButtonView(
            icon = if (locked) ZoomIcons.LockFill else ZoomIcons.Unlock,
            title = if (locked) "已锁" else "已解锁",
            sub = if (locked) "点击解锁" else "点击锁车",
            active = locked,
            warn = !locked,
        )
    }
    WidgetButton.AirToggle -> QuickButtonView(
        icon = if (v.airOn) ZoomIcons.AcFill else ZoomIcons.Ac,
        title = if (v.airOn) "${v.resolvedAirTemp()}°" else "空调",
        sub = if (v.airOn) "运行中" else "已关闭",
        active = v.airOn,
        warn = false,
    )
    WidgetButton.WindowToggle -> {
        val open = v.windowsOpen
        QuickButtonView(
            icon = if (open) ZoomIcons.WinFill else ZoomIcons.Win,
            title = if (open) "车窗开" else "车窗",
            sub = if (open) "点击关闭" else "四窗关闭",
            active = open,
            warn = open,
        )
    }
    WidgetButton.WindowSlit -> QuickButtonView(
        icon = ZoomIcons.Air,
        title = "留缝",
        sub = "一键透气",
        active = false,
        warn = false,
    )
    WidgetButton.TrunkToggle -> QuickButtonView(
        icon = ZoomIcons.Trunk,
        title = if (v.trunkOpen) "尾门开" else "尾门",
        sub = if (v.trunkOpen) "点击关闭" else "已关闭",
        active = v.trunkOpen,
        warn = v.trunkOpen,
    )
    WidgetButton.SunroofToggle -> QuickButtonView(
        icon = if (v.sunroofOpen) ZoomIcons.RoofFill else ZoomIcons.Roof,
        title = if (v.sunroofOpen) "遮阳帘开" else "遮阳帘",
        sub = if (v.sunroofOpen) "已展开" else "已闭合",
        active = v.sunroofOpen,
        warn = false,
    )
    WidgetButton.SentryToggle -> {
        val on = v.sentry == 1
        QuickButtonView(
            icon = if (on) ZoomIcons.ShieldFill else ZoomIcons.Shield,
            title = "哨兵",
            sub = if (on) "守护中" else "已关闭",
            active = on,
            warn = false,
        )
    }
    WidgetButton.FindCar -> QuickButtonView(ZoomIcons.Find, "寻车", "闪灯鸣笛", false, false)
    WidgetButton.FlashLight -> QuickButtonView(ZoomIcons.Flash, "闪灯", "静音寻车", false, false)
    WidgetButton.Whistle -> QuickButtonView(ZoomIcons.Horn, "鸣笛", "仅响喇叭", false, false)
    WidgetButton.FrontDefrost -> QuickButtonView(
        icon = if (v.frontDefrostOn) ZoomIcons.DefrostFill else ZoomIcons.Defrost,
        title = "前除霜",
        sub = if (v.frontDefrostOn) "开启中" else "点击开启",
        active = v.frontDefrostOn,
        warn = false,
    )
    WidgetButton.RearDefrost -> QuickButtonView(
        icon = if (v.rearDefrostOn) ZoomIcons.RearDefrostFill else ZoomIcons.RearDefrost,
        title = "后除霜",
        sub = if (v.rearDefrostOn) "开启中" else "点击开启",
        active = v.rearDefrostOn,
        warn = false,
    )
    WidgetButton.UnlockChargeGun -> QuickButtonView(
        icon = ZoomIcons.Energy,
        title = "解锁枪",
        sub = if (v.gunConnected) "已插枪" else "未插枪",
        active = v.gunConnected,
        warn = false,
    )
}

@Composable
private fun QuickModuleCard(
    v: VehicleSnapshot,
    slots: List<WidgetButton>,
    busy: QuickKey?,
    popKey: QuickKey?,
    popToken: Int,
    reorderMode: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
    onTapQuick: (WidgetButton) -> Unit,
    onReorderQuick: (List<WidgetButton>) -> Unit,
    onEditQuick: () -> Unit,
    isModuleDragging: Boolean = false,
) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    val normalized = QuickButtons.normalize(slots)
    val len = normalized.size

    Column(
        Modifier
            .fillMaxWidth()
            .zoomSurface(c, d.rCard)
            .padding(d.cardPad),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("快捷控车", style = ZoomType.subhead.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(8.dp))
            BasicText(
                when {
                    isModuleDragging -> "上下拖动整行换位"
                    reorderMode -> "长按此卡上下拖动"
                    else -> "长按标题/按钮拖拽"
                },
                style = ZoomType.caption.copy(color = if (isModuleDragging) c.ink else c.text3),
            )
            Spacer(Modifier.weight(1f))
            if (reorderMode) {
                ReorderArrows(canMovePrev, canMoveNext, onMovePrev, onMoveNext)
            } else {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(c.well)
                        .clickable(onClick = onEditQuick)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    BasicText(
                        "自定义 ${len}项 ›",
                        style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }

        QuickButtonsGrid(
            v = v,
            slots = normalized,
            busy = busy,
            popKey = popKey,
            popToken = popToken,
            dragEnabled = !reorderMode,
            onTapQuick = onTapQuick,
            onReorderQuick = onReorderQuick,
        )
    }
}

private fun buildQuickRows(slots: List<WidgetButton>): List<Pair<Boolean, List<WidgetButton>>> {
    val len = slots.size
    val useTopWidePair = len == 2 || len == 4 || len == 5 || len == 7 || len == 8
    val wideTailPair = len == 7
    val out = mutableListOf<Pair<Boolean, List<WidgetButton>>>()
    if (useTopWidePair) {
        out.add(true to slots.take(2))
        val mid = if (wideTailPair) slots.subList(2, 5) else slots.drop(2)
        mid.chunked(3).forEach { chunk -> out.add(false to chunk) }
        if (wideTailPair) {
            out.add(true to slots.takeLast(2))
        }
    } else {
        slots.chunked(3).forEach { chunk -> out.add(false to chunk) }
    }
    return out
}

@Composable
private fun QuickButtonsGrid(
    v: VehicleSnapshot,
    slots: List<WidgetButton>,
    busy: QuickKey?,
    popKey: QuickKey?,
    popToken: Int,
    dragEnabled: Boolean,
    onTapQuick: (WidgetButton) -> Unit,
    onReorderQuick: (List<WidgetButton>) -> Unit,
) {
    val c = ZoomTheme.colors
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val tileShape = RoundedCornerShape(ZoomTheme.dimens.rCtl)

    val stableButtons = remember(slots.toSet()) { WidgetButton.entries.filter { it in slots } }
    val targetRects = remember { mutableStateMapOf<WidgetButton, Rect>() }
    val posAnims = remember {
        WidgetButton.entries.associateWith { Animatable(Offset.Zero, Offset.VectorConverter) }
    }
    val initialized = remember { mutableStateMapOf<WidgetButton, Boolean>() }
    val ghostPos = remember { Animatable(Offset.Zero, Offset.VectorConverter) }

    var draggingBtn by remember { mutableStateOf<WidgetButton?>(null) }
    var dragVisualPos by remember { mutableStateOf(Offset.Zero) }
    var lastSwapMs by remember { mutableLongStateOf(0L) }

    val latestSlots by rememberUpdatedState(slots)
    val latestDragEnabled by rememberUpdatedState(dragEnabled)
    val latestOnReorder by rememberUpdatedState(onReorderQuick)

    stableButtons.forEach { btn ->
        val dest = targetRects[btn]?.topLeft
        LaunchedEffect(dest) {
            val target = dest ?: return@LaunchedEffect
            if (initialized[btn] != true) {
                posAnims.getValue(btn).snapTo(target)
                initialized[btn] = true
            } else if (draggingBtn != btn) {
                posAnims.getValue(btn).animateTo(
                    target,
                    spring(dampingRatio = 0.76f, stiffness = 230f),
                )
            }
        }
    }

    val activeDragBtn = draggingBtn
    val ghostDest = activeDragBtn?.let { targetRects[it]?.topLeft }
    LaunchedEffect(activeDragBtn, ghostDest) {
        val target = ghostDest ?: return@LaunchedEffect
        ghostPos.animateTo(
            target,
            spring(dampingRatio = 0.78f, stiffness = 240f),
        )
    }

    val scales = stableButtons.associateWith { btn ->
        animateFloatAsState(
            targetValue = if (draggingBtn == btn) 1.05f else 1f,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
            label = "qbtnScale_${btn.key}",
        ).value
    }
    val elevationsDp = stableButtons.associateWith { btn ->
        animateFloatAsState(
            targetValue = if (draggingBtn == btn) 10f else 0f,
            animationSpec = tween(160),
            label = "qbtnElev_${btn.key}",
        ).value
    }

    val wideSet = remember(slots) {
        buildQuickRows(slots)
            .filter { it.first }
            .flatMap { it.second }
            .toSet()
    }
    val gapPx = with(density) { 8.dp.roundToPx() }

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestDragEnabled) return@awaitEachGesture
                    val startOffset = down.position
                    val hit = targetRects.entries.firstOrNull { (k, r) ->
                        k in latestSlots && r.contains(startOffset)
                    }?.key ?: return@awaitEachGesture

                    val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    val startRect = targetRects[hit] ?: return@awaitEachGesture

                    draggingBtn = hit
                    dragVisualPos = startRect.topLeft
                    lastSwapMs = SystemClock.uptimeMillis()
                    scope.launch { ghostPos.snapTo(startRect.topLeft) }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                    var activePointer = longPress.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == activePointer }
                            ?: event.changes.firstOrNull { it.pressed }
                            ?: break
                        activePointer = change.id
                        if (change.changedToUpIgnoreConsumed() || !change.pressed) break

                        val delta = change.positionChange()
                        if (delta != Offset.Zero) {
                            change.consume()
                            dragVisualPos += delta
                            val now = SystemClock.uptimeMillis()
                            val curRect = targetRects[hit]
                            if (now - lastSwapMs >= 220L && curRect != null) {
                                val dragCenter = dragVisualPos + Offset(curRect.width / 2f, curRect.height / 2f)
                                val target = targetRects.entries.firstOrNull { (k, rect) ->
                                    if (k == hit || k !in latestSlots) return@firstOrNull false
                                    val padX = rect.width * 0.15f
                                    val padY = rect.height * 0.15f
                                    Rect(
                                        left = rect.left + padX,
                                        top = rect.top + padY,
                                        right = rect.right - padX,
                                        bottom = rect.bottom - padY,
                                    ).contains(dragCenter)
                                }?.key
                                if (target != null) {
                                    val list = latestSlots.toMutableList()
                                    val from = list.indexOf(hit)
                                    val to = list.indexOf(target)
                                    if (from in list.indices && to in list.indices && from != to) {
                                        val moved = list.removeAt(from)
                                        list.add(to, moved)
                                        lastSwapMs = now
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        latestOnReorder(list)
                                    }
                                }
                            }
                        }
                    }

                    val releasePos = dragVisualPos
                    scope.launch {
                        posAnims[hit]?.snapTo(releasePos)
                        draggingBtn = null
                        val dest = targetRects[hit]?.topLeft ?: releasePos
                        posAnims[hit]?.animateTo(
                            dest,
                            spring(dampingRatio = 0.78f, stiffness = 240f),
                        )
                    }
                }
            },
    ) {
        if (activeDragBtn != null) {
            val ghostRect = targetRects[activeDragBtn]
            if (ghostRect != null) {
                Box(
                    Modifier
                        .zIndex(1f)
                        .size(
                            with(density) { ghostRect.width.toDp() },
                            with(density) { ghostRect.height.toDp() },
                        )
                        .graphicsLayer {
                            translationX = ghostPos.value.x
                            translationY = ghostPos.value.y
                        }
                        .clip(tileShape)
                        .background(c.accentSoft.copy(alpha = 0.25f))
                        .border(1.dp, c.ink.copy(alpha = 0.45f), tileShape),
                )
            }
        }

        Layout(
            content = {
                stableButtons.forEach { btn ->
                    key(btn) {
                        val qKey = btn.toQuickKey()
                        val view = btn.toQuickView(v)
                        QuickTileButton(
                            view = view,
                            isWide = btn in wideSet,
                            isLockActive = btn == WidgetButton.LockToggle && view.active,
                            busy = busy == qKey,
                            pop = if (popKey == qKey) popToken else 0,
                            isDragging = draggingBtn == btn,
                            onClick = { if (draggingBtn == null) onTapQuick(btn) },
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().zIndex(2f),
        ) { measurables, constraints ->
            val totalW = constraints.maxWidth
            val halfW = ((totalW - gapPx) / 2).coerceAtLeast(1)
            val thirdW = ((totalW - gapPx * 2) / 3).coerceAtLeast(1)
            val measurableByBtn = stableButtons.zip(measurables).toMap()

            val rows = buildQuickRows(slots)
            val placeables = mutableMapOf<WidgetButton, androidx.compose.ui.layout.Placeable>()
            val newRects = mutableMapOf<WidgetButton, Rect>()

            var y = 0
            rows.forEachIndexed { rowIdx, (isWideRow, rowBtns) ->
                if (rowIdx > 0) y += gapPx
                val cellW = if (isWideRow) halfW else thirdW
                val raw = rowBtns.mapNotNull { btn ->
                    measurableByBtn[btn]?.let { m ->
                        btn to m.measure(Constraints(minWidth = cellW, maxWidth = cellW, minHeight = 0, maxHeight = Constraints.Infinity))
                    }
                }
                if (raw.isNotEmpty()) {
                    val rowH = raw.maxOf { it.second.height }
                    raw.forEachIndexed { colIdx, (btn, p) ->
                        val x = colIdx * (cellW + gapPx)
                        placeables[btn] = p
                        newRects[btn] = Rect(x.toFloat(), y.toFloat(), (x + cellW).toFloat(), (y + rowH).toFloat())
                    }
                    y += rowH
                }
            }

            newRects.forEach { (btn, rect) ->
                if (targetRects[btn] != rect) targetRects[btn] = rect
            }

            layout(totalW, y.coerceAtLeast(1)) {
                stableButtons.forEach { btn ->
                    val p = placeables[btn] ?: return@forEach
                    val rect = newRects[btn] ?: return@forEach
                    val isDrag = draggingBtn == btn
                    val visual = when {
                        isDrag -> dragVisualPos
                        initialized[btn] == true -> posAnims.getValue(btn).value
                        else -> rect.topLeft
                    }
                    val sc = scales[btn] ?: 1f
                    val el = (elevationsDp[btn] ?: 0f) * density.density
                    p.placeWithLayer(0, 0, zIndex = if (isDrag) 18f else 2f) {
                        translationX = visual.x
                        translationY = visual.y
                        scaleX = sc
                        scaleY = sc
                        shadowElevation = el
                        shape = tileShape
                        clip = false
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTileButton(
    view: QuickButtonView,
    isWide: Boolean,
    isLockActive: Boolean,
    busy: Boolean,
    pop: Int,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = ZoomTheme.colors
    val r = ZoomTheme.dimens.rCtl
    val shape = RoundedCornerShape(r)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        tween(120, easing = ZoomEase),
        label = "qtilepress",
    )
    val popScale = remember { Animatable(1f) }
    LaunchedEffect(pop) {
        if (pop == 0) return@LaunchedEffect
        popScale.animateTo(1f, keyframes { durationMillis = 480; 1f at 0; 1.07f at 160; 1f at 480 })
    }
    val bg = when {
        view.warn -> c.attn.copy(alpha = 0.13f)
        view.active -> c.accentSoft
        else -> c.well
    }
    val bd = when {
        isDragging -> c.ink
        view.warn -> c.attn.copy(alpha = 0.45f)
        view.active -> c.accentRim
        else -> c.cardBd
    }
    val iconTint = when {
        view.warn -> c.attn
        view.active -> c.ink
        else -> c.text2
    }
    val dotColor = when {
        view.warn -> c.attn
        isLockActive -> c.positive
        view.active -> c.ink
        else -> c.cardBd
    }

    Box(
        modifier
            .graphicsLayer {
                val s = if (isDragging) 1f else pressScale * popScale.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(bg)
            .border(if (isDragging) 1.5.dp else 1.dp, bd, shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = if (isWide) 12.dp else 8.dp, vertical = if (isWide) 11.dp else 10.dp),
    ) {
        if (isWide) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ZoomIcon(view.icon, Modifier.size(20.dp), iconTint)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        view.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.subhead.copy(
                            color = if (view.active) c.ink else c.text,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    BasicText(
                        view.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(
                            color = if (view.warn) c.attn else c.text3,
                        ),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                ZoomIcon(view.icon, Modifier.size(17.dp), iconTint)
                Spacer(Modifier.width(5.dp))
                BasicText(
                    view.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = ZoomType.caption.copy(
                        color = if (view.warn) c.attn else if (view.active) c.ink else c.text,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
        if (busy) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(c.ink),
            )
        }
    }
}

@Composable
private fun BentoModuleCard(
    mod: HomeModule,
    v: VehicleSnapshot,
    bleRke: Boolean,
    homeTemp: Int,
    sentryBusy: Boolean,
    reorderMode: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
    onStepTemp: (Int) -> Unit,
    onToggleAc: () -> Unit,
    onToggleSentry: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    val shape = RoundedCornerShape(d.rCard)
    val iconBox = (32f * d.iconScale.coerceIn(0.88f, 1.24f)).dp

    Column(
        Modifier
            .fillMaxSize()
            .defaultMinSize(minHeight = 120.dp)
            .clip(shape)
            .zoomSurface(c, d.rCard)
            .clickable(onClick = onClick)
            .padding(d.cardPad),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        when (mod) {
            HomeModule.Climate -> {
                val pct = ((homeTemp - 18f) / 14f).coerceIn(0.08f, 1f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(iconBox)
                            .clip(RoundedCornerShape(d.rXs))
                            .background(c.well),
                        contentAlignment = Alignment.Center,
                    ) {
                        ZoomIcon(
                            if (v.airOn) ZoomIcons.AcFill else ZoomIcons.Ac,
                            Modifier.size(18.dp),
                            if (v.airOn) c.ink else c.text2,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (reorderMode) {
                        ReorderArrows(canMovePrev, canMoveNext, onMovePrev, onMoveNext)
                    } else {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (v.airOn) c.accentSoft else c.well)
                                .clickable(onClick = onToggleAc)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (v.airOn) c.ink else c.text3),
                                )
                                BasicText(
                                    if (v.airOn) "运行中" else "关闭",
                                    style = ZoomType.caption.copy(
                                        color = if (v.airOn) c.ink else c.text3,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.well)
                                .clickable { onStepTemp(-1) },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("−", style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.Bold))
                        }
                        BasicText(
                            "${homeTemp}°",
                            style = ZoomType.title2.num().copy(
                                color = if (v.airOn) c.ink else c.text,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.well)
                                .clickable { onStepTemp(1) },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("+", style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.Bold))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    EnergyTrackBar(if (v.airOn) pct else 0.35f, if (v.airOn) c.live else c.text3.copy(alpha = 0.45f), c.well, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        if (v.airOn) "空调 · 净化${if (v.purifierOn) "开" else "关"}"
                        else v.vehicleTemperature.takeIf { it.isNotBlank() }?.let { "空调关 · 车内 ${it}°" } ?: "空调 · 已关闭",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = c.text2),
                    )
                }
            }
            HomeModule.Energy -> {
                ModuleHeader(
                    icon = ZoomIcons.Energy,
                    iconTint = if (v.charging) c.positive else c.text2,
                    iconBox = iconBox,
                    reorderMode = reorderMode,
                    canMovePrev = canMovePrev,
                    canMoveNext = canMoveNext,
                    onMovePrev = onMovePrev,
                    onMoveNext = onMoveNext,
                    trailingText = if (v.charging) "快充中" else "能量",
                    trailingAccent = v.charging,
                    trailingColor = if (v.charging) c.positive else c.text3,
                )
                Spacer(Modifier.height(10.dp))
                Column {
                    BasicText(
                        "${v.socDsp}%",
                        style = ZoomType.title2.num().copy(color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Medium),
                    )
                    Spacer(Modifier.height(8.dp))
                    EnergyTrackBar(v.socDsp / 100f, if (v.charging) c.positive else c.live, c.well, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        "充电 · ${chargeNote(v)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = c.text2),
                    )
                }
            }
            HomeModule.Guard -> {
                val sentryOn = v.sentry == 1
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(iconBox)
                            .clip(RoundedCornerShape(d.rXs))
                            .background(c.well),
                        contentAlignment = Alignment.Center,
                    ) {
                        ZoomIcon(
                            if (sentryOn) ZoomIcons.ShieldFill else ZoomIcons.Shield,
                            Modifier.size(18.dp),
                            if (sentryOn) c.ink else c.text2,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (reorderMode) {
                        ReorderArrows(canMovePrev, canMoveNext, onMovePrev, onMoveNext)
                    } else {
                        Box(Modifier.graphicsLayer { alpha = if (sentryBusy) 0.55f else 1f }) {
                            ZoomSwitch(sentryOn) { onToggleSentry(!sentryOn) }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column {
                    BasicText(
                        if (sentryOn) "守护中" else "已关闭",
                        style = ZoomType.title2.copy(
                            color = if (sentryOn) c.ink else c.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        if (sentryOn) "哨兵 · 灵敏度${listOf("低", "中", "高")[v.sentryLv.coerceIn(0, 2)]}" else "哨兵 · 点击开启守护",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = c.text2),
                    )
                }
            }
            HomeModule.Control -> {
                val hasWarn = !v.doorsLocked || !v.windowsClosed || v.trunkOpen
                val summary = when {
                    !v.doorsLocked -> "车门未锁"
                    !v.windowsClosed -> "车窗开"
                    v.trunkOpen -> "尾门打开"
                    else -> "一切正常"
                }
                ModuleHeader(
                    icon = ZoomIcons.Grid,
                    iconTint = if (hasWarn) c.attn else c.text2,
                    iconBox = iconBox,
                    reorderMode = reorderMode,
                    canMovePrev = canMovePrev,
                    canMoveNext = canMoveNext,
                    onMovePrev = onMovePrev,
                    onMoveNext = onMoveNext,
                    trailingText = if (bleRke) "近车单击 ›" else "全部 ›",
                    trailingAccent = false,
                    trailingColor = c.text3,
                )
                Spacer(Modifier.height(10.dp))
                Column {
                    BasicText(
                        summary,
                        style = ZoomType.title2.copy(
                            color = if (hasWarn) c.attn else c.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "控制 · 车窗 · 遮阳帘 · 尾门",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = c.text2),
                    )
                }
            }
            HomeModule.Location -> {
                ModuleHeader(
                    icon = ZoomIcons.Pin,
                    iconTint = c.ink,
                    iconBox = iconBox,
                    reorderMode = reorderMode,
                    canMovePrev = canMovePrev,
                    canMoveNext = canMoveNext,
                    onMovePrev = onMovePrev,
                    onMoveNext = onMoveNext,
                    trailingText = "导航 ›",
                    trailingAccent = true,
                    trailingColor = c.ink,
                )
                Spacer(Modifier.height(10.dp))
                Column {
                    BasicText(
                        v.address.ifBlank { "暂无定位" },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        if (v.validGps == 1) "位置 · GPS 有效" else "位置 · 定位可能陈旧",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                }
            }
            HomeModule.Health -> {
                val tyres = v.health.tyres
                val meanKpa = tyres.map { it.kpa }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
                val healthWarn = v.health.synced && !v.health.allClear
                ModuleHeader(
                    icon = ZoomIcons.Heart,
                    iconTint = if (healthWarn) c.alert else c.positive,
                    iconBox = iconBox,
                    reorderMode = reorderMode,
                    canMovePrev = canMovePrev,
                    canMoveNext = canMoveNext,
                    onMovePrev = onMovePrev,
                    onMoveNext = onMoveNext,
                    trailingText = "报告 ›",
                    trailingAccent = false,
                    trailingColor = if (healthWarn) c.alert else c.text3,
                )
                Spacer(Modifier.height(10.dp))
                Column {
                    BasicText(
                        when {
                            !v.health.synced -> "待同步"
                            healthWarn -> v.health.summary
                            meanKpa != null -> "$meanKpa kPa"
                            else -> "全部正常"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.title2.num().copy(
                            color = if (healthWarn) c.alert else c.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        if (!v.health.synced) "下拉同步车况后显示"
                        else if (healthWarn) "点击查看异常处理详情"
                        else "车况 · 报警位 ${v.health.alarms.size} 项无异常",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ZoomType.caption.copy(color = if (healthWarn) c.alert else c.text2),
                    )
                }
            }
            HomeModule.Quick -> Unit
        }
    }
}

@Composable
private fun ModuleHeader(
    icon: ImageVector,
    iconTint: Color,
    iconBox: Dp,
    reorderMode: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onMovePrev: () -> Unit,
    onMoveNext: () -> Unit,
    trailingText: String,
    trailingAccent: Boolean,
    trailingColor: Color,
) {
    val c = ZoomTheme.colors
    val d = ZoomTheme.dimens
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(iconBox)
                .clip(RoundedCornerShape(d.rXs))
                .background(c.well),
            contentAlignment = Alignment.Center,
        ) {
            ZoomIcon(icon, Modifier.size(18.dp), iconTint)
        }
        Spacer(Modifier.weight(1f))
        if (reorderMode) {
            ReorderArrows(canMovePrev, canMoveNext, onMovePrev, onMoveNext)
        } else {
            BasicText(
                trailingText,
                maxLines = 1,
                style = ZoomType.caption.copy(
                    color = trailingColor,
                    fontWeight = if (trailingAccent) FontWeight.SemiBold else FontWeight.Medium,
                ),
            )
        }
    }
}

@Composable
private fun ReorderArrows(
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val c = ZoomTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.well)
                .clickable(enabled = canPrev, onClick = onPrev)
                .graphicsLayer { alpha = if (canPrev) 1f else 0.3f },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("←", style = ZoomType.caption.copy(color = c.text, fontWeight = FontWeight.Bold))
        }
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.well)
                .clickable(enabled = canNext, onClick = onNext)
                .graphicsLayer { alpha = if (canNext) 1f else 0.3f },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("→", style = ZoomType.caption.copy(color = c.text, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun FloatingReorderBar(
    onResetOrder: () -> Unit,
    onDone: () -> Unit,
) {
    val c = ZoomTheme.colors
    val shape = CircleShape
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 14.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.42f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (c.isDark) 0.50f else 0.18f),
            )
            .clip(shape)
            .background(c.bar)
            .border(1.dp, c.accentRim, shape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(c.ink),
        )
        BasicText(
            "长按拖动调整排序",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.Medium),
        )
        Box(
            Modifier
                .clip(CircleShape)
                .background(c.well)
                .border(1.dp, c.line, CircleShape)
                .clickable(onClick = onResetOrder)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            BasicText(
                "默认",
                style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.Medium),
            )
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(c.accentSoft)
                .border(1.dp, c.ink, CircleShape)
                .clickable(onClick = onDone)
                .padding(horizontal = 13.dp, vertical = 6.dp),
        ) {
            BasicText(
                "完成排序",
                style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
private fun ModuleReorderFooter(
    reorderMode: Boolean,
    onToggleReorder: () -> Unit,
    onResetOrder: () -> Unit,
) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.well)
            .border(1.dp, c.sunkBd, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            "长按模块或快捷按钮可拖拽排序",
            Modifier.weight(1f),
            style = ZoomType.caption.copy(color = c.text2),
        )
        BasicText(
            if (reorderMode) "完成排序" else "编辑排序",
            Modifier.clickable(onClick = onToggleReorder),
            style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
        )
        BasicText("  |  ", style = ZoomType.caption.copy(color = c.text3))
        BasicText(
            "默认",
            Modifier.clickable(onClick = onResetOrder),
            style = ZoomType.caption.copy(color = c.text3),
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

internal fun odometerKm(raw: String): String? {
    val km = raw.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return null
    if (km <= 0.0) return null
    return "%,d".format(Locale.ROOT, km.toLong())
}

private fun channelLabel(ble: BleLinkState, bleRke: Boolean): String = when {
    ble == BleLinkState.Connected && bleRke -> "近车蓝牙"
    ble == BleLinkState.Nearby -> "已靠近"
    else -> "云端控车"
}

private fun chargeNote(v: VehicleSnapshot): String = when {
    v.charging -> formatPower(v.chargePower)?.let { "充电中 · $it" } ?: "充电中"
    v.gunConnected -> "已插枪 · 未开始充电"
    !v.chargeTasksSynced -> "预约未同步"
    v.chargeReserveOn -> "预约 ${v.chargeWindowText}"
    v.chargeWindowText.isNotBlank() -> "未启用 · ${v.chargeWindowText}"
    else -> "未预约充电"
}

private fun formatPower(raw: String): String? {
    val t = raw.trim()
    if (t.isBlank() || t == "0" || t == "0.0") return null
    return if (t.contains("kW", ignoreCase = true)) t else "$t kW"
}
