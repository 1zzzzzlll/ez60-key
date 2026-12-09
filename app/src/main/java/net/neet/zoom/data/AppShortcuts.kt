package net.neet.zoom.data

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.designsystem.theme.zoomColors
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.TechTheme
import javax.inject.Inject
import javax.inject.Singleton

/** 长按桌面图标的菜单。只保留 4 条动态快捷方式，换漆/换主题时整表替换。 */
@Singleton
class AppShortcuts @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun sync(paint: PaintId, techTheme: TechTheme = TechTheme.Cyber, techIntensity: Int = 2) {
        val mgr = context.getSystemService(ShortcutManager::class.java) ?: return
        val tone = zoomColors(dark = true, paint = paint, techTheme = techTheme, techIntensity = techIntensity)
        val fill = tone.live.toArgb()
        val onFill = tone.onLive.toArgb()
        val items = listOf(
            Item("lock", R.string.shortcut_lock, R.string.shortcut_lock_long, R.drawable.ic_shortcut_lock, MainActivity.SHORTCUT_LOCK, 0),
            Item("unlock", R.string.shortcut_unlock, R.string.shortcut_unlock_long, R.drawable.ic_shortcut_unlock, MainActivity.SHORTCUT_UNLOCK, 1),
            Item("search", R.string.shortcut_search, R.string.shortcut_search_long, R.drawable.ic_shortcut_search, MainActivity.SHORTCUT_SEARCH, 2),
            Item("climate", R.string.shortcut_climate, R.string.shortcut_climate_long, R.drawable.ic_shortcut_climate, MainActivity.SHORTCUT_CLIMATE, 3),
        ).map { it.toShortcut(fill, onFill) }
        synchronized(this) {
            mgr.removeAllDynamicShortcuts()
            runCatching { mgr.enableShortcuts(listOf("lock", "unlock", "search", "climate")) }
            mgr.dynamicShortcuts = items
        }
    }

    private fun Item.toShortcut(fill: Int, onFill: Int): ShortcutInfo =
        ShortcutInfo.Builder(context, id)
            .setShortLabel(context.getString(shortLabel))
            .setLongLabel(context.getString(longLabel))
            .setIcon(badge(glyph, fill, onFill))
            .setRank(rank)
            .setIntent(MainActivity.shortcutIntent(context, action))
            .build()

    private fun badge(@DrawableRes glyph: Int, fill: Int, onFill: Int): Icon {
        val size = (48f * context.resources.displayMetrics.density).toInt().coerceAtLeast(96)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, circle)
        val d = ContextCompat.getDrawable(context, glyph)?.mutate() ?: return Icon.createWithBitmap(bmp)
        DrawableCompat.setTint(d, onFill)
        val inset = (size * 0.22f).toInt()
        d.setBounds(inset, inset, size - inset, size - inset)
        d.draw(canvas)
        return Icon.createWithBitmap(bmp)
    }

    private data class Item(
        val id: String,
        @StringRes val shortLabel: Int,
        @StringRes val longLabel: Int,
        @DrawableRes val glyph: Int,
        val action: String,
        val rank: Int,
    )
}
