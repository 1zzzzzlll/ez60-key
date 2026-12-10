package net.neet.zoom.wear.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.wearsync.SyncedAccent
import net.neet.zoom.wear.data.WatchAccentColour

enum class WatchTextSize { Title, Body, Small }

class WatchScreenScope internal constructor(private val add: (@Composable () -> Unit) -> Unit) {
    fun item(content: @Composable () -> Unit) = add(content)
}

@Composable
fun WatchTheme(
    theme: ThemeMode = ThemeMode.System,
    accent: SyncedAccent = WatchAccentColour.Default.accent(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    // 系统深浅色变化时 theme 不变，所以 dark 也要算进 remember 的键。
    val scheme = remember(theme, accent, systemDark) {
        watchColorScheme(theme, accent, systemDark)
    }
    MaterialTheme(colorScheme = scheme) {
        AppScaffold {
            // 表盘默认是黑的，浅色外观要自己铺底色。
            Box(Modifier.fillMaxSize().background(scheme.background)) { content() }
        }
    }
}

@Composable
internal fun watchIsDark(theme: ThemeMode): Boolean =
    watchIsDark(theme, isSystemInDarkTheme())

private fun watchIsDark(theme: ThemeMode, systemDark: Boolean): Boolean =
    theme == ThemeMode.Dark || (theme == ThemeMode.System && systemDark)

internal fun watchColorScheme(theme: ThemeMode, accent: SyncedAccent, systemDark: Boolean): ColorScheme =
    if (watchIsDark(theme, systemDark)) watchDarkScheme(accent.dark) else watchLightScheme(accent.light)

// 手机同步过来的颜色可能只带 RGB，不补成不透明就画不出来。
internal fun accentColor(argb: Long): Color = Color(argb or 0xFF000000L)

internal fun watchDarkScheme(accentDark: Long): ColorScheme = ColorScheme(
    primary = accentColor(accentDark),
    onPrimary = onAccent(accentColor(accentDark)),
    primaryContainer = Color(0xFF0F3A45),
    onPrimaryContainer = Color(0xFF9BEFFF),
    secondaryContainer = Color(0xFF1C2633),
    onSecondaryContainer = Color(0xFFB8C4D6),
    background = Color(0xFF0A0D14),
    onBackground = Color(0xFFE6EAF2),
    surfaceContainerLow = Color(0xFF121722),
    surfaceContainer = Color(0xFF171D2A),
    surfaceContainerHigh = Color(0xFF1F2735),
    onSurface = Color(0xFFE6EAF2),
    onSurfaceVariant = Color(0xFF9AA6B8),
    outline = Color(0xFF33405A),
    outlineVariant = Color(0xFF242E3F),
    error = Color(0xFFFF7A7A),
)

internal fun watchLightScheme(accentLight: Long): ColorScheme = ColorScheme(
    primary = accentColor(accentLight),
    onPrimary = onAccent(accentColor(accentLight)),
    primaryContainer = Color(0xFFC9EEF6),
    onPrimaryContainer = Color(0xFF06394A),
    secondaryContainer = Color(0xFFDCE8F2),
    onSecondaryContainer = Color(0xFF1B2A3A),
    background = Color.White,
    onBackground = Color(0xFF141A24),
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFE9EEF6),
    surfaceContainerHigh = Color(0xFFDCE4F0),
    onSurface = Color(0xFF141A24),
    onSurfaceVariant = Color(0xFF4A5568),
    outline = Color(0xFF8A94A6),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFB3261E),
)

// 强调色可能是手机传来的任意颜色。按亮度定一个分界，总会有一段颜色配上白字看不清，
// 所以在黑与白之间选 WCAG 对比度更高的那个。
private fun onAccent(accent: Color): Color =
    if (contrastRatio(accent, Color.White) >= contrastRatio(accent, Color.Black)) Color.White else Color.Black

private fun contrastRatio(a: Color, b: Color): Float {
    val lighter = maxOf(a.luminance(), b.luminance())
    val darker = minOf(a.luminance(), b.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}

// 用列表而不是整页竖向滚动：表冠和旋转表圈只认列表的滚动。
@Composable
fun WatchScreen(modifier: Modifier = Modifier, content: WatchScreenScope.() -> Unit) {
    val columnState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = columnState) { padding ->
        TransformingLazyColumn(state = columnState, contentPadding = padding, modifier = modifier) {
            WatchScreenScope { piece ->
                // 圆形表盘靠近上下边缘处很窄，内容居中才不会被边框裁掉。
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { piece() }
                }
            }.content()
        }
    }
}

@Composable
fun WatchButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val mod = modifier.fillMaxWidth()
    if (primary) {
        Button(
            onClick = onClick,
            onLongClick = onLongClick,
            enabled = enabled,
            modifier = mod,
            label = { Text(label, maxLines = 1) },
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            onLongClick = onLongClick,
            enabled = enabled,
            modifier = mod,
            label = { Text(label, maxLines = 1) },
        )
    }
}

@Composable
fun WatchActionButton(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    active: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.labelMedium,
    iconSize: Dp = 24.dp,
) {
    val colors = if (active) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = colors,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = colors.iconColor,
            )
            Column {
                Text(text = label, style = textStyle, maxLines = 1)
                if (secondaryLabel != null) {
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryContentColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchTile(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    swatch: Color? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(20.dp)
    val container = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier = modifier
            .height(62.dp)
            .clip(shape)
            .background(container, shape)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onBackground, shape) else Modifier)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier.clickable(onClick = onClick)
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (swatch != null) {
            Box(Modifier.size(28.dp).background(swatch, CircleShape))
        } else if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label, color = content, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun WatchIcon(icon: ImageVector, size: Dp, modifier: Modifier = Modifier) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = modifier.size(size),
        tint = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun WatchPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .clip(CircleShape)
            .then(modifier)
            // 滚动层保留最小高度，所以短内容仍然居中，超出表盘的内容仍可滚动。
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
fun WatchText(
    text: String,
    modifier: Modifier = Modifier,
    size: WatchTextSize = WatchTextSize.Body,
    color: Color = Color.Unspecified,
) {
    Text(
        text = text,
        modifier = modifier,
        color = if (color.isUnspecified) MaterialTheme.colorScheme.onBackground else color,
        style = when (size) {
            WatchTextSize.Title -> MaterialTheme.typography.titleMedium
            WatchTextSize.Body -> MaterialTheme.typography.bodyMedium
            WatchTextSize.Small -> MaterialTheme.typography.bodySmall
        },
        textAlign = TextAlign.Center,
    )
}

@Composable
fun WatchProgress(modifier: Modifier = Modifier) {
    CircularProgressIndicator(modifier = modifier.size(18.dp), strokeWidth = 2.dp)
}

@Composable
fun watchMutedColor(): Color = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun watchErrorColor(): Color = MaterialTheme.colorScheme.error
