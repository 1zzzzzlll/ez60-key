package net.neet.zoom.wear.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PagerScaffoldDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.flow.first
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudStage
import net.neet.zoom.core.model.HudState

private const val MainPageCount = 3

@Composable
internal fun MainScreen(state: WatchUiState, vm: WatchViewModel) {
    val pagerState = rememberPagerState(pageCount = { MainPageCount })
    var editingTitle by rememberSaveable { mutableStateOf(false) }
    var keepPages by remember(pagerState) { mutableStateOf(false) }
    LaunchedEffect(state.tilePage) {
        val page = state.tilePage ?: return@LaunchedEffect
        editingTitle = false
        pagerState.scrollToPage(page)
        vm.onTilePageShown()
    }
    LaunchedEffect(pagerState) {
        // 首屏只加载当前页；完成第一次翻页后再保留三个固定页面。
        snapshotFlow { pagerState.settledPage }.first { it != 0 }
        keepPages = true
    }
    if (editingTitle) {
        CarTitleEditor(
            initialTitle = vm.customCarTitle.value,
            defaultTitle = defaultCarTitle(state.session),
            onSave = {
                vm.saveCarTitle(it)
                editingTitle = false
            },
            onCancel = { editingTitle = false },
        )
        return
    }

    HorizontalPagerScaffold(pagerState = pagerState) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = if (keepPages) MainPageCount - 1 else 0,
            flingBehavior = PagerScaffoldDefaults.snapWithSpringFlingBehavior(state = pagerState),
            // 不设的话表圈和表冠的转动会留给页内内容，不会翻页。
            rotaryScrollableBehavior = RotaryScrollableDefaults.snapBehavior(pagerState = pagerState),
        ) { page ->
            // 横向位移已经提供翻页动效，滑动期间不再额外缩放、遮罩页面。
            when (page) {
                0 -> CarPage(state, vm, onEditTitle = { editingTitle = true })
                1 -> ClimatePage(state, vm)
                else -> BodyPage(state, vm)
            }
        }
    }
}

// 这一页不给顶部的时间留位置，从表盘上沿开始排，这样车锁按钮才不会被底部的页码挡住。
@Composable
private fun CarPage(state: WatchUiState, vm: WatchViewModel, onEditTitle: () -> Unit) {
    val locked = state.vehicle.doorsLocked
    val customTitle by vm.customCarTitle.collectAsStateWithLifecycle()
    WatchPage {
        WatchIcon(WatchIcons.Car, 28.dp)
        Text(
            text = customTitle.ifBlank { defaultCarTitle(state.session) },
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    onClick(label = "编辑车名") {
                        onEditTitle()
                        true
                    }
                }
                .combinedClickable(
                    onClick = {},
                    onLongClickLabel = "编辑车名",
                    onLongClick = onEditTitle,
                    onDoubleClick = onEditTitle,
                ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        StatusLine(state, onClick = vm::refreshNow)
        WatchText(channelText(state, vm.now()), size = WatchTextSize.Small, color = watchMutedColor())
        WatchActionButton(
            label = if (locked) "解锁" else "锁车",
            onClick = vm::toggleLock,
            icon = if (locked) WatchIcons.Unlock else WatchIcons.Lock,
            modifier = Modifier
                .padding(top = 4.dp)
                .heightIn(min = 72.dp),
            active = true,
            textStyle = MaterialTheme.typography.titleMedium,
            iconSize = 32.dp,
        )
    }
}

@Composable
private fun StatusLine(state: WatchUiState, onClick: () -> Unit) {
    val message = state.notice.ifBlank { state.keyError }
    Box(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (state.hud.running || message.isNotBlank()) {
            NoticeLine(state)
        } else {
            WatchText(
                "${lockText(state.vehicle)} · ${airText(state.vehicle)} · ${trunkText(state.vehicle)}",
                size = WatchTextSize.Small,
            )
        }
    }
}

@Composable
private fun ClimatePage(state: WatchUiState, vm: WatchViewModel) {
    val airOn = state.vehicle.airOn
    WatchPage(modifier = Modifier.belowTimeText()) {
        PageTitle("空调")
        PageNotice(state)
        PageGap()
        WatchActionButton(
            label = "空调",
            onClick = { if (airOn) vm.onTap(ControlRequest(ControlCmd.CloseAir)) else vm.openAir() },
            icon = WatchIcons.Air,
            active = airOn,
            secondaryLabel = if (airOn) "已开启 · ${state.airTempDraft}°C" else "已关闭",
        )
        PageGap(8)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.bumpTemp(-1) }, modifier = Modifier.size(52.dp)) {
                Icon(WatchIcons.Minus, contentDescription = "降低温度", modifier = Modifier.size(28.dp))
            }
            Text(
                text = "${state.airTempDraft}°C",
                modifier = Modifier.padding(horizontal = 6.dp),
                style = MaterialTheme.typography.displaySmall,
            )
            IconButton(onClick = { vm.bumpTemp(1) }, modifier = Modifier.size(52.dp)) {
                Icon(WatchIcons.Plus, contentDescription = "升高温度", modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun BodyPage(state: WatchUiState, vm: WatchViewModel) {
    val trunkOpen = state.vehicle.trunkOpen
    val sentryOn = state.vehicle.sentry == 1
    WatchPage(modifier = Modifier.belowTimeText()) {
        PageTitle("车身")
        PageNotice(state)
        PageGap()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WatchTile(
                label = if (trunkOpen) "关尾门" else "开尾门",
                onClick = vm::toggleTrunk,
                onLongClick = if (trunkOpen) null else ({ vm.openTrunk() }),
                icon = WatchIcons.Trunk,
                modifier = Modifier.weight(1f),
            )
            WatchTile(
                label = "寻车",
                onClick = { vm.onTap(ControlRequest(ControlCmd.RemoteSearchCar)) },
                icon = WatchIcons.Find,
                modifier = Modifier.weight(1f),
            )
        }
        PageGap(8)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WatchTile(
                label = "哨兵",
                onClick = vm::toggleSentry,
                icon = WatchIcons.Shield,
                modifier = Modifier.weight(1f),
                active = sentryOn,
            )
            WatchTile(label = "设置", onClick = vm::openSettings, icon = WatchIcons.Gear, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PageTitle(text: String) {
    WatchText(text, size = WatchTextSize.Small, color = watchMutedColor())
}

@Composable
private fun PageNotice(state: WatchUiState) {
    if (state.hud.running || state.notice.isNotBlank() || state.keyError.isNotBlank()) {
        NoticeLine(state)
    }
}

@Composable
private fun PageGap(height: Int = 4) {
    Spacer(Modifier.height(height.dp))
}

// 顶部的时间占一行。内容多到需要滚动的页面从时间下方开始，第一行才不会压在时间上。
private fun Modifier.belowTimeText(): Modifier = padding(top = 14.dp)

@Composable
internal fun NoticeLine(state: WatchUiState) {
    if (state.hud.running) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WatchProgress()
            Spacer(Modifier.width(8.dp))
            WatchText(stageText(state.hud), size = WatchTextSize.Small)
        }
    } else {
        val text = state.notice.ifBlank { state.keyError }
        if (text.isNotBlank()) {
            WatchText(text, size = WatchTextSize.Small, color = watchErrorColor())
        }
    }
}

internal fun stageText(hud: HudState): String {
    if (hud.waiting) return "等待上一条指令"
    return when (hud.stage) {
        HudStage.Wake -> "查找车辆"
        HudStage.Auth -> "数字钥匙鉴权"
        HudStage.Send -> "已下发"
        HudStage.Ack -> "车辆已执行"
    }
}
