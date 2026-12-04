package net.neet.zoom.ui.manual

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import net.neet.zoom.core.designsystem.component.ZoomButton
import net.neet.zoom.core.designsystem.component.ZoomButtonStyle
import net.neet.zoom.core.designsystem.component.ZoomNavBar
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import java.io.File

@Composable
fun PdfScreen(
    path: String,
    title: String,
    onBack: () -> Unit,
) {
    val c = ZoomTheme.colors
    val file = remember(path) { File(path) }
    val session = remember(path) {
        runCatching {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            fd to PdfRenderer(fd)
        }.getOrNull()
    }
    DisposableEffect(session) {
        onDispose {
            session?.second?.close()
            session?.first?.close()
        }
    }
    val renderer = session?.second
    val pageCount = renderer?.pageCount ?: 0
    var page by remember(path) { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }
    val bitmap = remember(path, page, widthPx, pageCount) {
        if (renderer == null || widthPx <= 0 || pageCount == 0) null
        else renderPage(renderer, page, widthPx)
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ZoomNavBar(title.ifBlank { "说明书" }, onBack) {
            BasicText(
                if (pageCount > 0) "${page + 1} / $pageCount" else "",
                style = ZoomType.subhead.copy(color = c.text2),
            )
        }
        if (renderer == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText("打不开这份 PDF", style = ZoomType.body.copy(color = c.text2))
            }
        } else {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { widthPx = it.width }
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = title,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp, 8.dp, 16.dp, 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZoomButton(
                    text = "上一页",
                    onClick = { page = (page - 1).coerceAtLeast(0) },
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Secondary,
                    enabled = page > 0,
                )
                Spacer(Modifier.width(12.dp))
                ZoomButton(
                    text = "下一页",
                    onClick = { page = (page + 1).coerceAtMost((pageCount - 1).coerceAtLeast(0)) },
                    modifier = Modifier.weight(1f),
                    style = ZoomButtonStyle.Secondary,
                    enabled = page < pageCount - 1,
                )
            }
        }
    }
}

private fun renderPage(renderer: PdfRenderer, index: Int, widthPx: Int): Bitmap {
    val page = renderer.openPage(index)
    try {
        val w = widthPx.coerceAtLeast(1)
        val h = (page.height * (w / page.width.toFloat())).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bmp
    } finally {
        page.close()
    }
}
