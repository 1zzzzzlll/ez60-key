package net.neet.zoom.core.model

/**
 * 桌面 4×2 控车卡底部可自定义的快捷按钮。
 *
 * 放在 `core.model` 包下，既可在纯 Kotlin 单测中直接验证，
 * 也能自动受 `proguard-rules.pro` 保护（`-keep enum net.neet.zoom.core.model.**`）。
 */
enum class WidgetButton(
    val key: String,
    val title: String,
    val subtitle: String,
    val stateful: Boolean = false,
    val requires: String = "",
) {
    LockToggle("lock", "车锁", "实时获取状态切换锁车 / 解锁", stateful = true),
    AirToggle("air", "空调", "按设定温度开 / 关空调", stateful = true),
    FindCar("find", "寻车", "闪灯 + 鸣笛寻车"),
    FlashLight("flash", "闪灯", "仅闪灯，夜间安静寻车"),
    Whistle("whistle", "鸣笛", "仅响喇叭"),
    WindowToggle("window", "车窗", "开车窗 / 关车窗", stateful = true),
    WindowSlit("slit", "车窗留缝", "四窗降下留缝透气", requires = "#WindowSeamsBtn"),
    TrunkToggle("trunk", "尾门", "开尾门 / 关尾门", stateful = true),
    SunroofToggle("sunroof", "遮阳帘", "开遮阳帘 / 关遮阳帘", stateful = true, requires = "#dormerBtn"),
    SentryToggle("sentry", "哨兵模式", "开启 / 关闭哨兵守护", stateful = true),
    FrontDefrost("front_defrost", "前除霜", "开启 / 关闭前风挡除霜", stateful = true, requires = "#frontDefrost"),
    RearDefrost("rear_defrost", "后除霜", "开启 / 关闭后风挡除霜", stateful = true, requires = "#rearDefrost"),
    UnlockChargeGun("charge_gun", "慢充枪解锁", "解锁交流充电枪", requires = "#chargeLock"),
    ;

    companion object {
        const val MIN_COUNT = 1
        const val MAX_COUNT = 4

        val Default: List<WidgetButton> = listOf(LockToggle, AirToggle, FindCar)

        fun fromKey(raw: String?): WidgetButton? {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return null
            entries.firstOrNull { it.key.equals(clean, ignoreCase = true) || it.name.equals(clean, ignoreCase = true) }
                ?.let { return it }
            return when (clean.lowercase()) {
                "lockdoor", "unlockdoor" -> LockToggle
                "remotesearchcar" -> FindCar
                else -> null
            }
        }

        fun normalize(list: List<WidgetButton>): List<WidgetButton> {
            val distinct = list.distinct().take(MAX_COUNT)
            return distinct.ifEmpty { Default }
        }

        fun parseList(raw: String?): List<WidgetButton> {
            if (raw.isNullOrBlank()) return Default
            val parsed = raw.split(',').mapNotNull { fromKey(it) }
            return normalize(parsed)
        }

        fun serializeList(list: List<WidgetButton>): String =
            normalize(list).joinToString(",") { it.key }

        fun available(features: CarFeatures): List<WidgetButton> = entries.supportedOn(features)
    }
}

/** 按钮列表里去掉这辆车没有的能力对应的那几个；已经保存过的快捷按钮和小组件按钮都过这一道。 */
fun List<WidgetButton>.supportedOn(features: CarFeatures): List<WidgetButton> =
    filter { it.requires.isBlank() || features.flags[it.requires] != false }

/**
 * 小组件用来判定各状态开关按钮目标指令的轻量车况视图。
 */
data class WidgetVehicleState(
    val locked: Boolean = true,
    val airOn: Boolean = false,
    val airTemp: String = "",
    val windowsOpen: Boolean = false,
    val trunkOpen: Boolean = false,
    val sunroofOpen: Boolean = false,
    val sentryOn: Boolean = false,
    val sentryLv: Int = 1,
    val frontDefrostOn: Boolean = false,
    val rearDefrostOn: Boolean = false,
)

