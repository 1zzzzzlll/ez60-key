package net.neet.zoom.ui.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.HudStage
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.VehicleHealth
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.ui.SheetContent
import net.neet.zoom.ui.ToastItem
import net.neet.zoom.ui.ToastKind
import net.neet.zoom.ui.paint.PaintGrid

/**
 * 控车进度胶囊：唤醒 → 鉴权 → 下发 → 回执 四段。
 *
 * 贴在标签栏上方，手指就在那附近；没有标签栏的二级页贴底。
 */
@Composable
fun HudHost(hud: HudState, aboveTabs: Boolean, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCard)
    val loop = rememberInfiniteTransition(label = "hud")
    val spin by loop.animateFloat(
        0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart), label = "spin",
    )
    val pulse by loop.animateFloat(
        1f, 0.35f, infiniteRepeatable(tween(450, easing = ZoomEase), RepeatMode.Reverse), label = "pulse",
    )
    AnimatedVisibility(
        visible = hud.visible,
        modifier = modifier,
        enter = fadeIn(tween(250)) + slideInVertically(tween(380, easing = ZoomEase)) { it / 2 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(240, easing = ZoomEase)) { it / 2 },
    ) {
        val fg = c.onInverse
        val fg2 = c.onInverse2
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = if (aboveTabs) 88.dp else 16.dp)
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = Color(0x59000000), spotColor = Color(0x66000000))
                .clip(shape)
                .background(c.inverse)
                .then(if (c.isDark) Modifier.border(1.dp, c.inverseLine, shape) else Modifier)
                .padding(start = 14.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                hud.failed -> c.alert
                                hud.done -> c.positive
                                else -> c.inverseLine
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        hud.failed -> ZoomIcon(ZoomIcons.Close, Modifier.size(18.dp), c.onAlert)
                        hud.done -> ZoomIcon(ZoomIcons.Check, Modifier.size(18.dp), c.onPositive)
                        else -> Canvas(
                            Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = spin },
                        ) {
                            val w = 2.dp.toPx()
                            val inset = w / 2
                            val arc = Size(size.width - w, size.height - w)
                            val tl = Offset(inset, inset)
                            val stroke = Stroke(w)
                            drawArc(fg.copy(alpha = 0.18f), 0f, 360f, false, tl, arc, style = stroke)
                            drawArc(fg, -90f, 90f, false, tl, arc, style = stroke)
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(hud.title, style = ZoomType.body.copy(color = fg, fontWeight = FontWeight.SemiBold))
                    if (hud.subtitle.isNotEmpty()) {
                        BasicText(hud.subtitle, style = ZoomType.subhead.copy(color = fg2))
                    }
                }
                if (hud.running) {
                    BasicText(
                        "${hud.stage.ordinal + 1}/${HudStage.entries.size}",
                        Modifier.align(Alignment.Top).padding(top = 3.dp),
                        style = ZoomType.caption.num().copy(color = fg2),
                    )
                }
            }
            val idx = hud.stage.ordinal
            Row(
                Modifier.padding(start = 46.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                repeat(HudStage.entries.size) { i ->
                    val color = when {
                        hud.done -> c.positive
                        i < idx -> fg
                        i == idx && hud.failed -> c.alert
                        i == idx -> fg.copy(alpha = 0.5f * pulse)
                        else -> fg.copy(alpha = 0.14f)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                }
            }
        }
    }
}

