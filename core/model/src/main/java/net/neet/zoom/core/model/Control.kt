package net.neet.zoom.core.model

/**
 * 需要多重的确认动作。这里记的是**远程下发**时的要求，近场会降级，见 [confirmVia]。
 *
 * 判据是「远程点错了要付多大代价」，不是「这个指令听起来重不重要」。
 * 「远程」这个前提是关键：人不在车边，误触之后既看不见也来不及补救，
 * 车窗就那么开着淋一夜雨，尾门就那么敞着。
 *
 * - [Tap] 单击。点错了再点一下就能回到原样，或者本身无害。解锁属于这一档——
 *   它是最高频的操作，而且点错了再点一次锁车就好。为了防误触让人长按 0.8 秒，
 *   代价远大于收益。
 * - [Hold] 长按。留给**会把车厢暴露给外面**的指令：开车窗、车窗留缝、开尾门，
 *   再加上远程启动和慢充枪解锁。遮阳帘是车内的，不暴露车厢，所以还是 [Tap]；
 *   本车是固定天幕加电动遮阳帘，[ControlCmd.OpenDormer] / [ControlCmd.CloseDormer] 开合的是遮阳帘。
 * - [Pin] 要控车 PIN。
 */
enum class ConfirmLevel { Tap, Hold, Pin }

/**
 * 这条指令在当前通道下真正需要的确认动作。
 *
 * [ConfirmLevel.Hold] 防的是**远程**误触。而蓝牙 RKE 是近场通道：能连上就说明人就在车边，
 * 点错了当场看得见、再点一下就收回。这种时候那 0.8 秒纯粹是在惩罚每天都要做的动作，
 * 所以走蓝牙时降到 [ConfirmLevel.Tap]。
 *
 * [ConfirmLevel.Pin] 不降级：它防的不是手抖，是「别人拿着我的手机」，
 * 站在车边这个前提一点也没削弱这种风险。
 *
 * [bleReady] 只表示蓝牙通道整体可用（已鉴权、离线额度没耗尽）。
 * 具体指令有没有 RKE 码由 [ControlCmd.ble] 决定——空调、哨兵这些压根没有蓝牙通道，
 * 无论站得多近都得走云端。
 */
fun ControlCmd.confirmVia(bleReady: Boolean): ConfirmLevel =
    if (bleReady && ble != null && level == ConfirmLevel.Hold) ConfirmLevel.Tap else level

/**
 * 云端 cmd 与 BLE RKE 字符串不是同一套。
 * 队列只认云端 cmd；Strategy 再映射到 BLE。
 */
