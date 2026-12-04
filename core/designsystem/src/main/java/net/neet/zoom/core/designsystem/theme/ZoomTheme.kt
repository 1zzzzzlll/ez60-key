package net.neet.zoom.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.ThemeMode

@Composable
fun ZoomTheme(
    mode: ThemeMode = ThemeMode.Dark,
    paint: PaintId = PaintId.RedBt,
    loginLock: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = loginLock || when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }
    val colors = zoomColors(dark, paint, loginLock)
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !colors.isDark
            isAppearanceLightNavigationBars = !colors.isDark
        }
    }
    CompositionLocalProvider(
        LocalZoomColors provides colors,
        LocalZoomDimens provides ZoomDimens,
    ) {
        // 页面底色是平的；舞台光只在首页由车漆色铺，其他页不抢主角。
        Box(Modifier.fillMaxSize().background(colors.bg)) {
            content()
        }
    }
}

object ZoomTheme {
    val colors: ZoomColors
        @Composable get() = LocalZoomColors.current
    val dimens: ZoomDimens
        @Composable get() = LocalZoomDimens.current
    val type: ZoomType get() = ZoomType
}
