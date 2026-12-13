package net.neet.zoom.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.BuildConfig
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomInput
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSegment
import net.neet.zoom.core.designsystem.component.zoomClickable
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomDimens
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.AppUpdateUiState
import net.neet.zoom.core.model.CornerStyle
import net.neet.zoom.core.model.LauncherIcon
import net.neet.zoom.core.model.MemberVehicle
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.TechTheme
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.ui.appearance.LauncherIconPreviewBadge
import net.neet.zoom.ui.paint.PaintGrid
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    mode: ThemeMode,
    paint: PaintId,
    techTheme: TechTheme = TechTheme.Cyber,
    cornerStyle: CornerStyle = CornerStyle.Tech,
    iconScale: Float = 1.15f,
    launcherIcon: LauncherIcon = LauncherIcon.Cyan,
    session: Session? = null,
    carNickname: String = "",
    vehicles: List<MemberVehicle> = emptyList(),
    vehiclesLoading: Boolean = false,
    switchingVin: String = "",
    bleKeyReady: Boolean,
    bleKeyMac: String,
    ble: BleLinkState,
    bleOfflineLeft: Int,
    bleRssi: Int? = null,
    autoKeyEnabled: Boolean = false,
    onBack: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onPaint: (PaintId) -> Unit,
    onLauncher: (LauncherIcon) -> Unit = {},
    onOpenConsole: () -> Unit = {},
    onCarNickname: (String) -> Unit = {},
    onLoadVehicles: (force: Boolean) -> Unit = {},
    onSwitchVehicle: (MemberVehicle, () -> Unit) -> Unit = { _, _ -> },
    onRetryKey: () -> Unit,
    onSetAutoKey: (Boolean) -> Unit = {},
    onRequestBackgroundLocation: () -> Unit = {},
    onLogout: () -> Unit,
    diagHint: String = "还没有记录",
    onShareDiag: () -> Unit = {},
    onClearDiag: () -> Unit = {},
    appUpdate: AppUpdateUiState = AppUpdateUiState(),
    onCheckUpdate: () -> Unit = {},
    watchSyncing: Boolean = false,
    onSyncToWatch: () -> Unit = {},
) {
    val c = ZoomTheme.colors
    var vehicleSheet by remember { mutableStateOf(false) }
    var nickDialog by remember { mutableStateOf(false) }
    var keySheet by remember { mutableStateOf(false) }
    val vehicleSub = currentVehicleSubtitle(session)
    val nickSub = carNickname.ifBlank { "${session?.displayName ?: "我的爱车"} · 仅保存在本地" }
    val keySub = when {
        // 额度用尽时通道其实是云端。这一条必须排在「已连接」前面，
        // 否则界面写着走数字钥匙、解锁却弹 PIN，没人能想明白。
        ble == BleLinkState.Connected && bleOfflineLeft <= 0 ->
            "离线额度已用尽 · 联网刷新车况后自动恢复"
        ble == BleLinkState.Connected -> "近车已连接 · 锁车走数字钥匙"
        ble == BleLinkState.Nearby -> "已发现车辆 · 鉴权接通后锁车走蓝牙"
        ble == BleLinkState.Scanning -> "正在搜寻车辆"
        bleKeyReady -> "已就绪 · 靠近车辆后自动搜车${if (bleKeyMac.isNotBlank()) " · $bleKeyMac" else ""}"
        else -> "登录后会自动同步，点这里重试"
    }
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("设置", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item { ZoomSection("外观") }
            item {
                ZoomCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BasicText("主题与尺寸控制台", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                "${techTheme.label} · ${cornerStyle.label} · 图标 ${(iconScale * 100f).roundToInt()}%",
                                style = ZoomType.caption.copy(color = c.text2),
                            )
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(c.accentSoft)
                                .border(1.dp, c.accentRim, CircleShape)
                                .clickable(onClick = onOpenConsole)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            BasicText("自定义 ›", style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText("明暗模式", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(10.dp))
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
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText("桌面图标（光刃 Z）", Modifier.weight(1f), style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        BasicText(launcherIcon.label, style = ZoomType.caption.copy(color = c.ink))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LauncherIcon.entries.forEach { li ->
                            val active = launcherIcon == li
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) c.accentSoft else c.well)
                                    .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(12.dp))
                                    .clickable { onLauncher(li) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LauncherIconPreviewBadge(li, Modifier.size(38.dp).shadow(3.dp, RoundedCornerShape(24)))
                                Spacer(Modifier.height(4.dp))
                                BasicText(
                                    li.label.take(2),
                                    style = ZoomType.caption.copy(
                                        color = if (active) c.ink else c.text2,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row {
                        BasicText("车漆主题", Modifier.weight(1f), style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        BasicText("官方 8 色", style = ZoomType.caption.copy(color = c.text3))
                    }
                    Spacer(Modifier.height(12.dp))
                    PaintGrid(paint, onPaint)
                }
            }
            item { ZoomSection("车辆") }
            item {
                ZoomCard(padding = PaddingValues(12.dp)) {
                    ZoomListRow(
                        "当前车辆",
                        vehicleSub,
                        ZoomIcons.Car,
                        divider = false,
                        onClick = {
                            vehicleSheet = true
                            onLoadVehicles(false)
                        },
                    )
                    ZoomListRow(
                        "车辆昵称",
                        nickSub,
                        ZoomIcons.Me,
                        onClick = { nickDialog = true },
                    )
                    ZoomListRow(
                        "数字钥匙",
                        if (autoKeyEnabled) "无感开闭锁已开启 · $keySub" else keySub,
                        ZoomIcons.Key,
                        onClick = { keySheet = true },
                    )
                }
            }
            item { ZoomSection("诊断") }
            item {
                ZoomCard(padding = PaddingValues(12.dp)) {
                    ZoomListRow(
                        "导出日志",
                        diagHint,
                        ZoomIcons.Export,
                        divider = false,
                        onClick = onShareDiag,
                    )
                    ZoomListRow(
                        "清空日志",
                        "只留在这台手机，连电脑后也可直接读取",
                        ZoomIcons.Info,
                        showChevron = false,
                        onClick = onClearDiag,
                    )
                }
            }
            item { ZoomSection("通用") }
            item {
                val avail = appUpdate.available
                val updateSub = when {
                    appUpdate.downloading ->
                        "正在下载 ${avail?.tagName.orEmpty()} · ${appUpdate.progressPercent.coerceAtLeast(0)}%"
                    appUpdate.checking -> "正在连接 GitHub 检查新版本…"
                    avail != null ->
                        "发现新版本 ${avail.tagName} · 点此立即更新"
                    else -> "当前 v${BuildConfig.VERSION_NAME} · 自动检测 GitHub 新版本"
                }
                ZoomCard(padding = PaddingValues(12.dp)) {
                    ZoomListRow(
                        title = "检查应用更新",
                        subtitle = updateSub,
                        icon = ZoomIcons.Ota,
                        trailing = if (appUpdate.available != null) {
                            {
                                ZoomPill(
                                    if (appUpdate.readyApkPath.isNotBlank()) "可安装" else "新版本",
                                    PillKind.Accent,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                        } else {
                            null
                        },
                        divider = false,
                        onClick = onCheckUpdate,
                    )
                    ZoomListRow(
                        title = if (watchSyncing) "正在同步到手表…" else "同步登录态到手表",
                        subtitle = "把当前账号同步到已连接的 Wear OS 手表",
                        icon = ZoomIcons.Sync,
                        showChevron = false,
                        divider = true,
                        onClick = onSyncToWatch,
                    )
                    ZoomListRow("退出登录", icon = ZoomIcons.Logout, showChevron = false, divider = true, onClick = onLogout)
                }
            }
        }
    }

    if (vehicleSheet) {
        VehiclePickerSheet(
            currentVin = session?.vin.orEmpty(),
            currentBound = session?.carId?.isNotBlank() == true,
            currentSeriesLabel = session?.displaySeries.orEmpty(),
            vehicles = vehicles,
            loading = vehiclesLoading,
            switchingVin = switchingVin,
            onRefresh = { onLoadVehicles(true) },
            onPick = { v -> onSwitchVehicle(v) { vehicleSheet = false } },
            onDismiss = { if (switchingVin.isBlank()) vehicleSheet = false },
        )
    }

    if (nickDialog) {
        CarNicknameDialog(
            initial = carNickname,
            fallback = session?.displayName ?: "我的爱车",
            onDismiss = { nickDialog = false },
            onSave = { next ->
                nickDialog = false
                onCarNickname(next)
            },
        )
    }

    if (keySheet) {
        DigitalKeySheet(
            ble = ble,
            offlineLeft = bleOfflineLeft,
            rssi = bleRssi,
            autoEnabled = autoKeyEnabled,
            onToggleAuto = onSetAutoKey,
            onRetryKey = onRetryKey,
            onRequestBackgroundLocation = onRequestBackgroundLocation,
            onDismiss = { keySheet = false },
        )
    }
}

@Composable
private fun CarNicknameDialog(
    initial: String,
    fallback: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val c = ZoomTheme.colors
    var text by remember(initial) { mutableStateOf(initial) }
    ZoomDialog(onDismiss = onDismiss) {
        BasicText("车辆昵称", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText("仅保存在本机，按车辆分别生效；留空恢复「$fallback」", style = ZoomType.caption.copy(color = c.text3))
        Spacer(Modifier.height(14.dp))
        ZoomInput(
            value = text,
            onValueChange = { if (it.length <= 16) text = it },
            placeholder = fallback,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZoomButton(
                text = "恢复默认",
                onClick = { onSave("") },
                modifier = Modifier.weight(1f),
                style = ZoomButtonStyle.Secondary,
            )
            ZoomButton(
                text = "保存",
                onClick = { onSave(text) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun currentVehicleSubtitle(session: Session?): String {
    if (session == null || !session.loggedIn) return "未登录"
    val parts = buildList {
        val name = session.displaySeries.ifBlank { session.displayName }
        if (name.isNotBlank()) add(name)
        if (session.plate.isNotBlank()) add(session.plate)
        else if (session.vin.length >= 6) add("VIN 尾号 ${session.vin.takeLast(6)}")
        if (session.carId.isBlank()) add("未获取车控信息 · 点此切换")
    }
    return parts.joinToString(" · ").ifBlank { "点此选择车辆" }
}

@Composable
private fun VehiclePickerSheet(
    currentVin: String,
    currentBound: Boolean,
    currentSeriesLabel: String,
    vehicles: List<MemberVehicle>,
    loading: Boolean,
    switchingVin: String,
    onRefresh: () -> Unit,
    onPick: (MemberVehicle) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    ZoomBottomSheet(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "选择车辆",
                    style = ZoomType.headline.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    "多车或钥匙分享账号可在此切换当前控车对象",
                    style = ZoomType.caption.copy(color = c.text2),
                )
            }
            ZoomButton(
                text = if (loading) "刷新中" else "刷新",
                onClick = onRefresh,
                style = ZoomButtonStyle.Secondary,
                small = true,
                enabled = !loading && switchingVin.isBlank(),
            )
        }

        Spacer(Modifier.height(14.dp))

        when {
            loading && vehicles.isEmpty() -> {
                BasicText(
                    "正在拉取账号名下车辆…",
                    modifier = Modifier.padding(vertical = 20.dp),
                    style = ZoomType.subhead.copy(color = c.text2),
                )
            }
            vehicles.isEmpty() -> {
                BasicText(
                    "未拉到车辆列表，请点右上角刷新重试。",
                    modifier = Modifier.padding(vertical = 20.dp),
                    style = ZoomType.subhead.copy(color = c.text2),
                )
            }
            else -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    vehicles.forEach { v ->
                        val selected = v.vin.equals(currentVin, ignoreCase = true)
                        val busy = v.vin.equals(switchingVin, ignoreCase = true)
                        VehicleOptionRow(
                            vehicle = v,
                            titleOverride = if (selected && currentSeriesLabel.isNotBlank()) currentSeriesLabel else "",
                            selected = selected,
                            selectedBound = selected && currentBound,
                            busy = busy,
                            enabled = switchingVin.isBlank(),
                            onClick = { onPick(v) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun VehicleOptionRow(
    vehicle: MemberVehicle,
    titleOverride: String = "",
    selected: Boolean,
    selectedBound: Boolean,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = ZoomTheme.colors
    val shape = RoundedCornerShape(ZoomDimens.rCard)
    val bg = if (selected) c.accentSoft else c.card2
    val borderColor = if (selected) c.ink.copy(alpha = 0.45f) else c.line
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .zoomClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                titleOverride.ifBlank { vehicle.displayTitle },
                style = ZoomType.body.copy(
                    color = if (vehicle.supportsControl || selected) c.text else c.text2,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            if (vehicle.subtitle.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                BasicText(
                    vehicle.subtitle,
                    style = ZoomType.caption.copy(color = c.text2),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            busy -> ZoomPill("切换中…", PillKind.Neutral)
            selectedBound -> ZoomPill("当前", PillKind.Accent)
            selected -> ZoomPill("未绑定", PillKind.Attn)
            vehicle.isAuthorized && !vehicle.isOwner -> ZoomPill("分享", PillKind.Accent)
            vehicle.isOwner -> ZoomPill("车主", PillKind.Neutral)
            else -> ZoomPill("无远控", PillKind.Neutral)
        }
    }
}
