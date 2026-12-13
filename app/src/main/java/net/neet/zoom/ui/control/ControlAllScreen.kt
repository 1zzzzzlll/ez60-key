package net.neet.zoom.ui.control

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.component.zoomPress
import net.neet.zoom.core.designsystem.component.zoomSurface
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomColors
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.ConfirmLevel
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.confirmVia

/** 高风险指令按满这么久才下发，和首页、旧版格子同一个时长。 */
private const val HOLD_MS = 800L

/**
 * 全部车控：先看状态再操作。
 *
 * 锁 / 解锁、开 / 关是同一件事的两个方向，合成一个控件，当前状态就是选中态，
 * 不再像旧版那样拆成两格让人自己判断该点哪个。
 *
 * [bleRke] 为真时，有 RKE 码的高风险指令从长按降级成单击（[ControlCmd.confirmVia]）。
 * 锁车走 [onToggleLock]：显示态可能落后，那边会先核实再决定发哪个方向。
 *
 * [washMode] 是洗车/维修模式：开启期间车辆保持解锁，车没锁是预期状态，不再当成注意事项。
 */
@Composable
fun ControlAllScreen(
    onBack: () -> Unit,
    vehicle: VehicleSnapshot,
    bleRke: Boolean,
    features: CarFeatures = CarFeatures.Empty,
    washMode: Boolean = false,
    onCmd: (ControlCmd) -> Unit,
    onToggleLock: (ControlCmd) -> Unit,
    onWashMode: (Boolean) -> Unit = {},
) {
    // 这辆车没有天窗能力时，遮阳帘的卡片和状态行都不出现：点了只会等一分钟再失败。
    val sunroof = features.sunroof
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("全部车控", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item { Overview(vehicle, sunroof, washMode) }
            item { ZoomSection("车门") }
            item { LockCard(vehicle, onToggleLock, washMode) }
            item { WashModeCard(washMode, onWashMode) }
            item { ZoomSection("车窗", windowSummary(vehicle.windowMode())) }
            item { WindowCard(vehicle, bleRke, onCmd) }
            item { ZoomSection(if (sunroof) "遮阳帘与尾门" else "尾门") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (sunroof) {
                        OpenCloseCard(
                            title = "遮阳帘",
                            icon = ZoomIcons.Roof,
                            open = vehicle.sunroofOpen,
                            warnWhenOpen = false,
                            openCmd = ControlCmd.OpenDormer,
                            closeCmd = ControlCmd.CloseDormer,
                            bleRke = bleRke,
                            onCmd = onCmd,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OpenCloseCard(
                        title = "尾门",
                        icon = ZoomIcons.Trunk,
                        open = vehicle.trunkOpen,
                        warnWhenOpen = true,
                        openCmd = ControlCmd.OpenTrunk,
                        closeCmd = ControlCmd.CloseTrunk,
                        bleRke = bleRke,
                        onCmd = onCmd,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item { ZoomSection("寻车", "在停车场找不到车时用") }
            item { FindCard(onCmd) }
        }
    }
}

// ---------------------------------------------------------------- 状态总览

@Composable
private fun Overview(v: VehicleSnapshot, sunroof: Boolean = true, washMode: Boolean = false) {
    val c = ZoomTheme.colors
    val mode = v.windowMode()
    val warns = buildList {
        // 洗车/维修模式本来就是要车不锁，这时不该一直提示「车门未锁」。
        if (!v.doorsLocked && !washMode) add("车门未锁")
        if (mode == WindowMode.Slit) add("车窗留缝")
        if (mode == WindowMode.Open) add("车窗未关")
        if (v.trunkOpen) add("尾门打开")
    }
    ZoomCard(padding = PaddingValues(start = 6.dp, top = 14.dp, end = 16.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopCar(v, c, Modifier.size(118.dp, 200.dp))
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    when (warns.size) {
                        0 -> "一切正常"
                        1 -> warns.first()
                        else -> "${warns.size} 项需要注意"
                    },
                    style = ZoomType.headline.copy(color = c.text),
                )
                v.syncedAt.ifBlank { null }?.let {
                    Spacer(Modifier.height(2.dp))
                    BasicText("同步于 $it", maxLines = 1, style = ZoomType.footnote.num().copy(color = c.text2))
                }
                Spacer(Modifier.height(12.dp))
                StatusLine("车门", if (v.doorsLocked) "已锁" else "未锁", warn = !v.doorsLocked, divider = false)
                StatusLine("车窗", mode.label, warn = mode != WindowMode.Closed)
                if (sunroof) StatusLine("遮阳帘", if (v.sunroofOpen) "打开" else "关闭", warn = false)
                StatusLine("尾门", if (v.trunkOpen) "打开" else "关闭", warn = v.trunkOpen)
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, warn: Boolean, divider: Boolean = true) {
    val c = ZoomTheme.colors
    val tint by animateColorAsState(if (warn) c.attn else c.positive, label = "st")
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = ZoomType.subhead.copy(color = c.text2), modifier = Modifier.weight(1f))
        Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(6.dp))
        BasicText(value, style = ZoomType.subhead.copy(color = if (warn) c.attn else c.text, fontWeight = FontWeight.SemiBold))
    }
}

/**
 * 俯视车身示意。坐标按 118×200 的画布写，和原型 prototype/v3 的 SVG 一致；
 * 开着的窗 / 未锁的门 / 打开的尾门和遮阳帘用 attn 色标出来。
 */
@Composable
private fun TopCar(v: VehicleSnapshot, c: ZoomColors, modifier: Modifier) {
    val lockOpen = !v.doorsLocked
    val winOpen = listOf(
        v.diverWindow == IovSignals.Window.OPEN || v.leftAnteriorWindowDegree >= IovSignals.Window.DEGREE_OPEN,
        v.leftRearWindow == IovSignals.Window.OPEN || v.leftRearWindowDegree >= IovSignals.Window.DEGREE_OPEN,
        v.passengerWindow == IovSignals.Window.OPEN || v.rightAnteriorWindowDegree >= IovSignals.Window.DEGREE_OPEN,
        v.rightRearWindow == IovSignals.Window.OPEN || v.rightRearWindowDegree >= IovSignals.Window.DEGREE_OPEN,
    )
    val trunkLift by animateFloatAsState(if (v.trunkOpen) 1f else 0f, spring(stiffness = Spring.StiffnessLow), label = "trunk")
    Canvas(modifier) {
        val k = minOf(size.width / 118f, size.height / 200f)
        translate((size.width - 118f * k) / 2f, (size.height - 200f * k) / 2f) {
            scale(k, k, pivot = Offset.Zero) {
                drawTopCar(c, lockOpen, winOpen, v.sunroofOpen, trunkLift)
            }
        }
    }
}

private fun DrawScope.drawTopCar(c: ZoomColors, lockOpen: Boolean, winOpen: List<Boolean>, roofOpen: Boolean, trunkLift: Float) {
    val edge = c.text.copy(alpha = 0.34f)
    val fill = c.text.copy(alpha = 0.05f)
    val glass = c.text.copy(alpha = 0.10f)
    val body = Path().apply {
        moveTo(59f, 6f)
        cubicTo(84f, 6f, 95f, 14f, 96f, 40f)
        lineTo(98f, 160f)
        cubicTo(98f, 186f, 86f, 194f, 59f, 194f)
        cubicTo(32f, 194f, 20f, 186f, 20f, 160f)
        lineTo(22f, 40f)
        cubicTo(23f, 14f, 34f, 6f, 59f, 6f)
        close()
    }
    // 后视镜
    listOf(15f, 103f).forEach { x ->
        drawOval(fill, Offset(x - 5f, 59f), Size(10f, 6f))
        drawOval(edge, Offset(x - 5f, 59f), Size(10f, 6f), style = Stroke(1.4f))
    }
    drawPath(body, fill)
    drawPath(body, edge, style = Stroke(1.4f))
    // 前挡、后挡
    drawPath(
        Path().apply {
            moveTo(30f, 62f); quadraticTo(59f, 52f, 88f, 62f); lineTo(84f, 84f); quadraticTo(59f, 78f, 34f, 84f); close()
        },
        glass,
    )
    drawPath(
        Path().apply {
            moveTo(34f, 150f); quadraticTo(59f, 154f, 84f, 150f); lineTo(87f, 165f); quadraticTo(59f, 171f, 31f, 165f); close()
        },
        glass,
    )
    // 遮阳帘 / 天窗
    drawRoundRect(
        if (roofOpen) c.attn.copy(alpha = 0.26f) else c.text.copy(alpha = 0.07f),
        Offset(35f, 89f),
        Size(48f, 56f),
        CornerRadius(8f),
    )
    // 尾门：打开时往后挪一点，像掀开
    translate(0f, 8f * trunkLift) {
        val lid = Path().apply {
            moveTo(27f, 171f); quadraticTo(59f, 179f, 91f, 171f); lineTo(91f, 181f)
            quadraticTo(87f, 192f, 59f, 192f); quadraticTo(31f, 192f, 27f, 181f); close()
        }
        drawPath(lid, if (trunkLift > 0.5f) c.attn.copy(alpha = 0.22f) else c.text.copy(alpha = 0.06f))
        drawPath(lid, if (trunkLift > 0.5f) c.attn else c.text.copy(alpha = 0.24f), style = Stroke(1f))
    }
    // 门缝
    val seam = c.text.copy(alpha = 0.20f)
    listOf(105f, 146f).forEach { y ->
        drawLine(seam, Offset(20f, y), Offset(30f, y), 1f)
        drawLine(seam, Offset(88f, y), Offset(98f, y), 1f)
    }
    // 车窗：左前、左后、右前、右后
    val wins = listOf(
        Offset(24.5f, 66f) to Offset(25f, 101f),
        Offset(25.5f, 109f) to Offset(26f, 141f),
        Offset(93.5f, 66f) to Offset(93f, 101f),
        Offset(92.5f, 109f) to Offset(92f, 141f),
    )
    wins.forEachIndexed { i, (a, b) ->
        val open = winOpen[i]
        drawLine(if (open) c.attn else c.text.copy(alpha = 0.28f), a, b, if (open) 4.5f else 3f, StrokeCap.Round)
    }
    // 门锁：车身两侧四个点
    val lock = if (lockOpen) c.attn else c.positive
    listOf(Offset(13f, 92f), Offset(13f, 128f), Offset(105f, 92f), Offset(105f, 128f)).forEach {
        drawCircle(lock, 3f, it)
    }
}

// ---------------------------------------------------------------- 车门

@Composable
private fun LockCard(v: VehicleSnapshot, onToggleLock: (ControlCmd) -> Unit, washMode: Boolean) {
    val c = ZoomTheme.colors
    val locked = v.doorsLocked
    ZoomCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconWell(if (locked) ZoomIcons.filled(ZoomIcons.Lock) else ZoomIcons.filled(ZoomIcons.Unlock), warn = !locked, size = 44)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(if (locked) "已锁车" else "已解锁", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(2.dp))
                BasicText(
                    when {
                        washMode -> "洗车/维修模式保持解锁中"
                        locked -> "四门已锁"
                        else -> "离车记得锁车"
                    },
                    style = ZoomType.footnote.copy(color = c.text2),
                )
            }
            // 已锁时解锁是次要操作；没锁时「锁车」才是该点的那个。
            ZoomButton(
                text = if (locked) "解锁" else "锁车",
                onClick = { onToggleLock(if (locked) ControlCmd.UnLockDoor else ControlCmd.LockDoor) },
                style = if (locked) ZoomButtonStyle.Secondary else ZoomButtonStyle.Primary,
                small = true,
            )
        }
    }
}

