package net.neet.zoom.ui.widget

import android.widget.FrameLayout
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.component.zoomClickable
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.widget.WidgetPinner
import net.neet.zoom.widget.WidgetPinner.State
import net.neet.zoom.widget.renderWidget
import kotlin.math.min

/**
 * 「我的 → 桌面小组件」弹窗。点一张卡就发添加请求，下方可实时自定义 4×2 控车卡按钮。
 * 窗口焦点变化由这里喂给 [WidgetPinner]，用来判定桌面是否弹出了添加确认框。
 */
@Composable
fun WidgetPickerDialog(
    buttons: List<WidgetButton> = WidgetButton.Default,
    features: CarFeatures = CarFeatures.Empty,
    onSaveButtons: (List<WidgetButton>) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    val state by WidgetPinner.state.collectAsState()
    val activeButtons = remember(buttons) { WidgetButton.normalize(buttons) }

    DisposableEffect(Unit) {
        WidgetPinner.reset()
        onDispose { WidgetPinner.reset() }
    }
    // 桌面的确认框会把焦点拿走；回来时 WidgetPinner 据此判断有没有响应、权限是不是刚开好。
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { WidgetPinner.onWindowFocus(context, focused) }

    val pick = { wide: Boolean ->
        if ((state as? State.Waiting)?.wide != wide) WidgetPinner.request(context, wide)
    }

    ZoomDialog(onDismiss = onDismiss) {
        BasicText("桌面小组件", style = ZoomType.headline.copy(color = c.text))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "小组件优先显示最近同步的车况；点击车锁等开关按钮会先核对最新状态，锁屏下解锁类操作会要求先解锁手机。",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.animateContentSize()) {
            WidgetOption(
                wide = false,
                buttons = activeButtons,
                title = "2×2 电量卡",
                subtitle = "电量 · 纯电/燃油续航 · 锁车状态 · 刷新",
                waiting = state == State.Waiting(false),
                divider = false,
                onClick = { pick(false) },
            )
            WidgetOption(
                wide = true,
                buttons = activeButtons,
                title = "4×2 控车卡",
                subtitle = activeButtons.joinToString(" · ") { it.title },
                waiting = state == State.Waiting(true),
                divider = true,
                onClick = { pick(true) },
            )
            when (state) {
                is State.NeedPermission -> {
                    PinStatus(ok = false, head = "需要先打开「桌面快捷方式」权限", tail = "")
                    PinGuide(permissionStep = true)
                }
                is State.NoResponse -> {
                    PinStatus(ok = false, head = "桌面没有响应", tail = "，添加请求可能被系统拦截了。")
                    PinGuide(permissionStep = WidgetPinner.isMiui)
                }
                is State.Cancelled -> {
                    PinStatus(ok = false, head = "没有添加", tail = "。如果是误点了取消，再点一次上面的卡片就行。")
                }
                is State.Unsupported -> {
                    PinStatus(ok = false, head = "当前桌面不支持一键添加", tail = "，可以按下面的方法手动加。")
                    PinGuide(permissionStep = false)
                }
                is State.Added -> PinStatus(ok = true, head = "已添加到桌面", tail = "，回桌面就能看到。")
                State.Idle, is State.Waiting -> Unit
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            Spacer(Modifier.height(12.dp))
            WidgetButtonCustomizer(
                buttons = activeButtons,
                features = features,
                onSaveButtons = onSaveButtons,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetButtonCustomizer(
    buttons: List<WidgetButton>,
    features: CarFeatures,
    onSaveButtons: (List<WidgetButton>) -> Unit,
) {
    val c = ZoomTheme.colors
    var replacingIndex by remember { mutableStateOf<Int?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(buttons.size) {
        if (replacingIndex != null && replacingIndex !in buttons.indices) {
            replacingIndex = null
        }
    }
    val candidates = remember(features) { WidgetButton.available(features) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "控车卡按钮（${buttons.size}/${WidgetButton.MAX_COUNT}）",
                modifier = Modifier.weight(1f),
                style = ZoomType.subhead.num().copy(color = c.text, fontWeight = FontWeight.SemiBold),
            )
            if (buttons != WidgetButton.Default) {
                BasicText(
                    "恢复默认",
                    modifier = Modifier
                        .zoomClickable {
                            replacingIndex = null
                            hint = null
                            onSaveButtons(WidgetButton.Default)
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        BasicText(
            replacingIndex?.let { "点下方动作替换第 ${it + 1} 格，再点该行取消" }
                ?: "点槽位可替换，点下方动作可增删（1~4 个），右侧可调顺序。",
            style = ZoomType.caption.copy(color = if (replacingIndex != null) c.ink else c.text3),
        )
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEachIndexed { index, btn ->
                val selected = replacingIndex == index
                val slotShape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(slotShape)
                        .background(if (selected) c.accentSoft else c.card2)
                        .border(1.dp, if (selected) c.ink.copy(alpha = 0.45f) else c.line, slotShape)
                        .clickable {
                            hint = null
                            replacingIndex = if (selected) null else index
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (selected) c.live else c.well),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "${index + 1}",
                            style = ZoomType.caption.num().copy(
                                color = if (selected) c.onLive else c.text2,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ZoomIcon(
                        btn.composeIcon(),
                        Modifier.size(16.dp),
                        if (selected) c.ink else c.text,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            btn.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                        )
                        BasicText(
                            btn.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = ZoomType.caption.copy(color = c.text3),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    SlotActionText(
                        text = "↑",
                        enabled = index > 0,
                        onClick = {
                            val next = buttons.toMutableList()
                            next[index] = next[index - 1].also { next[index - 1] = next[index] }
                            if (replacingIndex == index) replacingIndex = index - 1
                            else if (replacingIndex == index - 1) replacingIndex = index
                            hint = null
                            onSaveButtons(next)
                        },
                    )
                    Spacer(Modifier.width(4.dp))
                    SlotActionText(
                        text = "↓",
                        enabled = index < buttons.lastIndex,
                        onClick = {
                            val next = buttons.toMutableList()
                            next[index] = next[index + 1].also { next[index + 1] = next[index] }
                            if (replacingIndex == index) replacingIndex = index + 1
                            else if (replacingIndex == index + 1) replacingIndex = index
                            hint = null
                            onSaveButtons(next)
                        },
                    )
                    Spacer(Modifier.width(4.dp))
                    SlotActionIcon(
                        icon = ZoomIcons.Close,
                        enabled = buttons.size > WidgetButton.MIN_COUNT,
                        onClick = {
                            replacingIndex = null
                            hint = null
                            onSaveButtons(buttons.toMutableList().apply { removeAt(index) })
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        BasicText("可用动作", style = ZoomType.caption.copy(color = c.text2))
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            candidates.forEach { btn ->
                val inUse = btn in buttons
                val chipShape = CircleShape
                Row(
                    Modifier
                        .clip(chipShape)
                        .background(if (inUse) c.accentSoft else c.card2)
                        .border(1.dp, if (inUse) c.ink.copy(alpha = 0.42f) else c.line, chipShape)
                        .clickable {
                            val targetIdx = replacingIndex
                            if (targetIdx != null && targetIdx in buttons.indices) {
                                val next = buttons.toMutableList()
                                val existingIdx = next.indexOf(btn)
                                if (existingIdx == targetIdx) {
                                    replacingIndex = null
                                } else if (existingIdx >= 0) {
                                    next[existingIdx] = next[targetIdx]
                                    next[targetIdx] = btn
                                    replacingIndex = null
                                    hint = null
                                    onSaveButtons(next)
                                } else {
                                    next[targetIdx] = btn
                                    replacingIndex = null
                                    hint = null
                                    onSaveButtons(next)
                                }
                            } else if (inUse) {
                                if (buttons.size > WidgetButton.MIN_COUNT) {
                                    hint = null
                                    onSaveButtons(buttons - btn)
                                } else {
                                    hint = "至少保留 1 个快捷按钮"
                                }
                            } else if (buttons.size < WidgetButton.MAX_COUNT) {
                                hint = null
                                onSaveButtons(buttons + btn)
                            } else {
                                hint = "最多放 4 个按钮，请先点上方某格再替换，或移除一个"
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ZoomIcon(
                        btn.composeIcon(),
                        Modifier.size(13.dp),
                        if (inUse) c.ink else c.text2,
                    )
                    Spacer(Modifier.width(5.dp))
                    BasicText(
                        btn.title,
                        style = ZoomType.caption.copy(
                            color = if (inUse) c.ink else c.text,
                            fontWeight = if (inUse) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                    )
                }
            }
        }
        hint?.let { msg ->
            Spacer(Modifier.height(8.dp))
            BasicText(msg, style = ZoomType.caption.copy(color = c.attn))
        }
    }
}

@Composable
private fun SlotActionText(text: String, enabled: Boolean, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(26.dp)
            .zoomChip(c, ZoomTheme.dimens.rXs)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = ZoomType.subhead.copy(color = c.text2))
    }
}

@Composable
private fun SlotActionIcon(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(26.dp)
            .zoomChip(c, ZoomTheme.dimens.rXs)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f },
        contentAlignment = Alignment.Center,
    ) {
        ZoomIcon(icon, Modifier.size(13.dp), c.text2)
    }
}

private fun WidgetButton.composeIcon(): ImageVector = when (this) {
    WidgetButton.LockToggle -> ZoomIcons.Lock
    WidgetButton.AirToggle -> ZoomIcons.Ac
    WidgetButton.FindCar -> ZoomIcons.Find
    WidgetButton.FlashLight -> ZoomIcons.Flash
    WidgetButton.Whistle -> ZoomIcons.Horn
    WidgetButton.WindowToggle -> ZoomIcons.Win
    WidgetButton.WindowSlit -> ZoomIcons.Air
    WidgetButton.TrunkToggle -> ZoomIcons.Trunk
    WidgetButton.SunroofToggle -> ZoomIcons.Roof
    WidgetButton.SentryToggle -> ZoomIcons.Shield
    WidgetButton.FrontDefrost -> ZoomIcons.Defrost
    WidgetButton.RearDefrost -> ZoomIcons.RearDefrost
    WidgetButton.UnlockChargeGun -> ZoomIcons.Pile
}

@Composable
private fun WidgetOption(
    wide: Boolean,
    buttons: List<WidgetButton>,
    title: String,
    subtitle: String,
    waiting: Boolean,
    divider: Boolean,
    onClick: () -> Unit,
) {
    val c = ZoomTheme.colors
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .zoomClickable(onClick = onClick)
                .padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetThumb(wide, buttons)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(title, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1)
                Spacer(Modifier.height(2.dp))
                BasicText(
                    if (waiting) "等待桌面确认…" else subtitle,
                    style = ZoomType.footnote.copy(color = c.text2, fontWeight = FontWeight.Normal),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (waiting) {
                val spin = rememberInfiniteTransition(label = "pin")
                val deg by spin.animateFloat(
                    0f,
                    360f,
                    infiniteRepeatable(tween(800, easing = LinearEasing), RepeatMode.Restart),
                    label = "pinDeg",
                )
                ZoomIcon(ZoomIcons.Sync, Modifier.size(18.dp).rotate(deg), c.text3)
            } else {
                ZoomIcon(ZoomIcons.Chev, Modifier.size(18.dp), c.text3)
            }
        }
    }
}

/**
 * 缩略图直接把真的 RemoteViews 在 App 里 apply 一份，按桌面上的大小排好再整体缩小，
 * 和桌面上看到的是同一份布局、同一套配色、同一组自定义按钮。
 */
@Composable
private fun WidgetThumb(wide: Boolean, buttons: List<WidgetButton>) {
    val c = ZoomTheme.colors
    val w = if (wide) 346.dp else 166.dp
    val h = 170.dp
    val scale = min(THUMB_W.value / w.value, THUMB_H.value / h.value)
    // 原型里的桌面壁纸：两团柔光叠在底色上，让半透明的卡有东西可透。
    val (base, glowA, glowB) = if (c.isDark) {
        Triple(WALL_DARK, WALL_DARK_A, WALL_DARK_B)
    } else {
        Triple(WALL_LIGHT, WALL_LIGHT_A, WALL_LIGHT_B)
    }
    Box(
        Modifier
            .size(THUMB_W, THUMB_H)
            .clip(RoundedCornerShape(ZoomTheme.dimens.rXs))
            .drawBehind {
                drawRect(base)
                drawRect(Brush.radialGradient(listOf(glowA, Color.Transparent), Offset(size.width * 0.2f, 0f), size.width * 0.9f))
                drawRect(Brush.radialGradient(listOf(glowB, Color.Transparent), Offset(size.width, size.height), size.width * 0.8f))
            },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx -> FrameLayout(ctx) },
            update = { host ->
                val renderKey = Triple(wide, buttons, c.isDark)
                if (host.tag != renderKey) {
                    host.tag = renderKey
                    host.removeAllViews()
                    host.addView(
                        renderWidget(host.context, wide, buttons = buttons, interactive = false).apply(host.context, host),
                    )
                }
            },
            modifier = Modifier
                .requiredSize(w, h)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}

@Composable
private fun PinStatus(ok: Boolean, head: String, tail: String) {
    val c = ZoomTheme.colors
    val tone = if (ok) c.positive else c.attn
    val shape = RoundedCornerShape(ZoomTheme.dimens.rCtl)
    Row(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(tone.copy(alpha = 0.12f))
            .border(1.dp, tone.copy(alpha = 0.26f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZoomIcon(if (ok) ZoomIcons.Check else ZoomIcons.Info, Modifier.size(18.dp), tone)
        Spacer(Modifier.width(10.dp))
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(head) }
                append(tail)
            },
            style = ZoomType.subhead.copy(color = c.text),
        )
    }
}

/** 失败引导：小米系先给「开权限」这条路，任何桌面都能走「手动添加」。 */
@Composable
private fun PinGuide(permissionStep: Boolean) {
    val context = LocalContext.current
    Column(Modifier.padding(top = 8.dp)) {
        var n = 1
        if (permissionStep) {
            GuideStep(
                n = n++,
                title = "打开「桌面快捷方式」权限",
                body = "小米 / 红米：点「去开启」→ 其他权限 → 桌面快捷方式 → 始终允许。",
                action = "去开启",
                onAction = { WidgetPinner.openPermissionEditor(context) },
            )
        }
        GuideStep(
            n = n,
            title = if (permissionStep) "或者手动添加" else "手动添加",
            body = "长按桌面空白处 →「添加小组件」→ 搜索「zoom」。",
            divider = permissionStep,
        )
    }
}

@Composable
private fun GuideStep(
    n: Int,
    title: String,
    body: String,
    action: String? = null,
    onAction: () -> Unit = {},
    divider: Boolean = false,
) {
    val c = ZoomTheme.colors
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.padding(top = 1.dp).size(24.dp).clip(CircleShape).background(c.well),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                n.toString(),
                style = ZoomType.footnote.num().copy(color = c.text, fontWeight = FontWeight.Bold),
            )
        }
        Column(Modifier.weight(1f)) {
            BasicText(title, style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.height(2.dp))
            BasicText(body, style = ZoomType.caption.copy(color = c.text2))
        }
        if (action != null) {
            Box(
                Modifier
                    .align(Alignment.CenterVertically)
                    .height(30.dp)
                    .zoomClickable(onClick = onAction)
                    .clip(CircleShape)
                    .background(c.well)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(action, style = ZoomType.footnote.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

private val THUMB_W = 84.dp
private val THUMB_H = 56.dp

/** 预览底下垫的「桌面壁纸」：底色 + 两团柔光。是装饰用的物理色，不跟主题。 */
private val WALL_DARK = Color(0xFF151A24)
private val WALL_DARK_A = Color(0xFF3E4F6E)
private val WALL_DARK_B = Color(0xFF6B4A5E)
private val WALL_LIGHT = Color(0xFFE9EDF3)
private val WALL_LIGHT_A = Color(0xFFC9D8EE)
private val WALL_LIGHT_B = Color(0xFFEBD3DD)
