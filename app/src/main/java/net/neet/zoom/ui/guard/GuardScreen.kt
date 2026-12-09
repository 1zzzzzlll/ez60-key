package net.neet.zoom.ui.guard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.ZoomSegment
import net.neet.zoom.core.designsystem.component.ZoomSwitch
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.VehicleSnapshot

@Composable
fun GuardScreen(
    vehicle: VehicleSnapshot,
    onBack: () -> Unit,
    onCmd: (ControlCmd) -> Unit,
    onSentryAuto: (Boolean) -> Unit,
    onSentryLv: (Int) -> Unit,
    onSentry: (Boolean) -> Unit,
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("停车守卫", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            item {
                ZoomCard(padding = PaddingValues(12.dp)) {
                    BasicText(vehicle.address, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ZoomButton("寻车", { onCmd(ControlCmd.RemoteSearchCar) }, Modifier.weight(1f), ZoomButtonStyle.Secondary, small = true, icon = ZoomIcons.Find)
                        ZoomButton("闪灯", { onCmd(ControlCmd.FlashLight) }, Modifier.weight(1f), ZoomButtonStyle.Secondary, small = true, icon = ZoomIcons.Flash)
                    }
                    Spacer(Modifier.height(8.dp))
                    ZoomButton("鸣笛", { onCmd(ControlCmd.Whistle) }, Modifier.fillMaxWidth(), ZoomButtonStyle.Secondary, small = true, icon = ZoomIcons.Horn)
                }
            }
            item { ZoomSection("哨兵模式") }
            item {
                ZoomCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BasicText("哨兵模式", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            BasicText(if (vehicle.sentry == 1) "守护中" else "已关闭", style = ZoomType.caption.copy(color = c.text2))
                        }
                        ZoomSwitch(vehicle.sentry == 1) { onSentry(vehicle.sentry != 1) }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            BasicText("锁车后自动开启", style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            BasicText("锁车回执成功后自动补发哨兵指令", style = ZoomType.caption.copy(color = c.text2))
                        }
                        ZoomSwitch(vehicle.sentryAuto == 1) { onSentryAuto(vehicle.sentryAuto != 1) }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText("灵敏度", Modifier.weight(1f), style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        ZoomSegment(listOf("低", "中", "高"), vehicle.sentryLv, Modifier.weight(1f), onSentryLv)
                    }
                }
            }
        }
    }
}
