package net.neet.zoom.core.designsystem.component

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import net.neet.zoom.core.designsystem.theme.ZoomEase
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.withTimeoutOrNull

/** 按下缩到 [scale]，松手回弹。替代默认的灰色按压层。 */
fun Modifier.zoomClickable(
    enabled: Boolean = true,
    scale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) scale else 1f,
        if (pressed) tween(110, easing = ZoomEase) else spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    graphicsLayer { scaleX = s; scaleY = s }
        .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}

/**
 * 与列表滑动协作：抬起且手势未被父级滚动抢走才触发。
 * 长按需在按钮内按满 [holdMillis]，滑动或提前松手都取消。
 */
fun Modifier.zoomPress(
    holdMillis: Long = 0L,
    onHolding: (Boolean) -> Unit = {},
    onTap: () -> Unit,
    onHold: (() -> Unit)? = null,
): Modifier = composed {
    val tap = rememberUpdatedState(onTap)
    val hold = rememberUpdatedState(onHold)
    val holding = rememberUpdatedState(onHolding)
    val haptics = LocalHapticFeedback.current
    val useHold = holdMillis > 0L && onHold != null
    pointerInput(holdMillis, useHold) {
        awaitEachGesture {
            awaitFirstDown()
            if (useHold) {
                holding.value(true)
                try {
                    val finished = withTimeoutOrNull(holdMillis) {
                        waitForUpOrCancellation()
                        true
                    }
                    if (finished == null) {
                        // 按满了要震一下。指令已经发出去，手指还在屏幕上，
                        // 不给触感的话只能盯着进度环看它有没有走完。
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        hold.value?.invoke()
                        waitForUpOrCancellation()
                    }
                } finally {
                    holding.value(false)
                }
            } else {
                val up = waitForUpOrCancellation()
                if (up != null) tap.value()
            }
        }
    }
}