/**
 * 按当前车况将自定义按钮解析为实际下发给网关/蓝牙的 [ControlRequest]。
 * 小组件直接调用 `VehicleController.submitQuick`，不经过 `AppViewModel.enrich`，
 * 因此必须在此处把空调温度整度拆分与哨兵正式参数名补全。
 */
fun WidgetButton.resolveRequest(s: WidgetVehicleState): ControlRequest = when (this) {
    WidgetButton.LockToggle -> ControlRequest(if (s.locked) ControlCmd.UnLockDoor else ControlCmd.LockDoor)
    WidgetButton.AirToggle -> if (s.airOn) {
        ControlRequest(ControlCmd.CloseAir)
    } else {
        val (temp, supp) = splitAirTemperature(s.airTemp)
        ControlRequest(
            ControlCmd.OpenAir,
            mapOf("temperature" to temp, "airTempSupplement" to supp),
        )
    }
    WidgetButton.FindCar -> ControlRequest(ControlCmd.RemoteSearchCar)
    WidgetButton.FlashLight -> ControlRequest(ControlCmd.FlashLight)
    WidgetButton.Whistle -> ControlRequest(ControlCmd.Whistle)
    WidgetButton.WindowToggle -> ControlRequest(if (s.windowsOpen) ControlCmd.CloseWindow else ControlCmd.OpenWindow)
    WidgetButton.WindowSlit -> ControlRequest(ControlCmd.WindowSlit)
    WidgetButton.TrunkToggle -> ControlRequest(if (s.trunkOpen) ControlCmd.CloseTrunk else ControlCmd.OpenTrunk)
    WidgetButton.SunroofToggle -> ControlRequest(if (s.sunroofOpen) ControlCmd.CloseDormer else ControlCmd.OpenDormer)
    WidgetButton.SentryToggle -> ControlRequest(
        ControlCmd.SetSentryMode,
        mapOf(
            "sendSentryModeSwitchSts" to if (s.sentryOn) "0" else "1",
            "sendSentryModeSensitivity" to s.sentryLv.coerceIn(0, 2).toString(),
        ),
    )
    WidgetButton.FrontDefrost -> ControlRequest(
        ControlCmd.OpenAir,
        mapOf("frontDefrostStatus" to if (s.frontDefrostOn) "1" else "2"),
    )
    WidgetButton.RearDefrost -> ControlRequest(
        ControlCmd.RearDefrostCtl,
        mapOf("openOrClose" to if (s.rearDefrostOn) "0" else "1"),
    )
    WidgetButton.UnlockChargeGun -> ControlRequest(ControlCmd.UnlockChargingGun)
}

/**
 * 比较两条由小组件解析出的请求是否代表同一切换意图。
 * 实时核对后若意图发生变化（说明实车已变成用户想切换的目标态），可直接刷新 UI 并跳过下发。
 */
fun ControlRequest.sameIntentAs(other: ControlRequest): Boolean {
    if (cmd != other.cmd) return false
    return args["frontDefrostStatus"] == other.args["frontDefrostStatus"] &&
        args["openOrClose"] == other.args["openOrClose"] &&
        args["sendSentryModeSwitchSts"] == other.args["sendSentryModeSwitchSts"]
}

/** 4×2 控车卡单行续航文案：增程/燃油展示纯电与燃油两项，纯电仅展示纯电续航。 */
fun formatWidgetRangeWide(known: Boolean, evKm: Int, oilKm: Int): String {
    if (!known) return "纯电 — km · 燃油 — km"
    val ev = if (evKm >= 0) evKm.toString() else "—"
    return if (oilKm >= 0) "纯电 $ev km · 燃油 $oilKm km" else "纯电 $ev km"
}

/** 2×2 电量卡续航文案：返回 `(纯电行, 燃油行?)`，纯电车型第二行为 null。 */
fun formatWidgetRangeSmall(known: Boolean, evKm: Int, oilKm: Int): Pair<String, String?> {
    if (!known) return "纯电 — km" to "燃油 — km"
    val ev = if (evKm >= 0) evKm.toString() else "—"
    return if (oilKm >= 0) "纯电 $ev km" to "燃油 $oilKm km" else "纯电 $ev km" to null
}
