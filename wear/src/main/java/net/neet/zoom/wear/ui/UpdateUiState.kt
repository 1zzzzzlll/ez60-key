package net.neet.zoom.wear.ui

import net.neet.zoom.wear.update.WatchRelease

data class UpdateUiState(
    val checking: Boolean = false,
    val release: WatchRelease? = null,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val readyApkPath: String = "",
    val awaitingPermission: Boolean = false,
    val installing: Boolean = false,
    val message: String = "",
    val failed: Boolean = false,
)

private const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60_000L

// 距上次检查满六小时再自动检查。手表重启后重新对时，时间可能比记录的还早，这时也算到点。
internal fun isAutoCheckDue(now: Long, lastCheckAt: Long): Boolean =
    now < lastCheckAt || now - lastCheckAt >= AUTO_CHECK_INTERVAL_MS