/**
 * 洗车/维修模式开关：开启后后台一直留意锁车状态，车被锁就解锁，满 12 小时自动关闭。
 * 真正的检测和下发在 DigitalKeyEngine，这里只负责开关和说明。
 */
@Composable
private fun WashModeCard(on: Boolean, onToggle: (Boolean) -> Unit) {
    val c = ZoomTheme.colors
    ZoomCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconWell(ZoomIcons.Unlock, warn = false, size = 38)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText("洗车/维修模式", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(2.dp))
                BasicText(
                    if (on) "保持解锁中 · 上锁后会自动解锁，12 小时后自动关闭" else "开启后保持车辆解锁，方便洗车、维修时进出",
                    style = ZoomType.footnote.copy(color = c.text2),
                )
            }
            Spacer(Modifier.width(10.dp))
            ZoomSwitch(on, onToggle = { onToggle(!on) })
        }
    }
}

// ---------------------------------------------------------------- 车窗

private enum class WindowMode(val label: String) { Closed("全关"), Slit("留缝"), Open("全开") }

/**
 * 车况只给每扇窗的开关和 0~1 开度，没有「留缝」这个状态：
 * 开着但每扇都开不到三成，就当是留缝。实车留缝的开度还没量过，阈值先保守取 0.3。
 */
