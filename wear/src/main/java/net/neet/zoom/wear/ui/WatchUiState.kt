package net.neet.zoom.wear.ui

import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.wear.data.AccentChoice
import net.neet.zoom.wear.data.WatchAutomation

enum class ChannelStatus(val label: String) {
    Ble("蓝牙已连接"),
    Searching("正在寻找车辆"),
    Cloud("云端控车"),
    BluetoothOff("蓝牙未开启"),
    KeyNotReady("蓝牙钥匙未就绪"),
}

sealed interface AuthPrompt {
    data class Pin(val request: ControlRequest, val error: String = "") : AuthPrompt
    data class Sms(
        val request: ControlRequest,
        val type: String,
        val error: String = "",
        val verifying: Boolean = false,
    ) : AuthPrompt
}

data class TrunkHold(val open: Boolean, val until: Long)

data class WatchUiState(
    val session: Session? = null,
    val vehicle: VehicleSnapshot = VehicleSnapshot(),
    val statusAt: Long = 0L,
    val statusStale: Boolean = false,
    val channel: ChannelStatus = ChannelStatus.Cloud,
    val keyError: String = "",
    val hud: HudState = HudState(),
    /** 提示行：失败原因或操作提示，保留到下一次操作。 */
    val notice: String = "",
    val auth: AuthPrompt? = null,
    val smsCooldown: Int = 0,
    val airTempDraft: Int = 24,
    val mobileInput: String = "",
    val smsSent: Boolean = false,
    val busy: String = "",
    val theme: ThemeMode = ThemeMode.System,
    val settingsOpen: Boolean = false,
    val automation: WatchAutomation = WatchAutomation(),
    val accentPickerOpen: Boolean = false,
    val accentChoice: AccentChoice = AccentChoice.FollowPhone,
    val update: UpdateUiState = UpdateUiState(),
    val tilePage: Int? = null,
)

internal fun defaultCarTitle(session: Session?): String =
    session?.let { it.plate.ifBlank { it.displayName } } ?: "我的爱车"

internal fun channelOf(
    keyReady: Boolean,
    ble: BleLinkState,
    rkeReady: Boolean,
    bluetoothEnabled: Boolean,
): ChannelStatus = when {
    !keyReady -> ChannelStatus.KeyNotReady
    ble == BleLinkState.Connected && rkeReady -> ChannelStatus.Ble
    ble == BleLinkState.Scanning || ble == BleLinkState.Nearby -> ChannelStatus.Searching
    !bluetoothEnabled || ble == BleLinkState.Unavailable -> ChannelStatus.BluetoothOff
    else -> ChannelStatus.Cloud
}

// 云端车况追上之前继续显示指令结果。尾门不在核心模块的状态保持里，这里按同样的规则补上。
internal fun VehicleSnapshot.keepTrunk(prev: VehicleSnapshot, hold: TrunkHold?, now: Long): VehicleSnapshot {
    if (hold == null || now >= hold.until || hold.open == trunkOpen) return this
    return copy(trunk = prev.trunk, energyTrunk = prev.energyTrunk)
}

internal fun lockText(vehicle: VehicleSnapshot): String = if (vehicle.doorsLocked) "已锁门" else "未锁门"

internal fun trunkText(vehicle: VehicleSnapshot): String = if (vehicle.trunkOpen) "尾门已开" else "尾门已关"

internal fun airText(vehicle: VehicleSnapshot): String =
    if (vehicle.airOn) "空调开 · ${vehicle.airTempText.ifBlank { "--" }}°C" else "空调关"

internal fun updatedText(statusAt: Long, now: Long): String = when {
    statusAt <= 0L -> "尚未获取车况"
    now - statusAt < 60_000L -> "刚刚更新"
    else -> "${(now - statusAt) / 60_000L} 分钟前更新"
}

internal fun themeLabel(theme: ThemeMode): String = when (theme) {
    ThemeMode.Light -> "浅色"
    ThemeMode.Dark -> "深色"
    ThemeMode.System -> "跟随系统"
}

// 刷新失败时屏幕上留着更早的车况，要让用户看得出这份数据有多旧；超过这个时长也算旧数据。
internal const val STATUS_STALE_MS = 5 * 60_000L

internal fun isStatusOld(statusAt: Long, now: Long): Boolean = statusAt > 0L && now - statusAt > STATUS_STALE_MS

internal fun channelText(state: WatchUiState, now: Long): String {
    val stale = state.statusStale || isStatusOld(state.statusAt, now)
    return if (stale) "${state.channel.label} · ${updatedText(state.statusAt, now)}" else state.channel.label
}
