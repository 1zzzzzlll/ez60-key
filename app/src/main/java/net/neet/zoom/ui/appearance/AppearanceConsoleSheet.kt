package net.neet.zoom.ui.appearance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.neet.zoom.core.designsystem.component.ZoomBottomSheet
import net.neet.zoom.core.designsystem.component.ZoomIcon
import net.neet.zoom.core.designsystem.component.ZoomSlider
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.core.designsystem.theme.num
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.CornerStyle
import net.neet.zoom.core.model.LauncherIcon
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.QuickButtons
import net.neet.zoom.core.model.TechTheme
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.ui.res.carDrawable
import kotlin.math.abs
import kotlin.math.roundToInt

private fun themePreviewPalette(theme: TechTheme, paint: PaintId): Pair<Color, Color> = when (theme) {
    TechTheme.Cyber -> Color(0xFF090C11) to Color(0xFF00D2E6)
    TechTheme.Crimson -> Color(0xFF0C090A) to Color(0xFFE1263B)
    TechTheme.Nebula -> Color(0xFF09080F) to Color(0xFF9333EA)
    TechTheme.Stealth -> Color(0xFF050608) to Color(0xFF10B981)
    TechTheme.Paint -> Color(0xFF0A0C10) to Color(paint.swatch)
}

private data class LauncherPalette(
    val bgA: Color,
    val bgB: Color,
    val accent: Color,
    val hi: Color,
    val lo: Color,
    val core: Color,
)

private fun launcherPalette(icon: LauncherIcon): LauncherPalette = when (icon) {
    LauncherIcon.Cyan -> LauncherPalette(
        Color(0xFF101722), Color(0xFF07090D), Color(0xFF38E8FF), Color(0xFFF0FDFF), Color(0xFF0E7490), Color.White,
    )
    LauncherIcon.Crimson -> LauncherPalette(
        Color(0xFF1D0B0F), Color(0xFF080405), Color(0xFFE1263B), Color(0xFFFFF1F2), Color(0xFF9F1239), Color.White,
    )
    LauncherIcon.Nebula -> LauncherPalette(
        Color(0xFF160F24), Color(0xFF08050E), Color(0xFFA855F7), Color(0xFFF5F3FF), Color(0xFF6D28D9), Color.White,
    )
    LauncherIcon.Titanium -> LauncherPalette(
        Color(0xFF1E222B), Color(0xFF0C0E12), Color(0xFFCBD5E1), Color.White, Color(0xFF64748B), Color(0xFF38E8FF),
    )
}

/** 渲染「光刃 Z」微缩图标，用于在设置页与控制台内直观展示 4 款配色。 */
@Composable
fun LauncherIconPreviewBadge(icon: LauncherIcon, modifier: Modifier = Modifier) {
    val p = remember(icon) { launcherPalette(icon) }
    Canvas(modifier.clip(RoundedCornerShape(24))) {
        drawRect(Brush.linearGradient(listOf(p.bgA, p.bgB), Offset.Zero, Offset(size.width, size.height)))
        val sx = size.width / 108f
        val sy = size.height / 108f
        drawCircle(
            color = p.accent.copy(alpha = 0.24f),
            radius = 35f * sx,
            center = Offset(54f * sx, 54f * sy),
            style = Stroke(1.3f * sx),
        )
        val topBar = Path().apply {
            moveTo(32f * sx, 34f * sy)
            lineTo(76f * sx, 34f * sy)
            lineTo(67.5f * sx, 42.5f * sy)
            lineTo(38.5f * sx, 42.5f * sy)
            close()
        }
        val botBar = Path().apply {
            moveTo(40.5f * sx, 65.5f * sy)
            lineTo(75f * sx, 65.5f * sy)
            lineTo(66.5f * sx, 74f * sy)
            lineTo(31f * sx, 74f * sy)
            close()
        }
        val slash = Path().apply {
            moveTo(76f * sx, 34f * sy)
            lineTo(42.5f * sx, 74f * sy)
            lineTo(31f * sx, 74f * sy)
            lineTo(64.5f * sx, 34f * sy)
            close()
        }
        val zBrush = Brush.linearGradient(listOf(p.hi, p.accent), Offset(32f * sx, 34f * sy), Offset(76f * sx, 74f * sy))
        drawPath(topBar, zBrush)
        drawPath(botBar, p.lo)
        drawPath(slash, zBrush)
        drawCircle(p.core, radius = 3.4f * sx, center = Offset(77f * sx, 70.5f * sy))
    }
}

