package net.neet.zoom.core.model

/**
 * OTA 升级状态模型。
 *
 * zoom **只读不发**：升级要在车机上确认，App 里点一下就开始刷固件并不安全，
 * 所以这里不提供「立即升级」。
 */
data class OtaInfo(
    val currentVersion: String = "",
    val targetVersion: String = "",
    /** 版本说明，通常是一段带换行的长文本。 */
    val versionDetail: String = "",
    val taskId: String = "",
    /** 接口返回的整型状态码，目前仅用于判断是否存在升级任务。 */
    val status: Int? = null,
    val upgradeTime: String = "",
    val newUpgradeTime: String = "",
    val latestCmdResult: String = "",
    val totalInstallMinutes: Int? = null,
    val fileSize: String = "",

    /** `get-progress`。安装 / 回滚各一套状态与百分比。 */
    val installStatus: String = "",
    val installProgress: String = "",
    val rollbackStatus: String = "",
    val rollbackProgress: String = "",

    val loaded: Boolean = false,
) {
    val hasUpdate: Boolean
        get() = targetVersion.isNotBlank() && targetVersion != currentVersion

    val installing: Boolean
        get() = installProgress.isNotBlank() && percent(installProgress) in 1..99

    val rollingBack: Boolean
        get() = rollbackProgress.isNotBlank() && percent(rollbackProgress) in 1..99

    val progressText: String
        get() = when {
            rollingBack -> "回滚中 ${pct(rollbackProgress)}"
            installing -> "安装中 ${pct(installProgress)}"
            else -> ""
        }

    val versionLine: String
        get() = when {
            currentVersion.isBlank() -> "版本未知"
            hasUpdate -> "$currentVersion → $targetVersion"
            else -> currentVersion
        }

    private fun pct(raw: String): String = "${percent(raw)}%"

    private fun percent(raw: String): Int =
        raw.filter { it.isDigit() }.toIntOrNull() ?: 0
}
