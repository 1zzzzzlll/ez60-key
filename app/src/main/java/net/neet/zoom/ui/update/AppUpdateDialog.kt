package net.neet.zoom.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.AppUpdateUiState
import net.neet.zoom.core.model.cleanReleaseNotes
import java.util.Locale

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    currentVersion: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onCancelDownload: () -> Unit,
    onIgnore: () -> Unit,
) {
    val info = state.available ?: return
    val c = ZoomTheme.colors
    val uriHandler = LocalUriHandler.current
    val notes = remember(info.notes) {
        cleanReleaseNotes(info.notes).ifBlank { "包含体验优化与问题修复，建议升级到最新版本。" }
    }
    val subLine = buildString {
        append("当前 v")
        append(currentVersion)
        if (info.sizeBytes > 0L) {
            append(" · 安装包 ")
            append(formatBytes(info.sizeBytes))
        }
    }

    ZoomDialog(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    "发现新版本 ${info.tagName}",
                    style = ZoomType.headline.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    subLine,
                    style = ZoomType.caption.copy(color = c.text2),
                )
            }
            Spacer(Modifier.width(8.dp))
            ZoomPill("GitHub", PillKind.Accent)
        }

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ZoomTheme.dimens.rCard))
                .background(c.well)
                .padding(14.dp),
        ) {
            BasicText(
                notes,
                style = ZoomType.subhead.copy(color = c.text),
            )
        }

        if (state.downloading || state.awaitingInstallPermission || state.readyApkPath.isNotBlank() || state.error.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
        }

        when {
            state.downloading -> {
                val fraction = (state.progressPercent.coerceIn(0, 100)) / 100f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(c.card2),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fraction)
                            .clip(CircleShape)
                            .background(c.live),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "正在下载并校验安装包…",
                        style = ZoomType.caption.copy(color = c.text2),
                    )
                    val progressText = if (state.totalBytes > 0L) {
                        "${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)}"
                    } else {
                        formatBytes(state.downloadedBytes)
                    }
                    BasicText(
                        progressText,
                        style = ZoomType.caption.num().copy(color = c.text2),
                    )
                }
            }
            state.awaitingInstallPermission -> {
                BasicText(
                    "安装包已校验通过，开启「允许安装未知应用」后即可继续安装",
                    style = ZoomType.caption.copy(color = c.attn),
                )
            }
            state.readyApkPath.isNotBlank() -> {
                BasicText(
                    "安装包已下载并通过 SHA-256 校验，点击下方按钮立即安装",
                    style = ZoomType.caption.copy(color = c.positive),
                )
            }
            state.error.isNotBlank() -> {
                BasicText(
                    state.error,
                    style = ZoomType.caption.copy(color = c.alert),
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (state.downloading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ZoomButton(
                    text = "后台下载",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Secondary,
                    small = true,
                )
                ZoomButton(
                    text = "取消下载",
                    onClick = onCancelDownload,
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Quiet,
                    small = true,
                )
            }
        } else {
            val primaryText = when {
                state.readyApkPath.isNotBlank() -> "立即安装 ${info.tagName}"
                state.error.isNotBlank() -> "重试下载"
                else -> "立即更新"
            }
            ZoomButton(
                text = primaryText,
                onClick = onConfirm,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ZoomButton(
                    text = "稍后",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Secondary,
                    small = true,
                )
                ZoomButton(
                    text = "浏览器下载",
                    onClick = { runCatching { uriHandler.openUri(info.htmlUrl) } },
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Secondary,
                    small = true,
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "忽略此版本自动提醒",
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onIgnore,
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    style = ZoomType.caption.copy(color = c.text3),
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.ROOT, "%.1f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
