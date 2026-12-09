package net.neet.zoom.ui.misc

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.AlertItem
import net.neet.zoom.core.model.AlertRule
import net.neet.zoom.core.model.AlertTarget

@Composable
fun NotifyScreen(
    alerts: List<AlertItem>,
    rules: Set<AlertRule>,
    onBack: () -> Unit,
    onToggleRule: (AlertRule, Boolean) -> Unit,
    onClear: () -> Unit,
    memberDayNotify: Boolean = true,
    onMemberDayNotify: (Boolean) -> Unit = {},
    onOpen: (AlertTarget) -> Unit = {},
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("提醒", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item { ZoomSection("规则") }
            item {
                ZoomCard(padding = PaddingValues(12.dp)) {
                    AlertRule.entries.forEachIndexed { i, rule ->
                        ZoomListRow(
                            rule.label,
                            rule.desc,
                            divider = i != 0,
                            showChevron = false,
                            trailing = {
                                ZoomSwitch(rule in rules) { onToggleRule(rule, rule !in rules) }
                            },
                        )
                    }
                    ZoomListRow(
                        "新会员日",
                        "新一期上架或开放报名时发送通知",
                        showChevron = false,
                        trailing = {
                            ZoomSwitch(memberDayNotify) { onMemberDayNotify(!memberDayNotify) }
                        },
                    )
                }
            }
            item { ZoomSection("记录", if (alerts.isEmpty()) null else "清空", onClear.takeIf { alerts.isNotEmpty() }) }
            item {
                if (alerts.isEmpty()) {
                    ZoomCard {
                        BasicText("还没有提醒记录", style = ZoomType.subhead.copy(color = c.text2))
                    }
                } else {
                    ZoomCard(padding = PaddingValues(12.dp)) {
                        alerts.forEachIndexed { i, item ->
                            ZoomListRow(
                                item.title,
                                item.body,
                                divider = i != 0,
                                showChevron = false,
                                trailing = {
                                    BasicText(item.at, style = ZoomType.caption.copy(color = c.text3))
                                },
                                onClick = { onOpen(item.rule.target) },
                            )
                        }
                    }
                }
            }
        }
    }
}