enum class ControlCmd(
    val cloud: String,
    val label: String,
    val level: ConfirmLevel,
    val ble: String? = null,
) {
    LockDoor("LockDoor", "锁车", ConfirmLevel.Tap, "lockCar"),
    UnLockDoor("UnLockDoor", "解锁", ConfirmLevel.Tap, "unlockCar"),
    CloseWindow("CloseWindow", "关车窗", ConfirmLevel.Tap, "raiseWindow"),
    OpenWindow("OpenWindow", "开车窗", ConfirmLevel.Hold, "downWindow"),
    WindowSlit("WindowSlit", "车窗留缝", ConfirmLevel.Hold, null),
    CloseDormer("CloseDormer", "关遮阳帘", ConfirmLevel.Tap, null),

    /**
     * 遮阳帘「开」发官方的 `OpenDormer`。别换成 `SkyWindowLiftUp`：那条在官方指令表里是
     * 「天窗翘起」，本车没有能掀起的天窗，网关照收，车端却一直不执行，最后超时。
     */
    OpenDormer("OpenDormer", "开遮阳帘", ConfirmLevel.Tap, null),
    CloseTrunk("CloseTrunk", "关尾门", ConfirmLevel.Tap, "closeTrunk"),
    OpenTrunk("OpenTrunk", "开尾门", ConfirmLevel.Hold, "openTrunk"),
    RemoteSearchCar("RemoteSearchCar", "寻车", ConfirmLevel.Tap, "searchCar"),
    FlashLight("FlashLight", "闪灯", ConfirmLevel.Tap, null),
    Whistle("Whistle", "鸣笛", ConfirmLevel.Tap, null),
    OpenAir("OpenAir", "开空调", ConfirmLevel.Tap, null),
    CloseAir("CloseAir", "关空调", ConfirmLevel.Tap, null),
    RearDefrostCtl("RearDefrostCtl", "后除霜", ConfirmLevel.Tap, null),
    OpenClosePurifier("OpenClosePurifier", "空气净化", ConfirmLevel.Tap, null),
    ReserveCycleOpenAir("ReserveCycleOpenAir", "预约空调", ConfirmLevel.Tap, null),
    CancelReserveCycleOpenAir("CancelReserveCycleOpenAir", "取消预约空调", ConfirmLevel.Tap, null),
    SeatHeating("SeatHeating", "座椅加热", ConfirmLevel.Tap, null),
    SeatVentilation("SeatVentilation", "座椅通风", ConfirmLevel.Tap, null),
    SteeringWheelHeating("SteeringWheelHeating", "方向盘加热", ConfirmLevel.Tap, null),
    UnlockKeyDriving("unlockKeyDriving", "无钥匙驾驶", ConfirmLevel.Pin, null),
    SetSentryMode("setSentryMode", "哨兵模式", ConfirmLevel.Tap, null),
    SetChargeSoc("SetChargeSoc", "充电上限", ConfirmLevel.Tap, null),
    ReserveCharge("ReserveCharge", "预约充电", ConfirmLevel.Tap, null),
    CancelReserve("CancelReserve", "取消预约充电", ConfirmLevel.Tap, null),
    ReservationBatteryHeating("ReservationBatteryHeating", "电池预热", ConfirmLevel.Tap, null),
    CancelReserveBatteryHeating("CancelReserveBatteryHeating", "取消电池预热", ConfirmLevel.Tap, null),
    StartEngine("startEngine", "远程启动", ConfirmLevel.Hold, "startEngine"),
    StopEngine("stopEngine", "远程熄火", ConfirmLevel.Tap, "stopEngine"),

    /**
     * 预唤醒：cmd 是 `remotePreWakeCtl`，走同一条 v4 execute，开关 `#RemoteWakeUpCommand`。
     */
    RemotePreWake("remotePreWakeCtl", "预唤醒", ConfirmLevel.Tap, null),

    /** 主动上传车况，无参数，等回执后再拉 `car/data`。 */
    UpCarCondition("UpCarCondition", "刷新车况", ConfirmLevel.Tap, null),

    /** 慢充枪解锁，无参数，开关 `#chargeLock`。成功提示「交流充电枪已解锁」。 */
    UnlockChargingGun("unlockChargingGun", "慢充枪解锁", ConfirmLevel.Hold, null),
}

data class ControlRequest(
    val cmd: ControlCmd,
    val args: Map<String, String> = emptyMap(),
    val pin: String? = null,
)

/**
 * 温度拆成 temperature + airTempSupplement（`5` 表示 .5），
 * 但本车下发 `airTempSupplement=5` 时车端会直接按下一整度执行，所以只发整度、supplement 恒为 `0`。
 * 车况 JSON 里温度是浮点，原样当 form 发出去 TBox 会回「系统错误」。
 *
 * 本车远控空调只能 AUTO：不要下发 `windPower` / `airModel`。
 * 前除霜是另一条 `OpenAir`，只带 `frontDefrostStatus`，不要再塞温度。
 */
fun VehicleSnapshot.openAirArgs(extra: Map<String, String> = emptyMap()): Map<String, String> {
    if (!extra["frontDefrostStatus"].isNullOrBlank()) {
        return mapOf("frontDefrostStatus" to extra.getValue("frontDefrostStatus"))
    }
    val (temp, supplement) = splitAirTemperature(
        extra["temperature"]?.takeIf { it.isNotBlank() } ?: resolvedAirTemp().toString(),
    )
    val out = extra.toMutableMap()
    out["temperature"] = temp
    out["airTempSupplement"] = supplement
    out.remove("windPower")
    out.remove("airModel")
    return out
}

