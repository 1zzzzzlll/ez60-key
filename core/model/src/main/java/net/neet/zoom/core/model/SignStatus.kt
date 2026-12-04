package net.neet.zoom.core.model

/**
 * 静默签到在「我的」页只显示一行小字，没有按钮。
 * [Hidden] 是还没打过、或未登录，什么都不写。
 */
enum class SignKind {
    Hidden,
    Checking,
    Signed,
    Failed,
}

data class SignUiState(
    val kind: SignKind = SignKind.Hidden,
    val date: String = "",
    val error: String = "",
) {
    val line: String
        get() = when (kind) {
            SignKind.Hidden -> ""
            SignKind.Checking -> "签到中"
            SignKind.Signed -> "今日已签到"
            SignKind.Failed -> "签到失败"
        }
}
