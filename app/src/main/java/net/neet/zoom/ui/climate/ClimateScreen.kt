package net.neet.zoom.ui.climate

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.neet.zoom.core.designsystem.component.HoldButton
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSegment
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.ZoomTile
import net.neet.zoom.core.designsystem.component.ZoomTileRow
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.EveryDay
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.WorkDays
import net.neet.zoom.core.model.parseHm
import net.neet.zoom.core.model.reserveAirArgs
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.core.model.weeksLabel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 座椅指令每次只携带被修改的那一侧，加热和通风共用 `lfSeatStatus` / `rfSeatStatus`，靠 cmd 区分。
 */
@Composable
private fun SeatRow(
    label: String,
    level: Int,
    cmd: ControlCmd,
    key: String,
    onCmd: (ControlCmd, Map<String, String>) -> Unit,
) {
    val c = ZoomTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            label,
            Modifier.weight(1f),
            style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        ZoomSegment(listOf("关", "1", "2", "3"), level, Modifier.weight(1f)) { i ->
            onCmd(cmd, mapOf(key to i.toString()))
        }
    }
}

@Composable
fun ClimateScreen(
    vehicle: VehicleSnapshot,
    onBack: () -> Unit,
    syncedTemp: Int = vehicle.resolvedAirTemp(),
    onTempChange: (Int) -> Unit = {},
    onCmd: (ControlCmd, Map<String, String>) -> Unit,
) {
    val c = ZoomTheme.colors
    val on = vehicle.airOn
    val remote = syncedTemp.toFloat()
    var temp by remember { mutableFloatStateOf(remote) }
    var touched by remember { mutableStateOf(false) }
    var planEditor by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var sendJob by remember { mutableStateOf<Job?>(null) }
    val onCmdState = rememberUpdatedState(onCmd)
    val onState = rememberUpdatedState(on)
    val remoteState = rememberUpdatedState(remote)
    val onTempChangeState = rememberUpdatedState(onTempChange)

    LaunchedEffect(remote) {
        if (!touched || abs(remote - temp) < 0.5f) {
            temp = remote
            touched = false
        }
    }

    fun args(v: Float = temp) = mapOf("temperature" to formatAirTemp(v))

    fun sendLater(waitMs: Long) {
        if (!onState.value) return
        sendJob?.cancel()
        sendJob = scope.launch {
            if (waitMs > 0) delay(waitMs)
            onCmdState.value(ControlCmd.OpenAir, args())
        }
    }

    fun sendTemp(v: Float, waitMs: Long) {
        touched = true
        temp = v
        onTempChangeState.value(snapAirTemp(v).roundToInt())
        if (abs(v - remoteState.value) < 0.5f) return
        sendLater(waitMs)
    }

    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("空调", onBack) {
            ZoomPill("车内 ${vehicle.vehicleTemperature.ifBlank { "—" }}°")
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item {
                ZoomCard {
                    TempControl(
                        value = temp,
                        onValueChange = {
                            touched = true
                            temp = it
                            onTempChangeState.value(snapAirTemp(it).roundToInt())
                        },
                        onCommit = { v -> sendTemp(v, waitMs = 0) },
                        onStepCommit = { v -> sendTemp(v, waitMs = 1000) },
                        caption = if (on) "运行中 · 松手后下发" else "先调温，再开启",
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        ZoomPill(
                            if (on) "调温停 1 秒自动下发" else "将开到 ${formatAirTemp(temp)}°",
                            if (on) PillKind.Accent else PillKind.Neutral,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    // 开空调不再要长按：开错了点一下就关，而调好温度还要按住 0.8 秒才生效，
                    // 是这一页最别扭的地方。
                    if (on) {
                        ZoomButton("关闭空调", { onCmd(ControlCmd.CloseAir, emptyMap()) }, Modifier.fillMaxWidth(), icon = ZoomIcons.Power)
                    } else {
                        ZoomButton(
                            "开启空调",
                            {
                                sendJob?.cancel()
                                onCmd(ControlCmd.OpenAir, args())
                            },
                            Modifier.fillMaxWidth(),
                            icon = ZoomIcons.Power,
                        )
                    }
                }
            }
            item { ZoomSection("快速除霜 / 净化") }
            item {
                ZoomTileRow {
                    ZoomTile(
                        "前除霜",
                        ZoomIcons.Defrost,
                        Modifier.weight(1f),
                        on = vehicle.frontDefrostOn,
                        onClick = {
                            sendJob?.cancel()
                            onCmd(
                                ControlCmd.OpenAir,
                                mapOf("frontDefrostStatus" to if (vehicle.frontDefrostOn) "1" else "2"),
                            )
                        },
                    )
                    ZoomTile(
                        "后除霜",
                        ZoomIcons.RearDefrost,
                        Modifier.weight(1f),
                        on = vehicle.rearDefrostOn,
                        onClick = {
                            sendJob?.cancel()
                            onCmd(
                                ControlCmd.RearDefrostCtl,
                                mapOf("openOrClose" to if (vehicle.rearDefrostOn) "0" else "1"),
                            )
                        },
                    )
                    ZoomTile(
                        "净化",
                        ZoomIcons.Air,
                        Modifier.weight(1f),
                        on = vehicle.purifierOn,
                        onClick = {
                            sendJob?.cancel()
                            onCmd(
                                ControlCmd.OpenClosePurifier,
                                mapOf("airPurifierStatus" to if (vehicle.purifierOn) "1" else "0"),
                            )
                        },
                    )
                }
            }
            item { ZoomSection("座椅与方向盘") }
            item {
                ZoomCard {
                    SeatRow("主驾加热", vehicle.lfSeatUi, ControlCmd.SeatHeating, "lfSeatStatus", onCmd)
                    Spacer(Modifier.height(12.dp))
                    SeatRow("主驾通风", vehicle.lfSeatVentUi, ControlCmd.SeatVentilation, "lfSeatStatus", onCmd)
                    Spacer(Modifier.height(12.dp))
                    SeatRow("副驾加热", vehicle.rfSeatUi, ControlCmd.SeatHeating, "rfSeatStatus", onCmd)
                    Spacer(Modifier.height(12.dp))
                    SeatRow("副驾通风", vehicle.rfSeatVentUi, ControlCmd.SeatVentilation, "rfSeatStatus", onCmd)
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        "同一座椅加热与通风互斥，开一个另一个自动关",
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText("方向盘加热", Modifier.weight(1f), style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        ZoomSwitch(vehicle.wheelHeat == 1) {
                            onCmd(
                                ControlCmd.SteeringWheelHeating,
                                mapOf("steeringWheelHeating" to if (vehicle.wheelHeat == 1) "1" else "0"),
                            )
                        }
                    }
                }
            }
            item { ZoomSection("预约") }
            item {
                ZoomCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable { planEditor = true },
                        ) {
                            BasicText("预约空调", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            BasicText(
                                when {
                                    !vehicle.acPlanSynced -> "任务未同步，点这里设置"
                                    vehicle.acPlanText.isBlank() -> "未预约，点这里设置"
                                    vehicle.acPlan == 1 -> vehicle.acPlanText
                                    else -> "${vehicle.acPlanText} · 已停用"
                                },
                                style = ZoomType.caption.copy(color = c.text2),
                            )
                        }
                        ZoomSwitch(vehicle.acPlan == 1) {
                            if (vehicle.acPlanHm.isBlank()) {
                                planEditor = true
                            } else {
                                onCmd(
                                    if (vehicle.acPlan == 1) {
                                        ControlCmd.CancelReserveCycleOpenAir
                                    } else {
                                        ControlCmd.ReserveCycleOpenAir
                                    },
                                    vehicle.reserveAirArgs(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (planEditor) {
        AirPlanDialog(
            hm = vehicle.acPlanHm.ifBlank { "07:00" },
            temp = vehicle.acPlanTemp.ifBlank { "24" },
            weeks = vehicle.acPlanWeeks.ifBlank { EveryDay },
            onDismiss = { planEditor = false },
            onSave = { hm, temp, weeks ->
                planEditor = false
                onCmd(ControlCmd.ReserveCycleOpenAir, vehicle.reserveAirArgs(hm, temp, weeks))
            },
        )
    }
}

/**
 * 预约空调编辑弹窗：时刻 + 温度 + 重复三项。
 * 重复周期提供「每天 / 工作日 / 一次」三档。
 */
@Composable
private fun AirPlanDialog(
    hm: String,
    temp: String,
    weeks: String,
    onDismiss: () -> Unit,
    onSave: (hm: String, temp: String, weeks: String) -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    var time by remember { mutableStateOf(hm) }
    var t by remember { mutableFloatStateOf(parseAirTemp(temp)) }
    var w by remember { mutableStateOf(weeks) }
    val options = listOf(EveryDay, WorkDays, "")
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("预约空调", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "到点自动开空调到设定温度",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(14.dp))
        ZoomListRow(
            "时刻",
            divider = false,
            trailing = { TimeChip(time) },
            onClick = { pickPlanTime(context, time, c.isDark) { time = it } },
        )
        ZoomListRow(
            "温度",
            trailing = { TimeChip("${formatAirTemp(t)}°") },
            showChevron = false,
            onClick = { t = snapAirTemp(if (t >= AirTempMax) AirTempMin else t + 1f) },
        )
        Spacer(Modifier.height(10.dp))
        BasicText("重复", style = ZoomType.subhead.copy(color = c.text2))
        Spacer(Modifier.height(8.dp))
        ZoomSegment(
            options.map(::weeksLabel),
            options.indexOf(w).coerceAtLeast(0),
            Modifier.fillMaxWidth(),
        ) { i -> w = options[i] }
        Spacer(Modifier.height(14.dp))
        ZoomButton("应用到车辆", onClick = { onSave(time, formatAirTemp(t), w) }, modifier = Modifier.fillMaxWidth())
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

private fun pickPlanTime(context: Context, hm: String, dark: Boolean, onPicked: (String) -> Unit) {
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
