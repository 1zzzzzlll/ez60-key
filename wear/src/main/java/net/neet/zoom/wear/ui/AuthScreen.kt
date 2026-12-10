package net.neet.zoom.wear.ui

import androidx.compose.runtime.Composable

@Composable
internal fun AuthScreen(prompt: AuthPrompt, state: WatchUiState, vm: WatchViewModel) {
    WatchScreen {
        when (prompt) {
            is AuthPrompt.Pin -> {
                item { WatchText("控车 PIN", size = WatchTextSize.Title) }
                if (prompt.error.isNotBlank()) {
                    item { WatchText(prompt.error, size = WatchTextSize.Small, color = watchErrorColor()) }
                }
                item { WatchText("请输入官方 App 设置的 6 位控车码", size = WatchTextSize.Small) }
                item { CodeEntry("确定", onDone = vm::confirmPin, resetKey = prompt.error) }
            }
            is AuthPrompt.Sms -> {
                item {
                    WatchText(
                        if (prompt.type == "1") "新设备短信验证" else "安全短信验证",
                        size = WatchTextSize.Title,
                    )
                }
                if (prompt.error.isNotBlank()) {
                    item { WatchText(prompt.error, size = WatchTextSize.Small, color = watchErrorColor()) }
                }
                item {
                    WatchText("已向 ${state.session?.maskedMobile.orEmpty()} 发送短信", size = WatchTextSize.Small)
                }
                item { CodeEntry("确定", onDone = vm::confirmSms, resetKey = prompt.error) }
                item {
                    WatchButton(
                        if (state.smsCooldown > 0) "重发（${state.smsCooldown} 秒后）" else "重发验证码",
                        vm::resendSms,
                        primary = false,
                        enabled = state.smsCooldown == 0,
                    )
                }
            }
        }
        item { WatchButton("取消", vm::cancelAuth, primary = false) }
    }
}