private fun VehicleSnapshot.windowMode(): WindowMode {
    if (!windowsOpen) return WindowMode.Closed
    val degrees = listOf(leftAnteriorWindowDegree, rightAnteriorWindowDegree, leftRearWindowDegree, rightRearWindowDegree)
    val max = degrees.max()
    return if (max >= IovSignals.Window.DEGREE_OPEN && max < SLIT_MAX) WindowMode.Slit else WindowMode.Open
}

private const val SLIT_MAX = 0.3

private fun windowSummary(mode: WindowMode): String = when (mode) {
    WindowMode.Closed -> "四窗全关"
    WindowMode.Slit -> "车窗留缝"
    WindowMode.Open -> "车窗开着"
}

@Composable
private fun WindowCard(v: VehicleSnapshot, bleRke: Boolean, onCmd: (ControlCmd) -> Unit) {
    val c = ZoomTheme.colors
    val mode = v.windowMode()
    val options = listOf(
        Triple(WindowMode.Closed, ControlCmd.CloseWindow, ZoomIcons.Win),
        Triple(WindowMode.Slit, ControlCmd.WindowSlit, ZoomIcons.Air),
        Triple(WindowMode.Open, ControlCmd.OpenWindow, ZoomIcons.filled(ZoomIcons.Win)),
    )
    val warn = mode != WindowMode.Closed
    val idx = options.indexOfFirst { it.first == mode }
    val slide by animateFloatAsState(idx.toFloat(), spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow), label = "win")
    val indColor by animateColorAsState(if (warn) c.attn.copy(alpha = 0.22f) else c.card3, label = "ind")
    ZoomCard {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(ZoomTheme.dimens.rCtl))
                .background(c.card2)
                .padding(4.dp),
        ) {
            val gap = 4.dp
            val cell = (maxWidth - gap * 2) / 3
            Box(
                Modifier
                    .offset(x = (cell + gap) * slide)
                    .width(cell)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(ZoomTheme.dimens.rXs))
                    .background(indColor),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                options.forEach { (m, cmd, icon) ->
                    val level = cmd.confirmVia(bleRke)
                    SegmentOption(
                        label = m.label,
                        icon = icon,
                        caption = holdCaption(level).takeIf { m != mode },
                        selected = m == mode,
                        warn = warn,
                        hold = level != ConfirmLevel.Tap,
                        modifier = Modifier.width(cell),
                        // 已经是这个状态就不再发：车窗关着再点「全关」只会白等一轮回执。
                        onFire = { if (m != mode) onCmd(cmd) },
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ZoomIcon(ZoomIcons.Info, Modifier.size(13.dp), c.text3)
            Spacer(Modifier.width(6.dp))
            BasicText(
                if (bleRke) "留缝需长按；近车蓝牙时全开单击即可" else "留缝、全开需长按，防误触",
                style = ZoomType.caption.copy(color = c.text3),
            )
        }
    }
}

