package net.neet.zoom.wear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.SwitchButton
import net.neet.zoom.wear.BuildConfig
import net.neet.zoom.wear.data.AccentChoice

@Composable
internal fun SettingsScreen(state: WatchUiState, vm: WatchViewModel, setProximity: (Boolean) -> Unit) {
    val session = state.session
    val car = listOfNotNull(session?.plate, session?.displaySeries)
        .filter { it.isNotBlank() }
        .joinToString(" · ")

    WatchScreen {
        item { WatchIcon(WatchIcons.Gear, 28.dp) }
        item { WatchText("设置", size = WatchTextSize.Title) }
        item {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                WatchText(
                    if (state.channel == ChannelStatus.KeyNotReady) "蓝牙钥匙未就绪" else "蓝牙钥匙已就绪",
                )
                if (state.keyError.isNotBlank()) {
                    WatchText(state.keyError, size = WatchTextSize.Small, color = watchErrorColor())
                }
            }
        }
        item {
            SwitchButton(
                checked = state.automation.proximity,
                onCheckedChange = setProximity,
                modifier = Modifier.fillMaxWidth(),
                enabled = session?.iovReady == true,
                label = { WatchText("蓝牙自动解闭锁") },
                secondaryLabel = { WatchText("靠近解锁，离开闭锁", size = WatchTextSize.Small) },
            )
        }
        item {
            SwitchButton(
                checked = state.automation.sentryOnLock,
                onCheckedChange = vm::setSentryOnLock,
                modifier = Modifier.fillMaxWidth(),
                enabled = session?.iovReady == true,
                label = { WatchText("锁车自动开启哨兵") },
            )
        }
        item { WatchButton("外观：${themeLabel(state.theme)}", vm::cycleTheme, primary = false) }
        item {
            WatchButton(
                "主题色：${accentLabel(state.accentChoice)}",
                vm::openAccentPicker,
                primary = false,
            )
        }
        item { WatchButton("重新下载钥匙", vm::retryKey, primary = false) }
        item { WatchText(car.ifBlank { "我的爱车" }) }
        item { WatchText("账号 ${session?.maskedMobile.orEmpty()}", size = WatchTextSize.Small) }
        item {
            WatchText(
                "版本 ${BuildConfig.VERSION_NAME}",
                size = WatchTextSize.Small,
                color = watchMutedColor(),
            )
        }
        updateItems(state.update, vm)
        item { WatchButton("退出登录", vm::logout, primary = false) }
        item { WatchButton("返回", vm::closeSettings) }
    }
}

// WatchScreenScope 的内容块本身不是可组合的，只有各个 item 里面才是。
private fun WatchScreenScope.updateItems(update: UpdateUiState, vm: WatchViewModel) {
    val unavailable = vm.updateUnavailableMessage
    if (unavailable != null) {
        item { WatchText(unavailable, size = WatchTextSize.Small, color = watchMutedColor()) }
        return
    }
    val busy = update.checking || update.downloading || update.installing
    if (update.downloading) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WatchProgress()
                Spacer(Modifier.width(8.dp))
                WatchText("正在下载 ${update.progress}%", size = WatchTextSize.Small)
            }
        }
    } else if (update.release != null && update.readyApkPath.isBlank()) {
        val version = update.release.version
        item { WatchText("发现新版本 $version", size = WatchTextSize.Small) }
        item { WatchButton("下载更新", vm::installUpdate, enabled = !busy) }
    }
    if (update.release != null && update.readyApkPath.isNotBlank() && !update.installing) {
        item { WatchButton("安装更新", vm::installUpdate, enabled = !busy) }
    }
    if (update.installing) {
        item { WatchText("正在安装，请在确认框中点更新", size = WatchTextSize.Small) }
    }
    if (update.message.isNotBlank()) {
        item {
            WatchText(
                update.message,
                size = WatchTextSize.Small,
                color = if (update.failed) watchErrorColor() else Color.Unspecified,
            )
        }
    }
    item {
        WatchButton(
            if (update.checking) "检查中…" else "检查更新",
            vm::checkUpdate,
            primary = false,
            enabled = !busy,
        )
    }
}

internal fun accentLabel(choice: AccentChoice): String = when (choice) {
    AccentChoice.FollowPhone -> "跟随手机"
    is AccentChoice.Fixed -> choice.colour.label
}
