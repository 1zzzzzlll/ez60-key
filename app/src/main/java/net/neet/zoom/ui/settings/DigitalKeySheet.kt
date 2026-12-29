package net.neet.zoom.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.data.UsageAccess
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType

/** 数字钥匙设置弹窗：无感开闭锁总开关、离线额度、后台运行与重新同步入口。 */
@Composable
fun DigitalKeySheet(
    ble: BleLinkState,
    offlineLeft: Int,
    rssi: Int?,
    autoEnabled: Boolean,
    onToggleAuto: (Boolean) -> Unit,
    onRetryKey: () -> Unit,
    onRequestBackgroundLocation: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    val bgLocationGranted = remember {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
    }
    val ignoringBattery = remember {
        (context.getSystemService(PowerManager::class.java))
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val usageGranted = remember { UsageAccess.granted(context) }
    ZoomBottomSheet(onDismiss = onDismiss) {
        BasicText(
            "数字钥匙",
            style = ZoomType.headline.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(statusLine(ble, rssi), style = ZoomType.caption.copy(color = c.text2))
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "无感开闭锁",
                    style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    "靠近自动蓝牙解锁，离开自动落锁 · 后台常驻 · 仅当前车辆",
                    style = ZoomType.caption.copy(color = c.text2),
                )
            }
            ZoomSwitch(on = autoEnabled, onToggle = { onToggleAuto(!autoEnabled) })
        }

        Spacer(Modifier.height(12.dp))
        BasicText(
            when {
                offlineLeft <= 0 -> "离线额度已用尽 · 蓝牙控车暂停，联网后自动恢复"
                offlineLeft < 10 -> "离线额度 $offlineLeft/50 · 联网打开一次 App 即可恢复"
                else -> "离线额度 $offlineLeft/50 · 联网自动回满"
            },
            style = ZoomType.caption.copy(color = if (offlineLeft <= 0) c.attn else c.text3),
        )

        Spacer(Modifier.height(8.dp))
        BasicText(
            if (bgLocationGranted) {
                "按车辆位置启停蓝牙扫描 · 约 500 米内自动开启"
            } else {
                "未授权后台定位 · 蓝牙扫描将常驻运行，耗电较高"
            },
            style = ZoomType.caption.copy(color = c.text3),
        )
        if (!bgLocationGranted) {
            Spacer(Modifier.height(10.dp))
            ZoomButton(
                text = "授权后台定位（省电）",
                onClick = onRequestBackgroundLocation,
                modifier = Modifier.fillMaxWidth(),
                style = ZoomButtonStyle.Secondary,
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ZoomButton(
                text = if (ignoringBattery) "后台运行已允许" else "允许后台运行",
                onClick = {
                    if (!ignoringBattery) {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                ),
                            )
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                style = ZoomButtonStyle.Secondary,
                enabled = !ignoringBattery,
            )
            ZoomButton(
                text = "重新同步钥匙",
                onClick = onRetryKey,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            if (usageGranted) {
                "悦马星空打开到前台时自动让出蓝牙 · 它退到后台后恢复"
            } else {
                "未授权使用情况访问 · 打开悦马星空时不会自动让出蓝牙，可能连不上车"
            },
            style = ZoomType.caption.copy(color = c.text3),
        )
        if (!usageGranted) {
            Spacer(Modifier.height(10.dp))
            ZoomButton(
                text = "授权使用情况访问",
                onClick = { UsageAccess.openSettings(context) },
                modifier = Modifier.fillMaxWidth(),
                style = ZoomButtonStyle.Secondary,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun statusLine(ble: BleLinkState, rssi: Int?): String {
    val signal = when {
        rssi == null -> ""
        rssi >= -70 -> " · 信号强（$rssi dBm）"
        rssi >= -85 -> " · 信号中（$rssi dBm）"
        else -> " · 信号弱（$rssi dBm）"
    }
    return when (ble) {
        BleLinkState.Connected -> "已连接车辆$signal"
        BleLinkState.Nearby -> "已发现车辆$signal"
        BleLinkState.Scanning -> "正在搜寻车辆"
        BleLinkState.Unavailable -> "蓝牙不可用"
        BleLinkState.Idle -> "等待靠近车辆"
    }
}