@Composable
fun ToastHost(items: List<ToastItem>) {
    if (items.isEmpty()) return
    val c = ZoomTheme.colors
    val shape = CircleShape
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            items.forEach { t ->
                var shown by remember(t.id) { mutableStateOf(false) }
                LaunchedEffect(t.id) { shown = true }
                AnimatedVisibility(
                    visible = shown,
                    enter = fadeIn(tween(250, easing = ZoomEase)) +
                        slideInVertically(tween(350, easing = ZoomEase)) { -it / 2 },
                    exit = fadeOut(tween(160, easing = ZoomEase)),
                ) {
                    val (icon, tint) = when (t.kind) {
                        ToastKind.Ok -> ZoomIcons.Check to c.positive
                        ToastKind.Fail -> ZoomIcons.Close to c.alert
                        ToastKind.Info -> ZoomIcons.Info to c.onInverse2
                    }
                    Row(
                        Modifier
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                            .shadow(14.dp, shape, ambientColor = Color(0x4D000000), spotColor = Color(0x59000000))
                            .clip(shape)
                            .background(c.inverse)
                            .then(if (c.isDark) Modifier.border(1.dp, c.inverseLine, shape) else Modifier)
                            .padding(start = 12.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ZoomIcon(icon, Modifier.size(18.dp), tint)
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            t.message,
                            style = ZoomType.subhead.copy(color = c.onInverse, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PinPad(
    title: String,
    sub: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    onResend: (() -> Unit)? = null,
) {
    val c = ZoomTheme.colors
    var pin by remember { mutableStateOf("") }
    ZoomBottomSheet(onDismiss = onDismiss) {
            BasicText(title, style = ZoomType.headline.copy(color = c.text))
            Spacer(Modifier.height(4.dp))
            BasicText(sub, style = ZoomType.subhead.copy(color = c.text2))
            if (onResend != null) {
                Spacer(Modifier.height(10.dp))
                ZoomButton("重新发送验证码", onResend, Modifier.fillMaxWidth(), ZoomButtonStyle.Secondary)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center) {
                repeat(6) { i ->
                    Box(
                        Modifier
                            .padding(horizontal = 6.dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (i < pin.length) c.live else c.card3),
                    )
                }
            }
            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
            keys.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    row.forEach { k ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(ZoomTheme.dimens.rMd))
                                .background(if (k.isEmpty()) Color.Transparent else c.card2)
                                .clickable(enabled = k.isNotEmpty()) {
                                    if (k == "⌫") pin = pin.dropLast(1)
                                    else if (pin.length < 6) {
                                        pin += k
                                        if (pin.length == 6) onConfirm(pin)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(k, style = ZoomType.title2.copy(color = c.text))
                        }
                    }
                }
                Spacer(Modifier.height(9.dp))
            }
    }
}

@Composable
fun ZoomSheet(
    content: SheetContent,
    vehicle: VehicleSnapshot,
    paint: PaintId,
    onDismiss: () -> Unit,
    onPaint: (PaintId) -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomBottomSheet(onDismiss = onDismiss) {
            when (content) {
                SheetContent.Health -> HealthSheet(vehicle.health)
                SheetContent.Paint -> {
                    BasicText("车漆主题", style = ZoomType.headline.copy(color = c.text))
                    Spacer(Modifier.height(4.dp))
                    BasicText(net.neet.zoom.ui.paint.paintThemeNote(paint), style = ZoomType.subhead.copy(color = c.text2))
                    Spacer(Modifier.height(16.dp))
                    PaintGrid(paint, onPaint)
                }
            }
    }
}

@Composable
private fun HealthSheet(h: VehicleHealth) {
    val c = ZoomTheme.colors
    BasicText("车辆健康", style = ZoomType.headline.copy(color = c.text))
    if (!h.synced) {
        Spacer(Modifier.height(4.dp))
        BasicText("下拉同步车况后显示", style = ZoomType.subhead.copy(color = c.text2))
        return
    }

    Spacer(Modifier.height(14.dp))
    BasicText(
        h.summary,
        style = ZoomType.title2.copy(
            color = if (h.allClear) c.text else c.alert,
        ),
    )
    Spacer(Modifier.height(2.dp))
    BasicText("综合报警等级 ${h.alarmLevelText}", style = ZoomType.subhead.copy(color = c.text3))

    val bad = h.abnormalAlarms
    HealthGroup(if (bad.isEmpty()) "报警位 · ${h.alarms.size} 项全部正常" else "报警位") {
        bad.forEach { HealthRow(it.label, it.text, alert = true) }
    }

    if (h.faults.isNotEmpty()) {
        HealthGroup("故障码") {
            h.faults.forEach { f ->
                HealthRow(f.label, f.text, alert = f.abnormal)
                if (f.codes.isNotBlank()) {
                    BasicText(f.codes, style = ZoomType.caption.copy(color = c.alert))
                }
            }
        }
    }

    if (h.tyres.isNotEmpty()) {
        HealthGroup("胎压") {
            h.tyres.forEach { t -> HealthRow(t.label, t.text, alert = t.warning) }
        }
    }

    h.pack?.let { p ->
        HealthGroup("动力电池组") {
            if (p.cellSpreadMv >= 0) {
                HealthRow("单体压差", "${p.cellSpreadMv} mV")
                HealthRow("单体电压", "${p.cellMinVolt} ~ ${p.cellMaxVolt} V")
            }
            if (p.tempSpread >= 0) {
                HealthRow("电芯温度", "${p.tempMin} ~ ${p.tempMax} ℃（差 ${p.tempSpread}℃）")
            }
            if (p.insulationKohm > 0) HealthRow("绝缘电阻", "${p.insulationKohm} kΩ")
            if (p.totalVolt > 0.0) HealthRow("总电压", "${p.totalVolt} V")
            HealthRow("总电流", "${p.totalCurrent} A")
            if (p.auxVolt > 0.0) HealthRow("低压蓄电池", "${p.auxVolt} V")
        }
    }

    h.engine?.let { e ->
        HealthGroup("增程器") {
            HealthRow("运行状态", if (e.running) "运行中" else "已停机")
            if (e.rpm > 0) HealthRow("转速", "${e.rpm} rpm")
            if (e.runMileageKm > 0) HealthRow("累计运行里程", "${e.runMileageKm} km")
            e.waterTempC?.let { HealthRow("冷却液水温", "${formatCompact(it)} ℃") }
            if (e.fuelPer100Km > 0.0) HealthRow("综合油耗", "${formatCompact(e.fuelPer100Km)} L/100km")
        }
    }

    if (h.maintainKm > 0 || h.maintainDays > 0) {
        HealthGroup("保养") {
            if (h.maintainKm > 0) HealthRow("剩余里程", "${h.maintainKm} km")
            if (h.maintainDays > 0) HealthRow("剩余天数", "${h.maintainDays} 天")
        }
    }
}

@Composable
private fun HealthGroup(title: String, body: @Composable () -> Unit) {
    val c = ZoomTheme.colors
    Spacer(Modifier.height(18.dp))
    BasicText(title, style = ZoomType.subhead.copy(color = c.text3, fontWeight = FontWeight.SemiBold))
    body()
}

@Composable
private fun HealthRow(label: String, value: String, alert: Boolean = false) {
    val c = ZoomTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, Modifier.weight(1f), style = ZoomType.body.copy(color = c.text))
        BasicText(
            value,
            style = ZoomType.subhead.copy(
                color = if (alert) c.alert else c.text2,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

private fun formatCompact(v: Double): String =
    "%.1f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')