private fun seatArg(p: Map<String, String>, official: String, short: String): Int? =
    (p[official] ?: p[short])?.toIntOrNull()

/**
 * 解析车辆/空调有效温度（18..32），对车端无效占位值（如 `0`、`63.5`、`255` 等超界数值）返回 null，
 * 并兼容 150..350 范围的 ×10 整数编码（如 `230` -> 23、`245` -> 25）。
 */
fun parseValidAirTemperature(raw: String): Int? {
    val t = raw.trim().trimEnd('°').trim()
    if (t.isBlank()) return null
    if (t.equals("LO", true)) return 18
    if (t.equals("HI", true)) return 32
    val clean = buildString {
        var dotSeen = false
        for (i in t.indices) {
            val ch = t[i]
            when {
                ch.isDigit() -> append(ch)
                ch == '.' && !dotSeen -> {
                    dotSeen = true
                    append(ch)
                }
                ch == '-' && isEmpty() -> append(ch)
            }
        }
    }
    var n = clean.toDoubleOrNull() ?: return null
    if (n == 254.0 || n == 255.0) return null
    if (n in 150.0..350.0) n /= 10.0
    if (n < 14.0 || n > 36.0) return null
    return Math.round(n).toInt().coerceIn(18, 32)
}

/** 只回整度 + `0`。车况可能回 `LO` / `HI` / 带小数 / 无效占位值，无效或缺失回落 `24`。 */
fun splitAirTemperature(raw: String): Pair<String, String> =
    (parseValidAirTemperature(raw) ?: 24).toString() to "0"

/**
 * 综合计算首页与空调页共用初始/同步温度：
 * - 空调运行中优先使用有效设定温度，无效时回落车内温度与 24°；
 * - 空调未开启时若服务端设定为无效值或默认 32° 占位，优先同步车内/外部环境温度。
 */
fun VehicleSnapshot.resolvedAirTemp(): Int {
    val set = parseValidAirTemperature(airConditioningSetTemperature)
    val cabin = parseValidAirTemperature(vehicleTemperature)
    return if (airOn) {
        set ?: cabin ?: 24
    } else {
        when {
            set != null && set < 32 -> set
            cabin != null -> cabin
            else -> 24
        }
    }
}

fun VehicleSnapshot.withWindowsClosed(): VehicleSnapshot = copy(
    diverWindow = IovSignals.Window.CLOSE,
    passengerWindow = IovSignals.Window.CLOSE,
    leftRearWindow = IovSignals.Window.CLOSE,
    rightRearWindow = IovSignals.Window.CLOSE,
    leftAnteriorWindowDegree = 0.0,
    rightAnteriorWindowDegree = 0.0,
    leftRearWindowDegree = 0.0,
    rightRearWindowDegree = 0.0,
)

fun VehicleSnapshot.withWindowsOpen(): VehicleSnapshot = copy(
    diverWindow = IovSignals.Window.OPEN,
    passengerWindow = IovSignals.Window.OPEN,
    leftRearWindow = IovSignals.Window.OPEN,
    rightRearWindow = IovSignals.Window.OPEN,
    leftAnteriorWindowDegree = 1.0,
    rightAnteriorWindowDegree = 1.0,
    leftRearWindowDegree = 1.0,
    rightRearWindowDegree = 1.0,
)

