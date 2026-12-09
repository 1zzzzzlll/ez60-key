package net.neet.zoom.ui.ota

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.OtaInfo

/**
 * 只读的 OTA 状态页。没有「立即升级」按钮：安装确认在车机上做，
 * 手机上误触一下就开始刷固件不是个好设计，安装确认应留在车端。
 */
@Composable
fun OtaScreen(
    ota: OtaInfo,
    loading: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("系统升级", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item {
                ZoomCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.fillMaxWidth(0.72f)) {
                            BasicText(
                                "车机版本",
                                style = ZoomType.caption.copy(color = c.text2),
                            )
                            Spacer(Modifier.height(4.dp))
                            BasicText(
                                if (ota.loaded) ota.versionLine else "读取中…",
                                style = ZoomType.headline.copy(color = c.text),
                            )
                        }
                        Spacer(Modifier.fillMaxWidth(0.06f))
                        if (ota.loaded) {
                            ZoomPill(
                                if (ota.hasUpdate) "有新版本" else "已是最新",
                                if (ota.hasUpdate) PillKind.Accent else PillKind.Neutral,
                            )
                        }
                    }
                    if (ota.progressText.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Progress(ota)
                    }
                    Spacer(Modifier.height(14.dp))
                    ZoomButton(
                        text = if (loading) "查询中…" else "重新查询",
                        onClick = onRefresh,
                        modifier = Modifier.fillMaxWidth(),
                        style = ZoomButtonStyle.Secondary,
                        enabled = !loading,
                    )
                }
            }
            if (ota.versionDetail.isNotBlank()) {
                item { ZoomSection("本次更新") }
                item {
                    ZoomCard {
                        BasicText(
                            ota.versionDetail,
                            style = ZoomType.subhead.copy(color = c.text2, lineHeight = 20.sp),
                        )
                    }
                }
            }
            item { ZoomSection("详情") }
            item {
                ZoomCard(padding = PaddingValues(16.dp, 6.dp, 16.dp, 14.dp)) {
                    listOf(
                        "当前版本" to ota.currentVersion,
                        "目标版本" to ota.targetVersion,
                        "安装状态" to ota.installStatus,
                        "回滚状态" to ota.rollbackStatus,
                        "预约时间" to ota.newUpgradeTime.ifBlank { ota.upgradeTime },
                        "预计耗时" to ota.totalInstallMinutes?.let { "$it 分钟" }.orEmpty(),
                        "安装包大小" to ota.fileSize,
                        "上次指令结果" to ota.latestCmdResult,
                        "任务号" to ota.taskId,
                    ).forEach { (k, v) ->
                        if (v.isNotBlank()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                BasicText(
                                    k,
                                    Modifier.fillMaxWidth(0.4f),
                                    style = ZoomType.subhead.copy(color = c.text3),
                                )
                                BasicText(
                                    v,
                                    style = ZoomType.subhead.copy(color = c.text),
                                )
                            }
                            Spacer(Modifier.height(11.dp))
                        }
                    }
                    BasicText(
                        "升级的开始与确认都在车机上完成，App 只做查询。",
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                }
            }
        }
    }
}

@Composable
private fun Progress(ota: OtaInfo) {
    val c = ZoomTheme.colors
    val raw = if (ota.rollingBack) ota.rollbackProgress else ota.installProgress
    val pct = (raw.filter { it.isDigit() }.toIntOrNull() ?: 0).coerceIn(0, 100)
    Column {
        BasicText(ota.progressText, style = ZoomType.subhead.copy(color = c.ink, fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(c.card2),
        ) {
            if (pct > 0) {
                Box(
                    Modifier
                        .fillMaxWidth(pct / 100f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.live),
                )
            }
        }
    }
}