@Composable
private fun SegmentOption(
    label: String,
    icon: ImageVector,
    caption: String?,
    selected: Boolean,
    warn: Boolean,
    hold: Boolean,
    modifier: Modifier,
    onFire: () -> Unit,
) {
    val c = ZoomTheme.colors
    var holding by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        if (holding) 1f else 0f,
        androidx.compose.animation.core.tween(if (holding) HOLD_MS.toInt() else 90),
        label = "seghold",
    )
    val fg = when {
        selected && warn -> c.attn
        selected -> c.text
        else -> c.text2
    }
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(ZoomTheme.dimens.rXs))
            .zoomPress(
                holdMillis = if (hold) HOLD_MS else 0L,
                onHolding = { holding = it },
                onTap = { if (!hold) onFire() },
                onHold = if (hold) onFire else null,
            )
            .drawBehind {
                if (progress > 0f) drawRect(c.text.copy(alpha = 0.12f), size = size.copy(width = size.width * progress))
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ZoomIcon(icon, Modifier.size(20.dp), fg)
        Spacer(Modifier.height(3.dp))
        BasicText(label, style = ZoomType.footnote.copy(color = fg, fontWeight = FontWeight.SemiBold))
        if (caption != null) {
            BasicText(caption, style = ZoomType.caption.copy(color = c.text3, fontSize = ZoomType.caption.fontSize * 0.9f))
        }
    }
}

