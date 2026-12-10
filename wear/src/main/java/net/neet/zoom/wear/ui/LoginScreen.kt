package net.neet.zoom.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

@Composable
internal fun LoginScreen(state: WatchUiState, vm: WatchViewModel) {
    WatchScreen {
        if (!state.smsSent) {
            item { WatchIcon(WatchIcons.Car, 32.dp) }
            item { WatchText("手机号", size = WatchTextSize.Title) }
            item {
                WatchText(state.mobileInput.ifBlank { "请输入 11 位手机号" }, color = watchMutedColor())
            }
            item {
                Keypad(
                    onDigit = { vm.setMobile(state.mobileInput + it) },
                    onDelete = { vm.setMobile(state.mobileInput.dropLast(1)) },
                )
            }
            item {
                WatchButton("获取验证码", vm::requestLoginSms, enabled = state.mobileInput.length == 11 && state.busy.isBlank())
            }
        } else {
            item { WatchText("短信验证码", size = WatchTextSize.Title) }
            item { WatchText("已发送至 ${state.mobileInput}", size = WatchTextSize.Small) }
            item { CodeEntry("登录", onDone = vm::login, resetKey = state.notice, enabled = state.busy.isBlank()) }
            item { WatchButton("重新输入手机号", { vm.setMobile("") }, primary = false) }
        }
        if (state.busy.isNotBlank()) item { WatchText(state.busy, size = WatchTextSize.Small) }
        if (state.notice.isNotBlank()) {
            item { WatchText(state.notice, size = WatchTextSize.Small, color = watchErrorColor()) }
        }
        item {
            WatchText(
                "也可以在手机 App 的设置页选择「同步登录态到手表」",
                size = WatchTextSize.Small,
                color = watchMutedColor(),
            )
        }
        item { WatchButton("外观：${themeLabel(state.theme)}", vm::cycleTheme, primary = false) }
    }
}
