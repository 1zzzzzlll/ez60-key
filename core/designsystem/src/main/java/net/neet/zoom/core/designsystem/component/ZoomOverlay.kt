package net.neet.zoom.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * 把抽屉 / 弹窗画回 Activity 自己的窗口，而不是再开一层 Dialog。
 *
 * 小米等机型的状态栏经常只取样 Activity，不取样上面的 Dialog。遮罩开在子窗口里，
 * 顶上就会留一条没被挡住的亮缝。同一窗口里从 y=0 铺 scrim，状态栏后面就是暗的。
 */
class ZoomOverlayController {
    internal val entries = mutableStateListOf<ZoomOverlayEntry>()

    internal fun add(entry: ZoomOverlayEntry) {
        if (entry !in entries) entries += entry
    }

    internal fun remove(entry: ZoomOverlayEntry) {
        entries -= entry
    }
}

class ZoomOverlayEntry {
    var content by mutableStateOf<@Composable () -> Unit>({})
}

val LocalZoomOverlay = compositionLocalOf<ZoomOverlayController?> { null }

@Composable
fun ZoomOverlayLayer(controller: ZoomOverlayController, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        controller.entries.forEach { entry ->
            key(entry) { entry.content() }
        }
    }
}

@Composable
fun ZoomPortal(content: @Composable () -> Unit) {
    val host = LocalZoomOverlay.current
    if (host == null) {
        Box(Modifier.fillMaxSize()) { content() }
        return
    }
    val entry = remember {
        ZoomOverlayEntry().also { host.add(it) }
    }
    entry.content = content
    DisposableEffect(host, entry) {
        onDispose { host.remove(entry) }
    }
}