private fun holdCaption(level: ConfirmLevel): String? = when (level) {
    ConfirmLevel.Tap -> null
    ConfirmLevel.Hold -> "长按"
    ConfirmLevel.Pin -> "长按+PIN"
}

// ---------------------------------------------------------------- 遮阳帘 / 尾门

@Composable
private fun OpenCloseCard(
    title: String,
    icon: ImageVector,
    open: Boolean,
    warnWhenOpen: Boolean,
    openCmd: ControlCmd,
    closeCmd: ControlCmd,
    bleRke: Boolean,
    onCmd: (ControlCmd) -> Unit,
    modifier: Modifier,
) {
    val c = ZoomTheme.colors
    val cmd = if (open) closeCmd else openCmd
    val level = cmd.confirmVia(bleRke)
    val hold = level != ConfirmLevel.Tap
    val verb = if (open) "关闭" else "打开"
    ZoomCard(modifier, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconWell(icon, warn = open && warnWhenOpen, size = 38)
            Spacer(Modifier.width(10.dp))
            Column {
                BasicText(title, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                BasicText(if (open) "已打开" else "已关闭", style = ZoomType.footnote.copy(color = c.text2))
            }
        }
        Spacer(Modifier.height(14.dp))
        ZoomButton(
            text = if (hold) "长按$verb" else verb,
            holdText = "继续按住…",
            onClick = { onCmd(cmd) },
            style = ZoomButtonStyle.Secondary,
            small = true,
            holdMillis = if (hold) HOLD_MS else 0L,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------- 寻车

@Composable
private fun FindCard(onCmd: (ControlCmd) -> Unit) {
    ZoomCard(padding = PaddingValues(start = 10.dp, top = 14.dp, end = 10.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            FindButton("寻车", "闪灯 + 鸣笛", ZoomIcons.Find, Modifier.weight(1f)) { onCmd(ControlCmd.RemoteSearchCar) }
            FindButton("闪灯", "安静，夜里用", ZoomIcons.Flash, Modifier.weight(1f)) { onCmd(ControlCmd.FlashLight) }
            FindButton("鸣笛", "只响喇叭", ZoomIcons.Horn, Modifier.weight(1f)) { onCmd(ControlCmd.Whistle) }
        }
    }
}

@Composable
private fun FindButton(label: String, caption: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(56.dp)
                .zoomPress(onTap = onClick)
                .zoomSurface(c, 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            ZoomIcon(icon, Modifier.size(23.dp), c.text)
        }
        Spacer(Modifier.height(7.dp))
        BasicText(label, style = ZoomType.footnote.copy(color = c.text2, fontWeight = FontWeight.Medium))
        BasicText(caption, style = ZoomType.caption.copy(color = c.text3, textAlign = TextAlign.Center))
    }
}

// ---------------------------------------------------------------- 公共

@Composable
private fun IconWell(icon: ImageVector, warn: Boolean, size: Int) {
    val c = ZoomTheme.colors
    val bg by animateColorAsState(if (warn) c.attn.copy(alpha = 0.16f) else c.card2, label = "wellbg")
    val fg by animateColorAsState(if (warn) c.attn else c.text, label = "wellfg")
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size * 0.32f).dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(icon, Modifier.size((size / 2).dp), fg)
    }
}
