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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.zoomClickable
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.widget.WidgetPinner
import net.neet.zoom.widget.WidgetPinner.State
import net.neet.zoom.widget.renderWidget
import kotlin.math.min

/**
 * 「我的 → 桌面小组件」弹窗。点一张卡就发添加请求，结果就地显示在下面：
 * 等待桌面确认 / 已添加 / 桌面没响应（附引导）/ 缺「桌面快捷方式」权限（附引导）。
 * 状态都在 [WidgetPinner] 里，这里只负责画和把窗口焦点变化转给它。
 */
@Composable
fun WidgetPickerDialog(onDismiss: () -> Unit) {
    val c = ZoomTheme.colors
    val context = LocalContext.current
    val state by WidgetPinner.state.collectAsState()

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
            "小组件显示的是 App 最近一次拉到的车况，点刷新才会向车辆请求。锁屏状态下解锁类操作会先要求解锁手机。",
            style = ZoomType.caption.copy(color = c.text3),
        )
        Spacer(Modifier.height(8.dp))
        Column(Modifier.animateContentSize()) {
            WidgetOption(
                wide = false,
                title = "2×2 电量卡",
                subtitle = "电量 · 续航 · 锁车状态 · 刷新",
                waiting = state == State.Waiting(false),
                divider = false,
                onClick = { pick(false) },
            )
            WidgetOption(
                wide = true,
                title = "4×2 控车卡",
                subtitle = "上面这些 + 锁车 / 解锁 / 寻车",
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
        }
    }
}

@Composable
private fun WidgetOption(
    wide: Boolean,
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
            WidgetThumb(wide)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(title, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1)
                Spacer(Modifier.height(2.dp))
                BasicText(
                    if (waiting) "等待桌面确认…" else subtitle,
                    style = ZoomType.footnote.copy(color = c.text2, fontWeight = FontWeight.Normal),
                    maxLines = 1,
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
 * 和桌面上看到的是同一份布局、同一套配色。
 */
@Composable
private fun WidgetThumb(wide: Boolean) {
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
            factory = { ctx ->
                val host = FrameLayout(ctx)
                host.addView(renderWidget(ctx, wide, interactive = false).apply(ctx, host))
                host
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