/**
 * 外观与尺寸控制台（Cockpit Studio Drawer）：
 * 从车辆页右上角车漆圆点、点击车图或设置页呼出，支持主题、车漆、明暗、科技感、图标/界面/文字尺度与圆角实时调节。
 */
@Composable
fun AppearanceConsoleSheet(
    appearance: Appearance,
    initialTab: Int = 0,
    onTheme: (ThemeMode) -> Unit,
    onTechTheme: (TechTheme) -> Unit,
    onTechIntensity: (Int) -> Unit,
    onUiScale: (Float) -> Unit,
    onFontScale: (Float) -> Unit,
    onIconScale: (Float) -> Unit,
    onCorner: (CornerStyle) -> Unit,
    onPaint: (PaintId) -> Unit,
    onLauncher: (LauncherIcon) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    val haptic = LocalHapticFeedback.current
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val paintText = if (appearance.paint.blackTop) "${appearance.paint.label}·黑顶" else appearance.paint.label
    val modeLabel = when (appearance.themeMode) {
        ThemeMode.Dark -> "深色"
        ThemeMode.Light -> "浅色"
        ThemeMode.System -> "跟随系统"
    }

    ZoomBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.82f, lightScrim = true) {
        // 顶栏：外观与尺寸 + COCKPIT STUDIO + 重置 / 完成胶囊
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                BasicText("外观与尺寸", style = ZoomType.title2.copy(color = c.text, fontWeight = FontWeight.Bold))
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(c.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    BasicText(
                        "COCKPIT STUDIO",
                        style = ZoomType.caption.num().copy(
                            color = c.ink,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.12f.let { androidx.compose.ui.unit.TextUnit(it, androidx.compose.ui.unit.TextUnitType.Em) },
                        ),
                    )
                }
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.well)
                    .border(1.dp, c.line, CircleShape)
                    .clickable(onClick = onReset)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                BasicText("重置", style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.live)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                BasicText("完成", style = ZoomType.caption.copy(color = c.onLive, fontWeight = FontWeight.SemiBold))
            }
        }

        Spacer(Modifier.height(10.dp))

        // 实时微型车漆展厅条
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(c.accentSoft, c.well),
                    ),
                )
                .border(1.dp, c.line, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(appearance.paint.carDrawable()),
                contentDescription = null,
                modifier = Modifier.size(width = 82.dp, height = 44.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    "${appearance.techTheme.label} · $paintText",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    "$modeLabel · 图标 ${(appearance.iconScale * 100).roundToInt()}% · 界面 ${"%.2f".format(java.util.Locale.US, appearance.uiScale)}×",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = ZoomType.caption.num().copy(color = c.text2),
                )
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(c.ink))
        }

        Spacer(Modifier.height(10.dp))

        // 磨砂胶囊分段切换器
        Row(
            Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(c.well)
                .border(1.dp, c.sunkBd, CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf("主题与车漆" to ZoomIcons.Car, "尺寸与图标" to ZoomIcons.Grid).forEachIndexed { idx, (label, ico) ->
                val selected = activeTab == idx
                Row(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) c.cardSolid else Color.Transparent)
                        .border(1.dp, if (selected) c.accentRim else Color.Transparent, CircleShape)
                        .clickable { activeTab = idx }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    ZoomIcon(ico, Modifier.size(14.dp), if (selected) c.ink else c.text2, scaleWithUser = false)
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        label,
                        style = ZoomType.caption.copy(
                            color = if (selected) c.ink else c.text2,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (activeTab == 0) {
            // 1. 科技主题 5 款
            ConsoleCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("科技主题", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(c.accentSoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        BasicText(appearance.techTheme.label, style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                    }
                }
                Spacer(Modifier.height(8.dp))
                val themes = TechTheme.entries
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    themes.dropLast(1).chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { t ->
                                ThemePreviewChip(
                                    theme = t,
                                    paint = appearance.paint,
                                    selected = appearance.techTheme == t,
                                    onClick = { onTechTheme(t) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    ThemePreviewChip(
                        theme = themes.last(),
                        paint = appearance.paint,
                        selected = appearance.techTheme == themes.last(),
                        onClick = { onTechTheme(themes.last()) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 2. EZ-60 官方 8 色车漆立体球
            ConsoleCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("EZ-60 官方车漆", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    BasicText(paintText, style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaintId.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { p ->
                                val active = p == appearance.paint
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (active) c.accentSoft else Color.Transparent)
                                        .border(1.dp, if (active) c.accentRim else Color.Transparent, RoundedCornerShape(12.dp))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPaint(p)
                                        }
                                        .padding(vertical = 7.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Box(
                                        Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Color(p.swatch))
                                            .then(
                                                if (active) Modifier.border(2.dp, c.ink, CircleShape) else Modifier.border(1.dp, c.line, CircleShape),
                                            )
                                            .drawWithContent {
                                                drawContent()
                                                drawRect(
                                                    Brush.verticalGradient(
                                                        0f to Color.White.copy(alpha = 0.25f),
                                                        0.5f to Color.Transparent,
                                                        1f to Color.Black.copy(alpha = 0.30f),
                                                    ),
                                                )
                                            },
                                    ) {
                                        if (p.blackTop) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .height(10.dp)
                                                    .background(Color(0xFF14171D)),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    BasicText(
                                        p.label,
                                        maxLines = 1,
                                        style = ZoomType.caption.copy(
                                            color = if (active) c.ink else c.text2,
                                            fontSize = 10.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3. 明暗模式 & 4档科技感强度仪
            ConsoleCard {
                BasicText("明暗模式", style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ThemeMode.Dark to "深色座舱",
                        ThemeMode.Light to "浅色座舱",
                        ThemeMode.System to "跟随系统",
                    ).forEach { (m, label) ->
                        val active = appearance.themeMode == m
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(11.dp))
                                .clickable { onTheme(m) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                label,
                                style = ZoomType.caption.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                val intensityLabels = listOf("极简", "轻科技", "极光", "强科技")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("科技感浓淡度", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    BasicText(
                        "${appearance.techIntensity} · ${intensityLabels[appearance.techIntensity.coerceIn(0, 3)]}",
                        style = ZoomType.caption.num().copy(color = c.ink, fontWeight = FontWeight.SemiBold),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    intensityLabels.forEachIndexed { lv, name ->
                        val active = appearance.techIntensity == lv
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(11.dp))
                                .clickable { onTechIntensity(lv) }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(
                                Modifier.height(14.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp),
                            ) {
                                (1..4).forEach { bar ->
                                    val lit = bar <= lv + 1
                                    Box(
                                        Modifier
                                            .width(3.dp)
                                            .height((3f + bar * 2.6f).dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (lit) c.ink.copy(alpha = if (lv == 0 && !active) 0.5f else 1f)
                                                else c.line2,
                                            ),
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            BasicText(
                                name,
                                style = ZoomType.caption.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 4. 桌面图标配色 (光刃 Z)
            ConsoleCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("桌面图标（光刃 Z）", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    BasicText(appearance.launcherIcon.label, style = ZoomType.caption.copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LauncherIcon.entries.forEach { li ->
                        val active = appearance.launcherIcon == li
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(11.dp))
                                .clickable { onLauncher(li) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LauncherIconPreviewBadge(li, Modifier.size(38.dp).shadow(4.dp, RoundedCornerShape(24)))
                            Spacer(Modifier.height(5.dp))
                            BasicText(
                                li.label.take(2),
                                style = ZoomType.caption.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontWeight = FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }
        } else {
            // TAB 2: 尺寸与图标
            // 1. 图标大小独立调节
            ConsoleCard {
                val iconPct = (appearance.iconScale * 100f).roundToInt()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("图标大小（独立自定义）", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(c.accentSoft)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        BasicText("$iconPct%", style = ZoomType.caption.num().copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(ZoomIcons.LockFill, "门锁", true),
                        Triple(ZoomIcons.AcFill, "空调", true),
                        Triple(ZoomIcons.EnergyFill, "充电", true),
                        Triple(ZoomIcons.ShieldFill, "哨兵", false),
                    ).forEach { (ico, label, active) ->
                        val boxSize = (32f * appearance.iconScale.coerceIn(0.88f, 1.24f)).dp
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(12.dp))
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(boxSize)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (active) c.accentSoft else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                ZoomIcon(ico, Modifier.size(18.dp), if (active) c.ink else c.text2)
                            }
                            Spacer(Modifier.height(4.dp))
                            BasicText(label, style = ZoomType.caption.copy(color = if (active) c.text else c.text2, fontSize = 10.sp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepCircleButton("−") { onIconScale((appearance.iconScale - 0.05f).coerceIn(0.85f, 1.45f)) }
                    ZoomSlider(
                        value = appearance.iconScale,
                        onValueChange = { onIconScale(it) },
                        valueRange = 0.85f..1.45f,
                        step = 0.05f,
                        modifier = Modifier.weight(1f),
                    )
                    StepCircleButton("+") { onIconScale((appearance.iconScale + 0.05f).coerceIn(0.85f, 1.45f)) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("小 90%" to 0.90f, "标准 105%" to 1.05f, "大 120%" to 1.20f, "特大 135%" to 1.35f).forEach { (lbl, v) ->
                        val active = abs(appearance.iconScale - v) < 0.03f
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(10.dp))
                                .clickable { onIconScale(v) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                lbl,
                                style = ZoomType.caption.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 2. 界面全局尺度 & 文字独立大小
            ConsoleCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BasicText("界面全局尺度", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                    BasicText("${"%.2f".format(java.util.Locale.US, appearance.uiScale)}×", style = ZoomType.caption.num().copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("紧凑" to 0.88f, "标准" to 1.0f, "舒适" to 1.12f, "车载" to 1.24f).forEach { (lbl, v) ->
                        val active = abs(appearance.uiScale - v) < 0.02f
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(11.dp))
                                .clickable { onUiScale(v) }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(lbl, style = ZoomType.caption.copy(color = if (active) c.ink else c.text, fontWeight = FontWeight.SemiBold))
                            BasicText("${"%.2f".format(java.util.Locale.US, v)}×", style = ZoomType.caption.num().copy(color = c.text3, fontSize = 9.5.sp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val fontPct = (appearance.fontScale * 100f).roundToInt()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.well)
                        .padding(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BasicText("文字独立大小", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                        BasicText("Aa 预览", style = ZoomType.subhead.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(c.accentSoft)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            BasicText("$fontPct%", style = ZoomType.caption.num().copy(color = c.ink, fontWeight = FontWeight.SemiBold))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StepCircleButton("−") { onFontScale((appearance.fontScale - 0.05f).coerceIn(0.85f, 1.30f)) }
                        ZoomSlider(
                            value = appearance.fontScale,
                            onValueChange = { onFontScale(it) },
                            valueRange = 0.85f..1.30f,
                            step = 0.05f,
                            modifier = Modifier.weight(1f),
                        )
                        StepCircleButton("+") { onFontScale((appearance.fontScale + 0.05f).coerceIn(0.85f, 1.30f)) }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3. 圆角风格（直观几何曲率预览）
            ConsoleCard {
                BasicText("圆角风格", style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CornerStyle.entries.forEach { cs ->
                        val active = appearance.cornerStyle == cs
                        val previewRadius = when (cs) {
                            CornerStyle.Sharp -> 5.dp
                            CornerStyle.Tech -> 9.dp
                            CornerStyle.Fluid -> 13.dp
                        }
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.accentSoft else c.well)
                                .border(1.dp, if (active) c.accentRim else c.line, RoundedCornerShape(11.dp))
                                .clickable { onCorner(cs) }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(previewRadius))
                                    .background(if (active) c.accentSoft else Color.Transparent)
                                    .border(2.dp, if (active) c.ink else c.text3, RoundedCornerShape(previewRadius)),
                            )
                            Spacer(Modifier.height(5.dp))
                            BasicText(
                                cs.label,
                                style = ZoomType.caption.copy(
                                    color = if (active) c.ink else c.text2,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleCard(content: @Composable () -> Unit) {
    val c = ZoomTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.glassTop.let { if (c.isDark) Color(0xFF141925) else Color(0xFFF8FAFC) })
            .border(1.dp, c.line, RoundedCornerShape(18.dp))
            .padding(12.dp),
    ) {
        content()
    }
}

@Composable
private fun ThemePreviewChip(
    theme: TechTheme,
    paint: PaintId,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZoomTheme.colors
    val (bgSwatch, accentSwatch) = remember(theme, paint) { themePreviewPalette(theme, paint) }
    Row(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.accentSoft else c.well)
            .border(1.dp, if (selected) c.accentRim else c.line, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 34.dp, height = 26.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Brush.linearGradient(listOf(bgSwatch, accentSwatch.copy(alpha = 0.8f))))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
                .padding(4.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Box(Modifier.size(width = 14.dp, height = 3.5.dp).clip(CircleShape).background(accentSwatch))
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                theme.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = ZoomType.caption.copy(color = if (selected) c.ink else c.text, fontWeight = FontWeight.SemiBold),
            )
            BasicText(
                theme.tag,
                maxLines = 1,
                style = ZoomType.caption.copy(color = c.text3, fontSize = 9.5.sp),
            )
        }
        if (selected) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(c.ink))
        }
    }
}

@Composable
private fun StepCircleButton(label: String, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(c.well)
            .border(1.dp, c.line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ZoomType.body.copy(color = c.text, fontWeight = FontWeight.Bold))
    }
}

/**
 * 车辆页「自定义快捷控车」抽屉：支持 2~8 个动作添加、删除、替换与调整顺序。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickButtonsEditorSheet(
    buttons: List<WidgetButton>,
    features: CarFeatures,
    onSave: (List<WidgetButton>) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = ZoomTheme.colors
    var slots by remember(buttons) { mutableStateOf(QuickButtons.normalize(buttons)) }
    var replacingIdx by remember { mutableStateOf<Int?>(null) }
    val avail = remember(features) { WidgetButton.available(features) }

    ZoomBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.85f) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("自定义快捷控车", style = ZoomType.title2.copy(color = c.text, fontWeight = FontWeight.Bold))
                BasicText("支持 2~8 个按钮 · 点选行可替换，或在主页长按拖拽排序", style = ZoomType.caption.copy(color = c.text2))
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.well)
                    .border(1.dp, c.line, CircleShape)
                    .clickable {
                        slots = QuickButtons.Default
                        replacingIdx = null
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                BasicText("默认", style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.live)
                    .clickable {
                        onSave(slots)
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                BasicText("完成", style = ZoomType.caption.copy(color = c.onLive, fontWeight = FontWeight.SemiBold))
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("当前已选（${slots.size}/${QuickButtons.MAX_COUNT}）", Modifier.weight(1f), style = ZoomType.caption.copy(color = c.text2))
            BasicText("前两项展示为宽卡", style = ZoomType.caption.copy(color = c.ink))
        }
        Spacer(Modifier.height(6.dp))

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            slots.forEachIndexed { idx, btn ->
                val sel = replacingIdx == idx
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) c.accentSoft else c.well)
                        .border(1.dp, if (sel) c.accentRim else c.line, RoundedCornerShape(12.dp))
                        .clickable { replacingIdx = if (sel) null else idx }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (sel) c.live else c.card2),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "${idx + 1}",
                            style = ZoomType.caption.num().copy(
                                color = if (sel) c.onLive else c.text2,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(btn.title, style = ZoomType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        BasicText(btn.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = ZoomType.caption.copy(color = c.text3, fontSize = 10.sp))
                    }
                    StepSquare("↑", idx > 0) {
                        val m = slots.toMutableList()
                        val t = m[idx]
                        m[idx] = m[idx - 1]
                        m[idx - 1] = t
                        slots = m
                    }
                    Spacer(Modifier.width(4.dp))
                    StepSquare("↓", idx < slots.lastIndex) {
                        val m = slots.toMutableList()
                        val t = m[idx]
                        m[idx] = m[idx + 1]
                        m[idx + 1] = t
                        slots = m
                    }
                    Spacer(Modifier.width(4.dp))
                    StepSquare("✕", slots.size > QuickButtons.MIN_COUNT) {
                        val m = slots.toMutableList()
                        m.removeAt(idx)
                        slots = m
                        replacingIdx = null
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        BasicText("全部可用动作（${avail.size}项 · 点击添加 / 取消 / 替换）", style = ZoomType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.height(8.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            avail.forEach { btn ->
                val inUse = btn in slots
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (inUse) c.accentSoft else c.well)
                        .border(1.dp, if (inUse) c.accentRim else c.line, CircleShape)
                        .clickable {
                            val m = slots.toMutableList()
                            val rIdx = replacingIdx
                            if (rIdx != null && rIdx in m.indices) {
                                val ex = m.indexOf(btn)
                                if (ex == rIdx) {
                                    replacingIdx = null
                                } else if (ex >= 0) {
                                    val old = m[rIdx]
                                    m[rIdx] = btn
                                    m[ex] = old
                                    replacingIdx = null
                                } else {
                                    m[rIdx] = btn
                                    replacingIdx = null
                                }
                            } else if (inUse) {
                                if (m.size > QuickButtons.MIN_COUNT) m.remove(btn)
                            } else if (m.size < QuickButtons.MAX_COUNT) {
                                m.add(btn)
                            }
                            slots = m
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        btn.title,
                        style = ZoomType.caption.copy(
                            color = if (inUse) c.ink else c.text2,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepSquare(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = ZoomTheme.colors
    Box(
        Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.card2)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = ZoomType.caption.copy(
                color = if (enabled) c.text else c.text3.copy(alpha = 0.3f),
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}
