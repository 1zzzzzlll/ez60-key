package net.neet.zoom.ui.memberday

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.designsystem.component.PillKind
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomCard
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomInput
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.component.ZoomPill
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.model.MemberDayItem
import net.neet.zoom.core.model.MemberDayWatch
import net.neet.zoom.ui.util.RemoteImage

@Composable
fun MemberDayListScreen(
    state: MemberDayListUi,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar("会员日", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 28.dp)) {
            if (state.loading && state.items.isEmpty()) {
                item {
                    BasicText("正在读取…", style = ZoomType.subhead.copy(color = c.text2))
                }
            }
            state.error?.let { err ->
                item {
                    BasicText(err, style = ZoomType.subhead.copy(color = c.alert))
                    Spacer(Modifier.height(10.dp))
                    ZoomButton("重试", onRetry, style = ZoomButtonStyle.Secondary)
                }
            }
            items(state.items, key = { it.id }) { item ->
                val id = item.id
                Spacer(Modifier.height(10.dp))
                MemberDayRow(item) { onOpen(id) }
            }
            state.items.firstOrNull()?.period?.let { period ->
                item {
                    BasicText("最新第 $period 期", style = ZoomType.subhead.copy(color = c.text3))
                }
            }
            if (!state.loading && state.items.isEmpty() && state.error == null) {
                item {
                    BasicText("还没有会员日活动", style = ZoomType.subhead.copy(color = c.text2))
                }
            }
        }
    }
}

@Composable
private fun MemberDayRow(item: MemberDayItem, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    ZoomCard(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteImage(
                item.imageUrl,
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(ZoomTheme.dimens.rCtl)),
                placeholder = "图",
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    item.title.ifBlank { "会员日" },
                    style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                )
                if (item.dateLine.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    BasicText(item.dateLine, style = ZoomType.caption.copy(color = c.text2))
                }
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(item)
        }
    }
}

