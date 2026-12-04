package net.neet.zoom.ui.me

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.neet.zoom.core.designsystem.component.zoomChip
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private val cache = ConcurrentHashMap<String, ImageBitmap>()

/**
 * 头像只有一张、只在「我的」页用，没必要为它引一个图片库。
 * 拉一次缓存在进程内；失败就退回文字首字母。
 */
@Composable
internal fun RemoteAvatar(url: String, fallback: String, modifier: Modifier = Modifier) {
    val c = ZoomTheme.colors
    var bitmap by remember(url) { mutableStateOf(cache[url]) }
    LaunchedEffect(url) {
        if (url.isBlank() || bitmap != null) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) { load(url) }?.also { cache[url] = it }
    }
    Box(
        modifier
            .size(46.dp)
            .clip(CircleShape)
            .zoomChip(c, 23.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bm = bitmap
        if (bm != null) {
            Image(bm, null, Modifier.size(46.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        } else {
            BasicText(
                fallback,
                style = ZoomType.headline.copy(color = c.ink),
            )
        }
    }
}

private fun load(url: String): ImageBitmap? = runCatching {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 8000
    conn.readTimeout = 8000
    conn.instanceFollowRedirects = true
    conn.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
}.getOrNull()
