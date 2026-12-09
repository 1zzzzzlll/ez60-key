package net.neet.zoom.core.designsystem.theme

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.ThemeMode

@Composable
fun ZoomTheme(
    mode: ThemeMode = ThemeMode.Dark,
    paint: PaintId = PaintId.RedBt,
    loginLock: Boolean = false,
    content: @Composable () -> Unit,
) {
    ZoomTheme(
        appearance = Appearance(themeMode = mode, paint = paint),
        loginLock = loginLock,
        content = content,
    )
}

@Composable
fun ZoomTheme(
    appearance: Appearance,
    loginLock: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = loginLock || when (appearance.themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> systemDark
    }
    val colors = zoomColors(
        dark = dark,
        paint = appearance.paint,
        techTheme = appearance.techTheme,
        techIntensity = appearance.techIntensity,
        loginLock = loginLock,
    )
    val dimens = zoomDimens(appearance)
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density,
        fontScale = (baseDensity.fontScale * appearance.fontScale).coerceIn(0.80f, 1.55f),
    )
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
        LocalZoomDimens provides dimens,
        LocalDensity provides scaledDensity,
    ) {
        Box(Modifier.fillMaxSize().background(colors.bg)) {
            if (colors.techGlowAlpha > 0f || colors.techGridAlpha > 0f) {
                Canvas(Modifier.fillMaxSize()) {
                    if (colors.techGlowAlpha > 0f) {
                        val rx = size.width * 0.9f
                        val ry = 280.dp.toPx()
                        scale(1f, ry / rx, pivot = Offset(size.width / 2f, 0f)) {
                            drawCircle(
                                Brush.radialGradient(
                                    0f to colors.live.copy(alpha = colors.techGlowAlpha),
                                    0.74f to Color.Transparent,
                                    center = Offset(size.width / 2f, 0f),
                                    radius = rx,
                                ),
                                radius = rx,
                                center = Offset(size.width / 2f, 0f),
                            )
                        }
                    }
                    if (colors.techGridAlpha > 0f) {
                        val step = 18.dp.toPx()
                        val maxY = size.height * 0.44f
                        val dotColor = if (colors.isDark) Color.White else Color(0xFF0E131B)
                        val r = 0.85.dp.toPx()
                        var y = step
                        while (y < maxY) {
                            val fade = 1f - (y / maxY)
                            val a = colors.techGridAlpha * fade
                            if (a > 0.004f) {
                                var x = step * 0.5f
                                val cDot = dotColor.copy(alpha = a)
                                while (x < size.width) {
                                    drawCircle(cDot, radius = r, center = Offset(x, y))
                                    x += step
                                }
                            }
                            y += step
                        }
                    }
                }
            }
            content()
        }
    }
}

object ZoomTheme {
    val colors: ZoomColors
        @Composable get() = LocalZoomColors.current
    val dimens: ZoomDimensSpec
        @Composable get() = LocalZoomDimens.current
    val type: ZoomType get() = ZoomType
}
