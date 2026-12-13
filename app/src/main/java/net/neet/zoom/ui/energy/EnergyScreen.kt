package net.neet.zoom.ui.energy

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.bt.ConnectorState
import net.neet.zoom.core.bt.PileState
import net.neet.zoom.core.designsystem.component.HoldButton
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomInput
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomPageHeader
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.ChargePlan
import net.neet.zoom.core.model.Trip
import net.neet.zoom.core.model.ValleyTemplates
import net.neet.zoom.core.model.VehicleHealth
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.estimate
import net.neet.zoom.core.model.km1
import net.neet.zoom.core.model.money
import net.neet.zoom.core.model.parseHm

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnergyScreen(
    vehicle: VehicleSnapshot,
    features: CarFeatures = CarFeatures.Empty,
    pile: PileState = PileState(),
    onTrips: () -> Unit,
    onReport: () -> Unit,
    onToggleChargeReserve: () -> Unit,
    onSaveChargeWindow: (startHm: String, stopHm: String, untilFull: Boolean) -> Unit,
    onToggleBatteryHeat: () -> Unit,
    onSaveHeatTime: (String) -> Unit,
    onUnlockGun: () -> Unit = {},
    plan: ChargePlan = ChargePlan(),
    onSavePlan: (ChargePlan) -> Unit = {},
    tripCount: Int = 0,
    tripKm: Double = 0.0,
    liveTrip: Trip? = null,
    onPilePin: (String) -> Unit = {},
    onPileRemember: () -> Unit = {},
    onPilePhone: (String) -> Unit = {},
    onPileAutoStart: () -> Unit = {},
    onPileScan: () -> Unit = {},
    onPileBind: (String) -> Unit = {},
    onPileToggle: () -> Unit = {},
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    var chargeEditor by remember { mutableStateOf(false) }
    var costEditor by remember { mutableStateOf(false) }
    val st = vehicle.chargeLabel
    val power = formatMetric(vehicle.chargePower, "kW")
    val remain = vehicle.remainChargeTime.ifBlank { "—" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding()) {
        item {
            ZoomPageHeader(
                "能量",
                if (vehicle.hasFuel) "$st · 综合 ${vehicle.totalRangeMile} km" else "$st · 续航 ${vehicle.remainedPowerMile} km",
            )
        }
        item {
            ZoomCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(126.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(126.dp)) {
                            val stroke = Stroke(11.dp.toPx(), cap = StrokeCap.Round)
                            drawCircle(c.card2, 53.dp.toPx(), style = stroke)
                            drawArc(
                                color = c.live,
                                startAngle = -90f,
                                sweepAngle = 360f * vehicle.socDsp / 100f,
                                useCenter = false,
                                style = stroke,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText("${vehicle.socDsp}%", style = ZoomType.title1.num().copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            BasicText(st, style = ZoomType.caption.copy(color = c.text2))
                        }
                    }
                    Spacer(Modifier.size(20.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Metric("充电功率", if (vehicle.charging) power else "—")
                        Metric("预计充满", if (vehicle.charging) remain else "—")
                        Column {
                            BasicText("充电枪", style = ZoomType.caption.copy(color = c.text2))
                            BasicText(if (vehicle.gunConnected) "已连接" else "未连接", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
                if (vehicle.hasFuel) {
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { Metric("纯电续航", "${vehicle.remainedPowerMile} km") }
                        Box(Modifier.weight(1f)) { Metric("燃油续航", "${vehicle.remainedOilMile} km") }
                        Box(Modifier.weight(1f)) { Metric("剩余油量", vehicle.fuelPercent?.let { "$it%" } ?: "—") }
                    }
                }
                // 车型支持 `#chargeLock` 开关时才显示；无参 cmd `unlockChargingGun`，只用于交流枪拔不出来的时候。
                if (features.chargeGunUnlock) {
                    Spacer(Modifier.height(14.dp))
                    // 这颗按钮的确认档位在 ControlCmd 里是 Hold，这儿原来是普通单击，
                    // 等于把策略绕过去了。解锁后充电枪谁都能拔，代价不是再点一下能收回来的。
                    if (vehicle.gunConnected) {
                        HoldButton("长按解锁慢充枪", onConfirm = onUnlockGun)
                    } else {
                        ZoomButton(
                            text = "慢充枪解锁",
                            onClick = {},
                            modifier = Modifier.fillMaxWidth(),
                            style = ZoomButtonStyle.Secondary,
                            enabled = false,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        if (vehicle.gunConnected) {
                            "交流枪拔不出来时用。解锁后请立即拔枪。"
                        } else {
                            "未插枪，无需解锁"
                        },
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            ZoomCard(padding = PaddingValues(16.dp, 12.dp, 16.dp, 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText("预约充电", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            "仅适用于交流充电，请确保充电枪连接正常及充电桩成功鉴权",
                            style = ZoomType.caption.copy(color = c.text3),
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    ZoomSwitch(vehicle.chargeReserveOn, onToggle = onToggleChargeReserve)
                }
                ZoomListRow(
                    "充电时间段",
                    divider = false,
                    trailing = {
                        TimeChip(
                            when {
                                !vehicle.chargeTasksSynced -> "未同步"
                                vehicle.chargeWindowText.isNotBlank() -> vehicle.chargeWindowText
                                else -> "未预约"
                            },
                        )
                    },
                    onClick = { chargeEditor = true },
                )
                Spacer(Modifier.height(2.dp))
                BasicText("谷电时段", style = ZoomType.caption.copy(color = c.text2))
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ValleyTemplates.forEach { t ->
                        val active = vehicle.chargeStartHm.take(5) == t.startHm &&
                            vehicle.chargeStopHm.take(5) == t.stopHm
                        Box(
                            Modifier
                                .zoomChip(c)
                                .clickable { onSaveChargeWindow(t.startHm, t.stopHm, false) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            BasicText(
                                t.label,
                                style = ZoomType.subhead.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                BasicText(
                    "各地峰谷时段不同，按当地实际选。点一下直接写进预约窗口。",
                    style = ZoomType.caption.copy(color = c.text3),
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            CostCard(
                plan = plan,
                socDsp = vehicle.socDsp,
                onEdit = { costEditor = true },
            )
        }
        item {
            Spacer(Modifier.height(12.dp))
            ZoomCard(padding = PaddingValues(16.dp, 12.dp, 16.dp, 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText("电池预热", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            "寒冷天气开启电池预热，延长续航",
                            style = ZoomType.caption.copy(color = c.text3),
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    ZoomSwitch(vehicle.batteryHeatOn, onToggle = onToggleBatteryHeat)
                }
                ZoomListRow(
                    "出发时刻",
                    divider = false,
                    trailing = { TimeChip(vehicle.batteryHeatHm.ifBlank { if (vehicle.batteryHeatSynced) "未设置" else "未同步" }) },
                    onClick = {
                        pickTime(context, vehicle.batteryHeatHm.ifBlank { "07:00" }, c.isDark, onSaveHeatTime)
                    },
                )
            }
        }
        item { ZoomSection("家充桩") }
        item {
            ZoomCard(padding = PaddingValues(16.dp, 12.dp, 16.dp, 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText("插枪自动启动充电", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            "插上充电枪后用蓝牙让充电桩开始供电，何时充电仍由上方的预约充电决定",
                            style = ZoomType.caption.copy(color = c.text3),
                        )
                    }
                    Spacer(Modifier.size(12.dp))
                    ZoomSwitch(pile.autoStart, onToggle = onPileAutoStart)
                }
                Spacer(Modifier.height(8.dp))
                ZoomListRow(
                    "充电桩",
                    "支持均悦充（JOYCHARGE）家用充电桩，点这里搜索并选择",
                    trailing = {
                        BasicText(
                            when {
                                pile.scanning -> "搜索中…"
                                pile.boundName.isNotBlank() -> pile.boundName
                                else -> "未绑定"
                            },
                            style = ZoomType.subhead.copy(color = c.text2),
                        )
                    },
                    onClick = onPileScan,
                )
                if (pile.boundAddress.isNotBlank()) {
                    ZoomListRow(
                        "充电桩状态",
                        divider = false,
                        showChevron = false,
                        trailing = {
                            BasicText(pile.connector.label, style = ZoomType.subhead.copy(color = c.text2))
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    ZoomButton(
                        text = when {
                            pile.busy -> "处理中…"
                            pile.connector == ConnectorState.CHARGING -> "停止充电"
                            else -> "启动充电"
                        },
                        onClick = onPileToggle,
                        modifier = Modifier.fillMaxWidth(),
                        style = ZoomButtonStyle.Secondary,
                        enabled = !pile.busy,
                    )
                }
                Spacer(Modifier.height(12.dp))
                ZoomInput(
                    pile.phone,
                    onPilePhone,
                    "均悦充账号手机号（可不填）",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Number,
                )
                Spacer(Modifier.height(8.dp))
                ZoomInput(
                    pile.pin,
                    onPilePin,
                    "配对 PIN（和充电桩配对过的不用填）",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Number,
                )
                ZoomListRow(
                    "记住 PIN",
                    trailing = { ZoomSwitch(pile.rememberPin, onToggle = onPileRemember) },
                    showChevron = false,
                    divider = false,
                )
                if (pile.status.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    BasicText(pile.status, style = ZoomType.subhead.copy(color = c.text2, lineHeight = 16.sp))
                }
                pile.devices.forEach { device ->
                    ZoomListRow(
                        device.name,
                        device.address + if (device.bonded) " · 已配对" else "",
                        ZoomIcons.Pile,
                        divider = false,
                        onClick = { onPileBind(device.address) },
                    )
                }
            }
        }
        item { ZoomSection("数据") }
        item {
            ZoomCard(padding = PaddingValues(12.dp)) {
                ZoomListRow(
                    "行程记录",
                    when {
                        liveTrip != null -> "进行中 ${liveTrip.km.km1()} km · 已记 $tripCount 段"
                        tripCount > 0 -> "$tripCount 段 · 共 ${tripKm.km1()} km"
                        else -> "还没有采样到行程"
                    },
                    ZoomIcons.Route,
                    divider = false,
                    onClick = onTrips,
                )
                ZoomListRow(
                    "用车月报",
                    if (tripCount > 0) "按月汇总里程与电耗" else "有行程后自动汇总",
                    ZoomIcons.Chart,
                    onClick = onReport,
                )
            }
        }
        if (vehicle.health.pack != null) {
            item { ZoomSection("电池状况") }
            item { PackCard(vehicle.health) }
        }
    }
    if (chargeEditor) {
        ChargeWindowDialog(
            startHm = vehicle.chargeStartHm.ifBlank { "00:00" },
            stopHm = vehicle.chargeStopHm.ifBlank { "08:00" },
            untilFull = vehicle.chargeUntilFull || vehicle.chargeStopHm.isBlank(),
            onDismiss = { chargeEditor = false },
            onSave = { start, stop, full ->
                chargeEditor = false
                onSaveChargeWindow(start, stop, full)
            },
        )
    }
    if (costEditor) {
        CostDialog(
            plan = plan,
            onDismiss = { costEditor = false },
            onSave = {
                costEditor = false
                onSavePlan(it)
            },
        )
    }
}

/**
 * 电池组读数，来自车况 `car/data`。
 *
 * `qy-cell-manage` 系列接口（快慢充占比、省钱减排、SOC 区间、电池诊断）
 * 在当前网关全部 404，所以这里不摆服务端统计，只贴车自己上报的量。
 */
@Composable
private fun PackCard(health: VehicleHealth) {
    val c = ZoomTheme.colors
    val p = health.pack ?: return
    ZoomCard(padding = PaddingValues(16.dp, 14.dp, 16.dp, 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("动力电池", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(4.dp))
                BasicText(health.summary, style = ZoomType.subhead.copy(color = if (health.allClear) c.text2 else c.alert))
            }
        }
        listOfNotNull(
            p.cellSpreadMv.takeIf { it >= 0 }?.let { "单体压差" to "$it mV" },
            p.tempSpread.takeIf { it >= 0 }?.let { "电芯温差" to "$it ℃（${p.tempMin}~${p.tempMax}）" },
            p.insulationKohm.takeIf { it > 0 }?.let { "绝缘电阻" to "$it kΩ" },
            p.totalVolt.takeIf { it > 0.0 }?.let { "总电压" to "$it V" },
            p.auxVolt.takeIf { it > 0.0 }?.let { "低压蓄电池" to "$it V" },
        ).forEach { (label, value) ->
            Spacer(Modifier.height(11.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(label, Modifier.weight(1f), style = ZoomType.subhead.copy(color = c.text2))
                BasicText(value, style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.Medium))
            }
        }
    }
}

/**
 * 估算而非账单：电价、容量都是用户自己填的，损耗按固定 8% 计。
 * 车况接口里没有电池容量，也没有电价，所以这张卡不填就只显示提示。
 */
@Composable
private fun CostCard(plan: ChargePlan, socDsp: Int, onEdit: () -> Unit) {
    val c = ZoomTheme.colors
    val est = plan.estimate(socDsp)
    ZoomCard(padding = PaddingValues(16.dp, 14.dp, 16.dp, 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("电费估算", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(4.dp))
                BasicText(
                    if (plan.ready) "按当前电量补满计算，含 8% 充电损耗" else "填一次电价和电池容量就能算",
                    style = ZoomType.caption.copy(color = c.text3),
                )
            }
        }
        if (est != null && plan.hasPrice) {
            Spacer(Modifier.height(14.dp))
            Row {
                Metric("补满需要", "${est.needKwh.money()} kWh")
                Spacer(Modifier.size(24.dp))
                if (plan.valleyPrice > 0) Metric("谷电", "¥${est.valleyCost.money()}")
                if (plan.flatPrice > 0) {
                    Spacer(Modifier.size(24.dp))
                    Metric("平段", "¥${est.flatCost.money()}")
                }
            }
            if (est.saved > 0) {
                Spacer(Modifier.height(10.dp))
                BasicText(
                    "错峰充电这一次省约 ¥${est.saved.money()}",
                    style = ZoomType.subhead.copy(color = c.ink, fontWeight = FontWeight.Medium),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        ZoomListRow(
            "电价与电池容量",
            divider = false,
            trailing = {
                TimeChip(
                    if (plan.ready) {
                        "${plan.batteryKwh.money()} kWh"
                    } else {
                        "未设置"
                    },
                )
            },
            onClick = onEdit,
        )
    }
}

@Composable
private fun CostDialog(plan: ChargePlan, onDismiss: () -> Unit, onSave: (ChargePlan) -> Unit) {
    val c = ZoomTheme.colors
    var valley by remember { mutableStateOf(if (plan.valleyPrice > 0) plan.valleyPrice.money() else "") }
    var flat by remember { mutableStateOf(if (plan.flatPrice > 0) plan.flatPrice.money() else "") }
    var kwh by remember { mutableStateOf(if (plan.batteryKwh > 0) plan.batteryKwh.money() else "") }
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("电价与电池容量", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "容量照车辆铭牌或说明书填。车况接口不返回容量，用续航反推误差太大，所以要手填一次。",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(14.dp))
        ZoomInput(valley, { valley = it }, "谷电电价 元/kWh", modifier = Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal)
        Spacer(Modifier.height(10.dp))
        ZoomInput(flat, { flat = it }, "平段电价 元/kWh", modifier = Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal)
        Spacer(Modifier.height(10.dp))
        ZoomInput(kwh, { kwh = it }, "电池容量 kWh", modifier = Modifier.fillMaxWidth(), keyboardType = KeyboardType.Decimal)
        Spacer(Modifier.height(14.dp))
        ZoomButton(
            "保存",
            onClick = {
                onSave(
                    ChargePlan(
                        valleyPrice = valley.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                        flatPrice = flat.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                        batteryKwh = kwh.toDoubleOrNull()?.coerceIn(0.0, 200.0) ?: 0.0,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ChargeWindowDialog(
    startHm: String,
    stopHm: String,
    untilFull: Boolean,
    onDismiss: () -> Unit,
    onSave: (startHm: String, stopHm: String, untilFull: Boolean) -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    var start by remember { mutableStateOf(startHm) }
    var stop by remember { mutableStateOf(stopHm.ifBlank { "08:00" }) }
    var full by remember { mutableStateOf(untilFull) }
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("充电时间段", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText("不设结束时刻则一直充到满电", style = ZoomType.caption.copy(color = c.text3))
        Spacer(Modifier.height(14.dp))
        ZoomListRow(
            "开始",
            divider = false,
            trailing = { TimeChip(start) },
            onClick = { pickTime(context, start, c.isDark) { start = it } },
        )
        ZoomListRow(
            "结束",
            subtitle = if (full) "已改为充满为止" else null,
            trailing = { TimeChip(if (full) "充满为止" else stop) },
            onClick = {
                if (!full) pickTime(context, stop, c.isDark) { stop = it }
            },
        )
        ZoomListRow(
            "充满为止",
            "不设结束时刻，充到 100% 停止",
            trailing = { ZoomSwitch(full) { full = !full } },
            showChevron = false,
            divider = false,
        )
        Spacer(Modifier.height(12.dp))
        ZoomButton("应用到车辆", onClick = { onSave(start, stop, full) }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TimeChip(text: String) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .clip(RoundedCornerShape(ZoomTheme.dimens.rXs))
            .background(c.card2)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        BasicText(text, style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.Medium))
    }
}

/** Activity 主题固定深色，light 模式下得显式给系统时间选择器换个亮色 dialog 主题。 */
private fun pickTime(context: Context, hm: String, dark: Boolean, onPicked: (String) -> Unit) {
    val (h, m) = parseHm(hm)
    val theme = if (dark) {
        android.R.style.Theme_Material_Dialog_Alert
    } else {
        android.R.style.Theme_Material_Light_Dialog_Alert
    }
    TimePickerDialog(context, theme, { _, hour, minute ->
        onPicked("%02d:%02d".format(hour, minute))
    }, h, m, true).show()
}

private fun formatMetric(raw: String, unit: String): String {
    val t = raw.trim()
    if (t.isBlank() || t == "0" || t == "0.0") return "—"
    return if (t.contains(unit, ignoreCase = true)) t else "$t $unit"
}

@Composable
private fun Metric(k: String, v: String) {
    val c = ZoomTheme.colors
    Column {
        BasicText(k, style = ZoomType.caption.copy(color = c.text2))
        BasicText(v, style = ZoomType.headline.copy(color = c.text))
    }
}