@Composable
fun MemberDayDetailScreen(
    id: String,
    state: MemberDayDetailUi,
    onBind: (String) -> Unit,
    onBack: () -> Unit,
    onField: (String, String) -> Unit,
    onEnroll: () -> Unit,
    onDismissCalendar: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    LaunchedEffect(id) { onBind(id) }
    val calLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) {
            when (val r = CalendarReminder.insert(context, state.item ?: return@rememberLauncherForActivityResult)) {
                is Outcome.Ok -> onToast("已加入日历")
                is Outcome.Err -> onToast(r.message)
            }
        } else {
            when (val r = CalendarReminder.insertViaIntent(context, state.item ?: return@rememberLauncherForActivityResult)) {
                is Outcome.Ok -> onToast("打开系统日历")
                is Outcome.Err -> onToast(r.message)
            }
        }
        onDismissCalendar()
    }
    val requestCalendar = {
        val item = state.item
        if (item == null) {
            onToast("还没读到活动")
        } else {
            val need = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            val ok = need.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
            if (ok) {
                when (val r = CalendarReminder.insert(context, item)) {
                    is Outcome.Ok -> onToast("已加入日历")
                    is Outcome.Err -> onToast(r.message)
                }
                onDismissCalendar()
            } else {
                calLauncher.launch(need)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ZoomNavBar(state.item?.periodLabel?.ifBlank { "会员日" } ?: "会员日", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 20.dp)) {
            if (state.loading && state.item == null) {
                item { BasicText("正在读取…", style = ZoomType.subhead.copy(color = c.text2)) }
            }
            state.error?.let { err ->
                item { BasicText(err, style = ZoomType.subhead.copy(color = c.alert)) }
            }
            state.item?.let { item ->
                item {
                    ZoomCard(padding = PaddingValues(0.dp)) {
                        RemoteImage(
                            item.imageUrl,
                            Modifier.fillMaxWidth(),
                            contentScale = ContentScale.FillWidth,
                            placeholder = "海报",
                            matchAspect = true,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    ZoomCard {
                        BasicText(
                            item.title,
                            style = ZoomType.headline.copy(color = c.text),
                        )
                        if (item.dateLine.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            BasicText(item.dateLine, style = ZoomType.subhead.copy(color = c.text2))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(item)
                            if (item.registerNum > 0) {
                                Spacer(Modifier.width(8.dp))
                                BasicText(
                                    "${item.registerNum} 人报名",
                                    style = ZoomType.caption.copy(color = c.text3),
                                )
                            }
                        }
                    }
                }
                val visibleFields = state.fields.filter { !it.nested }
                if (visibleFields.isNotEmpty() && !item.entered && item.canEnter) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        ZoomCard {
                            BasicText("报名信息", style = ZoomType.caption.copy(color = c.text2))
                            visibleFields.forEach { field ->
                                Spacer(Modifier.height(10.dp))
                                BasicText(field.fieldName, style = ZoomType.subhead.copy(color = c.text))
                                Spacer(Modifier.height(6.dp))
                                ZoomInput(
                                    value = field.value,
                                    onValueChange = { onField(field.id, it) },
                                    placeholder = field.fieldName,
                                )
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(10.dp))
                    BasicText(
                        "开抢请到跃马星空商城。zoom 只负责报名和提醒。",
                        style = ZoomType.caption.copy(color = c.text3),
                    )
                }
            }
        }
        state.item?.let { item ->
            val enrollLabel = when {
                item.entered -> "已报名"
                item.enrollPending -> "未开始"
                item.enrollEnded && !item.canEnter -> "已结束"
                state.enrolling -> "报名中…"
                else -> "报名"
            }
            val enrollEnabled = !item.entered && !item.enrollPending &&
                !(item.enrollEnded && !item.canEnter) && !state.enrolling
            val hasCalendar = CalendarReminder.startMillis(item) != null
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp, 10.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZoomButton(
                    enrollLabel,
                    onClick = onEnroll,
                    enabled = enrollEnabled,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (hasCalendar) {
                    ZoomButton(
                        "日历",
                        onClick = requestCalendar,
                        style = ZoomButtonStyle.Secondary,
                        icon = ZoomIcons.Calendar,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
    if (state.askCalendar) {
        ZoomDialog(onDismiss = onDismissCalendar) {
            BasicText("报名成功", style = ZoomType.headline.copy(color = c.text))
            Spacer(Modifier.height(6.dp))
            BasicText(
                "要不要加一条日历提醒，到点去跃马星空开抢？",
                style = ZoomType.subhead.copy(color = c.text2),
            )
            Spacer(Modifier.height(16.dp))
            ZoomButton("加入日历", onClick = requestCalendar)
            Spacer(Modifier.height(8.dp))
            ZoomButton("不用了", onClick = onDismissCalendar, style = ZoomButtonStyle.Quiet)
        }
    }
}

@Composable
private fun StatusPill(item: MemberDayItem) {
    val (text, kind) = when {
        item.entered -> "已报名" to PillKind.Accent
        item.canEnter -> "报名中" to PillKind.Accent
        item.enrollPending -> "未开始" to PillKind.Neutral
        item.enrollEnded -> "已结束" to PillKind.Neutral
        item.registerStatus.isNotBlank() -> item.registerStatus to PillKind.Neutral
        else -> "活动" to PillKind.Neutral
    }
    ZoomPill(text, kind)
}

@Composable
fun MemberDayOfferDialog(
    watch: MemberDayWatch,
    onLook: () -> Unit,
    onLater: () -> Unit,
) {
    val c = ZoomTheme.colors
    val body = if (watch.canEnter && !watch.entered) {
        "打开就能报名，别错过这一期。"
    } else {
        "活动已经上架，报名开始后再来填表。"
    }
    ZoomDialog(onDismiss = onLater) {
        BasicText("会员日", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            watch.alertLine,
            style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(8.dp))
        BasicText(body, style = ZoomType.subhead.copy(color = c.text2))
        if (watch.title.isNotBlank() && watch.title != watch.alertLine) {
            Spacer(Modifier.height(8.dp))
            BasicText(watch.title, style = ZoomType.subhead.copy(color = c.text3))
        }
        Spacer(Modifier.height(16.dp))
        ZoomButton("去看看", onClick = onLook, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        ZoomButton("稍后", onClick = onLater, modifier = Modifier.fillMaxWidth(), style = ZoomButtonStyle.Quiet)
    }
}