fun VehicleSnapshot.applyControl(request: ControlRequest): VehicleSnapshot {
    val p = request.args
    return when (request.cmd) {
        ControlCmd.LockDoor -> copy(
            driverDoorLock = 0,
            passengerDoorLock = 0,
            leftRearDoorLock = 0,
            rightRearDoorLock = 0,
            // 近车闭锁本车会升窗。只改离散量不够：开度 >= 0.02 仍算开着，
            // 云端车况又比蓝牙回执慢十几秒，不一起清掉首页会一直显示「已开」。
        ).withWindowsClosed()
        ControlCmd.UnLockDoor -> copy(
            driverDoorLock = 1,
            passengerDoorLock = 1,
            leftRearDoorLock = 1,
            rightRearDoorLock = 1,
        )
        ControlCmd.OpenWindow -> withWindowsOpen()
        ControlCmd.CloseWindow -> withWindowsClosed()
        ControlCmd.WindowSlit -> copy(diverWindow = 2, passengerWindow = 2, leftRearWindow = 2, rightRearWindow = 2)
        ControlCmd.OpenDormer -> copy(sunroof = 1)
        ControlCmd.CloseDormer -> copy(sunroof = 0)
        ControlCmd.OpenTrunk -> copy(trunk = 1, energyTrunk = 1)
        ControlCmd.CloseTrunk -> copy(trunk = 0, energyTrunk = 0)
        ControlCmd.OpenAir -> {
            val defrost = p["frontDefrostStatus"]
            if (!defrost.isNullOrBlank()) {
                return copy(
                    frontDefrosterSwitch = when (defrost) {
                        "2" -> IovSignals.Defrost.ON
                        "1" -> IovSignals.Defrost.OFF
                        else -> frontDefrosterSwitch
                    },
                )
            }
            val shown = p["temperature"]?.takeIf { it.isNotBlank() } ?: resolvedAirTemp().toString()
            copy(
                airStatus = 1,
                airNestedStatus = 1,
                airConditioningSetTemperature = shown,
            )
        }
        ControlCmd.CloseAir -> copy(
            airStatus = 0,
            airNestedStatus = 0,
            frontReqWindLevel = 0,
            airConditioningHairRatings = 0,
        )
        ControlCmd.RearDefrostCtl -> copy(
            rearDefrosterSwitch = when (p["openOrClose"]) {
                "1" -> IovSignals.Defrost.ON
                "0" -> IovSignals.Defrost.OFF
                else -> rearDefrosterSwitch
            },
        )
        ControlCmd.OpenClosePurifier -> copy(
            airPurifierStatus = p["airPurifierStatus"]?.toIntOrNull() ?: airPurifierStatus,
        )
        ControlCmd.ReserveCycleOpenAir -> {
            val hm = hmOf(p["timeHour"]).ifBlank { acPlanHm }
            val temp = p["airTemperature"]?.ifBlank { acPlanTemp } ?: acPlanTemp
            val weeks = p["weeks"]?.ifBlank { acPlanWeeks } ?: acPlanWeeks
            copy(
                acPlan = 1,
                acPlanHm = hm,
                acPlanTemp = temp,
                // 新建任务下发的 taskId 是空串，别把已有的 id 冲掉。
                acPlanTaskId = p["taskId"]?.ifBlank { acPlanTaskId } ?: acPlanTaskId,
                acPlanWeeks = weeks,
                acPlanText = if (hm.isBlank()) acPlanText else "$hm · ${weeksLabel(weeks)} · $temp°",
            )
        }
        ControlCmd.CancelReserveCycleOpenAir -> copy(acPlan = 0)
        ControlCmd.SetChargeSoc -> copy(preSetChargeSoc = p["preSetChargeSoc"]?.toIntOrNull() ?: preSetChargeSoc)
        ControlCmd.ReserveCharge -> copy(
            chargeReserveOn = true,
            chargeStartHm = p["timeHour"]?.let(::hmOf)?.ifBlank { chargeStartHm } ?: chargeStartHm,
            chargeStopHm = if (p.containsKey("stopTime")) hmOf(p["stopTime"].orEmpty()) else "",
            chargeUntilFull = !p.containsKey("stopTime") || hmOf(p.getValue("stopTime")).isBlank(),
            chargeTaskId = p["taskId"] ?: chargeTaskId,
        )
        ControlCmd.CancelReserve -> copy(chargeReserveOn = false)
        ControlCmd.ReservationBatteryHeating -> copy(
            batteryHeatOn = true,
            batteryHeatHm = p["stopTime"]?.let(::hmOf)?.ifBlank { batteryHeatHm } ?: batteryHeatHm,
            batteryHeatTaskId = p["taskId"] ?: batteryHeatTaskId,
        )
        ControlCmd.CancelReserveBatteryHeating -> copy(batteryHeatOn = false)
        ControlCmd.SetSentryMode -> copy(
            sentry = when (p["sendSentryModeSwitchSts"] ?: p["sts"]) {
                "1" -> 1
                "0" -> 0
                else -> if (sentry == 1) 0 else 1
            },
            sentryLv = p["sendSentryModeSensitivity"]?.toIntOrNull()
                ?: p["lv"]?.toIntOrNull()
                ?: sentryLv,
        )
        // 同座椅加热与通风互斥，开启一路时将另一路置为关闭。
        ControlCmd.SeatHeating -> {
            val lf = seatArg(p, "lfSeatStatus", "lf")
            val rf = seatArg(p, "rfSeatStatus", "rf")
            copy(
                lfSeat = lf?.let(IovSignals.Seat::raw) ?: lfSeat,
                rfSeat = rf?.let(IovSignals.Seat::raw) ?: rfSeat,
                lfSeatVent = if (lf != null && lf > 0) IovSignals.Seat.OFF_RAW else lfSeatVent,
                rfSeatVent = if (rf != null && rf > 0) IovSignals.Seat.OFF_RAW else rfSeatVent,
            )
        }
        ControlCmd.SeatVentilation -> {
            val lf = seatArg(p, "lfSeatStatus", "lf")
            val rf = seatArg(p, "rfSeatStatus", "rf")
            copy(
                lfSeatVent = lf?.let(IovSignals.Seat::raw) ?: lfSeatVent,
                rfSeatVent = rf?.let(IovSignals.Seat::raw) ?: rfSeatVent,
                lfSeat = if (lf != null && lf > 0) IovSignals.Seat.OFF_RAW else lfSeat,
                rfSeat = if (rf != null && rf > 0) IovSignals.Seat.OFF_RAW else rfSeat,
            )
        }
        ControlCmd.SteeringWheelHeating -> {
            val official = p["steeringWheelHeating"]
            val next = p["v"]?.toIntOrNull() ?: when (official) {
                "0" -> 1
                "1" -> 0
                else -> if (wheelHeat == 1) 0 else 1
            }
            copy(wheelHeat = next)
        }
        else -> this
    }
}

