package net.neet.zoom.ui.trips

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomIconButton
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomSection
import net.neet.zoom.core.designsystem.component.zoomPanePadding
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.Trip
import net.neet.zoom.core.model.byMonth
import net.neet.zoom.core.model.km1
import net.neet.zoom.core.model.monthLabel
import net.neet.zoom.core.model.summarize
import net.neet.zoom.data.TripStore

@Composable
fun TripsScreen(
    trips: List<Trip>,
    batteryKwh: Double,
    onBack: () -> Unit,
    onClear: () -> Unit,
    liveTrip: Trip? = null,
) {
    val c = ZoomTheme.colors
    val hasAny = trips.isNotEmpty() || liveTrip != null
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("行程记录", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            if (!hasAny) {
                item {
                    ZoomCard {
                        BasicText("还没有行程", style = ZoomType.subhead.copy(color = c.text2))
                    }
                }
            } else {
                if (liveTrip != null) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        ZoomSection("进行中")
                    }
                    item {
                        LiveTripCard(liveTrip, batteryKwh)
                        Spacer(Modifier.height(8.dp))
                        BasicText(
                            "停车下电后等车况补齐再结束，静止 ${TripStore.IDLE_MS / 60_000L} 分钟也会结束",
                            style = ZoomType.caption.copy(color = c.text2),
                        )
                    }
                }
                if (trips.isNotEmpty()) {
                    val total = trips.summarize()
                    item {
                        Spacer(Modifier.height(12.dp))
                        ZoomCard {
                            Row {
                                Metric("总里程", "${total.km.km1()} km")
                                Spacer(Modifier.size(22.dp))
                                Metric("段数", "${total.count}")
                                total.kwhPer100km(batteryKwh)?.let {
                                    Spacer(Modifier.size(22.dp))
                                    Metric("电耗", "${it.km1()} kWh/100km")
                                }
                            }
                        }
                    }
                }
                trips.byMonth().forEach { (key, list) ->
                    item { ZoomSection(monthLabel(key), "清空", onClear) }
                    items(list) { trip ->
                        TripRow(trip, batteryKwh)
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ReportScreen(
    trips: List<Trip>,
    batteryKwh: Double,
    noteSeen: Boolean,
    onDismissNote: () -> Unit,
    onBack: () -> Unit,
) {
    val c = ZoomTheme.colors
    val months = trips.byMonth().toList()
    var how by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("用车月报", onBack) {
            ZoomIconButton(ZoomIcons.Info, { how = true }, round = true)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = zoomPanePadding(tabs = false)) {
            if (!noteSeen) {
                item { ReportNote(onMore = { how = true }, onClose = onDismissNote) }
            }
            if (months.isEmpty()) {
                item {
                    ZoomCard {
                        BasicText("还没有可统计的行程", style = ZoomType.subhead.copy(color = c.text2))
                    }
                }
            } else {
                months.forEach { (key, list) ->
                    item { ZoomSection(monthLabel(key)) }
                    item {
                        val s = list.summarize()
                        ZoomCard {
                            Row {
                                Metric("里程", "${s.km.km1()} km")
                                Spacer(Modifier.size(22.dp))
                                Metric("次数", "${s.count}")
                                Spacer(Modifier.size(22.dp))
                                Metric("单次均值", "${s.avgKm.km1()} km")
                            }
                            Spacer(Modifier.height(14.dp))
                            Row {
                                Metric("累计用时", "${s.minutes / 60} 小时")
                                s.kwh(batteryKwh)?.let {
                                    Spacer(Modifier.size(22.dp))
                                    Metric("耗电", "${it.km1()} kWh")
                                }
                                s.kwhPer100km(batteryKwh)?.let {
                                    Spacer(Modifier.size(22.dp))
                                    Metric("百公里", "${it.km1()} kWh")
                                }
                            }
                            if (batteryKwh <= 0) {
                                Spacer(Modifier.height(12.dp))
                                BasicText(
                                    "在能量页填一次电池容量，这里就能算出电耗。",
                                    style = ZoomType.caption.copy(color = c.text3),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (how) ReportHowSheet(onDismiss = { how = false })
}

@Composable
private fun LiveTripCard(trip: Trip, batteryKwh: Double) {
    val c = ZoomTheme.colors
    ZoomCard(padding = PaddingValues(14.dp, 12.dp)) {
        BasicText(
            "从 ${trip.dateText} 开始",
            style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Metric("已开", "${trip.km.km1()} km")
            Spacer(Modifier.size(20.dp))
            Metric("用时", trip.durationText)
            if (trip.socUsed > 0) {
                Spacer(Modifier.size(20.dp))
                Metric("电量", "-${trip.socUsed}%")
            }
            trip.kwhPer100km(batteryKwh)?.let {
                Spacer(Modifier.size(20.dp))
                Metric("百公里", "${it.km1()} kWh")
            }
        }
    }
}

@Composable
private fun TripRow(trip: Trip, batteryKwh: Double) {
    val c = ZoomTheme.colors
    ZoomCard(padding = PaddingValues(14.dp, 12.dp)) {
        BasicText(
            "${trip.dateText} – ${trip.endText}",
            style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Metric("里程", "${trip.km.km1()} km")
            Spacer(Modifier.size(20.dp))
            Metric("用时", trip.durationText)
            if (trip.socUsed > 0) {
                Spacer(Modifier.size(20.dp))
                Metric("电量", "-${trip.socUsed}%")
            }
            trip.kwhPer100km(batteryKwh)?.let {
                Spacer(Modifier.size(20.dp))
                Metric("百公里", "${it.km1()} kWh")
            }
        }
    }
}

@Composable
private fun Metric(k: String, v: String) {
    val c = ZoomTheme.colors
    Column {
        BasicText(k, style = ZoomType.caption.copy(color = c.text2))
        Spacer(Modifier.height(2.dp))
        BasicText(v, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
    }
}