enum class ControlChannel { Ble, Cloud }

enum class HudStage { Wake, Auth, Send, Ack }

data class HudState(
    val visible: Boolean = false,
    val title: String = "",
    val subtitle: String = "",
    val stage: HudStage = HudStage.Wake,
    val running: Boolean = false,
    /** 这条在排队等前一条，没有进度可报。 */
    val waiting: Boolean = false,
    val failed: Boolean = false,
    val done: Boolean = false,
    val channel: ControlChannel? = null,
    /** 排队等待执行的指令，按先后顺序。 */
    val queued: List<ControlRequest> = emptyList(),
)

/** HUD 上「等待执行」那一行：让用户看见后一条没丢，只是排在后面。 */
fun queuedLabel(queued: List<ControlRequest>): String = when (queued.size) {
    0 -> ""
    1 -> "等待执行：${queued[0].cmd.label}"
    2 -> "等待执行：${queued[0].cmd.label} → ${queued[1].cmd.label}"
    else -> "等待执行：${queued[0].cmd.label} 等 ${queued.size} 项"
}

/** 排队等待时 HUD 的样子：没有进度可报，只说明这条在等前一条。 */
fun ControlRequest.waitingHud(queued: List<ControlRequest>): HudState = HudState(
    visible = true,
    title = "${cmd.label} · 等待执行",
    subtitle = "上一条指令未完成，完成后自动执行",
    running = true,
    waiting = true,
    queued = queued,
)
