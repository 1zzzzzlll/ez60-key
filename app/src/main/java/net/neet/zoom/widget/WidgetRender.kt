package net.neet.zoom.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.designsystem.theme.ZoomColors
import net.neet.zoom.core.designsystem.theme.zoomColors
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.core.model.supportedOn
import net.neet.zoom.core.model.formatWidgetRangeSmall
import net.neet.zoom.core.model.resolveRequest
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.ui.res.carDrawable

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface WidgetDeps {
    fun appearance(): AppearanceStore
    fun vehicleRepo(): VehicleRepository
    fun sessions(): SessionStore
}

internal fun widgetDeps(context: Context): WidgetDeps =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetDeps::class.java)

/** 小组件跟 App 用同一份外观设置：深浅色 + 车漆主题色 + 自定义按钮。 */
internal fun widgetAppearance(context: Context): Appearance =
    widgetDeps(context).appearance().state.value

/** 小组件只画这辆车有的按钮：换车或能力位变了，已保存的按钮里不支持的那几个不再画。 */
private fun widgetFeatures(context: Context): CarFeatures =
    widgetDeps(context).sessions().current()?.features ?: CarFeatures.Empty

/**
 * 按缓存重绘桌面上所有 zoom 小组件。直接 `updateAppWidget`，不绕系统广播。
 *
 * 外观（深浅色、车漆、按钮配置）变了也要调它：[AppearanceStore] 里已经接好。
 * [appearance] 不传就现读一次。
 */
fun refreshWidgets(context: Context, appearance: Appearance? = null) {
    val manager = AppWidgetManager.getInstance(context) ?: return
    val look = appearance ?: widgetAppearance(context)
    val data = WidgetSnapshot.read(context)
    WIDGETS.forEach { (cls, wide) ->
        val ids = manager.getAppWidgetIds(ComponentName(context, cls))
        if (ids.isEmpty()) return@forEach
        val views = renderWidget(context, wide, data, look)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

internal val WIDGETS = listOf(ZoomWidgetSmall::class.java to false, ZoomWidgetWide::class.java to true)

private val SLOT_IDS = listOf(
    Triple(R.id.widget_btn_0, R.id.widget_btn_icon_0, R.id.widget_btn_text_0),
    Triple(R.id.widget_btn_1, R.id.widget_btn_icon_1, R.id.widget_btn_text_1),
    Triple(R.id.widget_btn_2, R.id.widget_btn_icon_2, R.id.widget_btn_text_2),
    Triple(R.id.widget_btn_3, R.id.widget_btn_icon_3, R.id.widget_btn_text_3),
)

internal fun widgetSlotIconId(slotIndex: Int): Int? = SLOT_IDS.getOrNull(slotIndex)?.second

private enum class ButtonTone { Normal, Accent, Warn }

private data class ButtonVisual(
    @DrawableRes val iconRes: Int,
    val label: String,
    val tone: ButtonTone,
)

private fun WidgetButton.visual(data: WidgetSnapshot.Data, compact: Boolean): ButtonVisual = when (this) {
    WidgetButton.LockToggle -> when {
        !data.known -> ButtonVisual(R.drawable.ic_widget_lock, "车锁", ButtonTone.Accent)
        data.locked -> ButtonVisual(R.drawable.ic_widget_unlock, "解锁", ButtonTone.Normal)
        else -> ButtonVisual(R.drawable.ic_widget_lock, "锁车", ButtonTone.Warn)
    }
    WidgetButton.AirToggle -> if (data.known && data.airOn) {
        ButtonVisual(R.drawable.ic_widget_ac, "关空调", ButtonTone.Accent)
    } else {
        ButtonVisual(R.drawable.ic_widget_ac, "开空调", ButtonTone.Normal)
    }
    WidgetButton.FindCar -> ButtonVisual(R.drawable.ic_widget_find, "寻车", ButtonTone.Normal)
    WidgetButton.FlashLight -> ButtonVisual(R.drawable.ic_widget_flash, "闪灯", ButtonTone.Normal)
    WidgetButton.Whistle -> ButtonVisual(R.drawable.ic_widget_horn, "鸣笛", ButtonTone.Normal)
    WidgetButton.WindowToggle -> if (data.known && data.windowsOpen) {
        ButtonVisual(R.drawable.ic_widget_window, "关车窗", ButtonTone.Warn)
    } else {
        ButtonVisual(R.drawable.ic_widget_window, "开车窗", ButtonTone.Normal)
    }
    WidgetButton.WindowSlit -> ButtonVisual(
        R.drawable.ic_widget_air,
        if (compact) "留缝" else "窗留缝",
        ButtonTone.Normal,
    )
    WidgetButton.TrunkToggle -> if (data.known && data.trunkOpen) {
        ButtonVisual(R.drawable.ic_widget_trunk, "关尾门", ButtonTone.Warn)
    } else {
        ButtonVisual(R.drawable.ic_widget_trunk, "开尾门", ButtonTone.Normal)
    }
    WidgetButton.SunroofToggle -> if (data.known && data.sunroofOpen) {
        ButtonVisual(R.drawable.ic_widget_roof, if (compact) "关遮阳" else "关遮阳帘", ButtonTone.Accent)
    } else {
        ButtonVisual(R.drawable.ic_widget_roof, if (compact) "开遮阳" else "开遮阳帘", ButtonTone.Normal)
    }
    WidgetButton.SentryToggle -> if (data.known && data.sentryOn) {
        ButtonVisual(R.drawable.ic_widget_shield, "关哨兵", ButtonTone.Accent)
    } else {
        ButtonVisual(R.drawable.ic_widget_shield, "开哨兵", ButtonTone.Normal)
    }
    WidgetButton.FrontDefrost -> if (data.known && data.frontDefrostOn) {
        ButtonVisual(R.drawable.ic_widget_defrost, if (compact) "关前霜" else "关前除霜", ButtonTone.Accent)
    } else {
        ButtonVisual(R.drawable.ic_widget_defrost, "前除霜", ButtonTone.Normal)
    }
    WidgetButton.RearDefrost -> if (data.known && data.rearDefrostOn) {
        ButtonVisual(R.drawable.ic_widget_rear_defrost, if (compact) "关后霜" else "关后除霜", ButtonTone.Accent)
    } else {
        ButtonVisual(R.drawable.ic_widget_rear_defrost, "后除霜", ButtonTone.Normal)
    }
    WidgetButton.UnlockChargeGun -> ButtonVisual(
        R.drawable.ic_widget_charge,
        if (compact) "解枪" else "解充枪",
        ButtonTone.Normal,
    )
}

/**
 * 拼一份小组件的 RemoteViews。[interactive] 为 false 时不挂点击（App 里的预览缩略图用）。
 *
 * 颜色：App 选了深 / 浅色就写死那一套；选「跟随系统」时，Android 12+ 用 `setColorInt` 带上
 * 日 / 夜两个值、背景用 values-night 的资源，由桌面按系统夜间模式自己挑；更老的系统只能按当前模式画。
 */
internal fun renderWidget(
    context: Context,
    wide: Boolean,
    data: WidgetSnapshot.Data = WidgetSnapshot.read(context),
    appearance: Appearance = widgetAppearance(context),
    buttons: List<WidgetButton> = appearance.widgetButtons.supportedOn(widgetFeatures(context)),
    interactive: Boolean = true,
): RemoteViews {
    val views = RemoteViews(context.packageName, if (wide) R.layout.widget_wide else R.layout.widget_small)
    val ink = WidgetInk(context, views, appearance)

    ink.background(R.id.widget_root, R.drawable.widget_bg_dark, R.drawable.widget_bg_light)
    ink.text(R.id.widget_title) { it.text3 }
    ink.text(R.id.widget_soc) { it.text }
    // 主题色只点在 % 和需要提醒/激活的小组件元素上，别把整张卡染了。
    ink.text(R.id.widget_unit) { it.ink }
    ink.text(R.id.widget_range) { it.text2 }
    ink.tint(R.id.widget_refresh) { it.text2 }
    ink.background(R.id.widget_refresh, R.drawable.widget_chip_dark, R.drawable.widget_chip_light)

    views.setViewVisibility(R.id.widget_unit, View.VISIBLE)
    views.setTextViewText(R.id.widget_unit, if (wide) "km" else "%")
    views.setViewVisibility(R.id.widget_dot, View.VISIBLE)
    views.setViewVisibility(R.id.widget_state, View.VISIBLE)
    views.setViewVisibility(R.id.widget_upd, View.VISIBLE)
    views.setInt(R.id.widget_refresh, "setImageAlpha", 255)
    views.setTextViewTextSize(R.id.widget_soc, TypedValue.COMPLEX_UNIT_SP, if (wide) 36f else 40f)

    val signedOut = !data.signedIn && !data.known
    if (signedOut) {
        views.setTextViewText(R.id.widget_soc, "未登录")
        views.setTextViewTextSize(R.id.widget_soc, TypedValue.COMPLEX_UNIT_SP, 24f)
        views.setViewVisibility(R.id.widget_unit, View.GONE)
        views.setTextViewText(R.id.widget_range, "点击进入 zoom 登录")
        if (wide) {
            views.setViewVisibility(R.id.widget_range_ev_icon, View.GONE)
            views.setViewVisibility(R.id.widget_range_sep, View.GONE)
            views.setViewVisibility(R.id.widget_range_oil_icon, View.GONE)
            views.setViewVisibility(R.id.widget_range_oil, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_range_oil, View.GONE)
        }
        views.setViewVisibility(R.id.widget_dot, View.GONE)
        views.setViewVisibility(R.id.widget_state, if (wide) View.GONE else View.INVISIBLE)
        views.setViewVisibility(R.id.widget_upd, if (wide) View.GONE else View.INVISIBLE)
    } else {
        if (wide) {
            views.setTextViewText(
                R.id.widget_soc,
                if (data.totalRangeKm >= 0) data.totalRangeKm.toString() else "--",
            )
            views.setViewVisibility(R.id.widget_range_ev_icon, View.VISIBLE)
            ink.tint(R.id.widget_range_ev_icon) { if (data.charging) it.positive else it.ink }
            ink.tint(R.id.widget_range_oil_icon) { Color(0xFFF59E0B) }
            ink.text(R.id.widget_range) { if (data.charging) it.positive else it.text2 }
            ink.text(R.id.widget_range_sep) { it.text3 }
            ink.text(R.id.widget_range_oil) { it.text2 }
            when {
                !data.known -> {
                    views.setTextViewText(R.id.widget_range, "— km")
                    views.setViewVisibility(R.id.widget_range_sep, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_range_oil_icon, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_range_oil, View.VISIBLE)
                    views.setTextViewText(R.id.widget_range_oil, "— km")
                }
                data.hasFuel -> {
                    val evText = if (data.evRangeKm >= 0) "${data.evRangeKm} km" else "— km"
                    views.setTextViewText(R.id.widget_range, evText)
                    views.setViewVisibility(R.id.widget_range_sep, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_range_oil_icon, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_range_oil, View.VISIBLE)
                    views.setTextViewText(R.id.widget_range_oil, "${data.oilRangeKm} km")
                }
                else -> {
                    views.setTextViewText(R.id.widget_range, "${data.soc}%")
                    views.setViewVisibility(R.id.widget_range_sep, View.GONE)
                    views.setViewVisibility(R.id.widget_range_oil_icon, View.GONE)
                    views.setViewVisibility(R.id.widget_range_oil, View.GONE)
                }
            }
        } else {
            views.setTextViewText(R.id.widget_soc, if (data.known) data.soc.toString() else "--")
            val (evLine, oilLine) = formatWidgetRangeSmall(data.known, data.evRangeKm, data.oilRangeKm)
            views.setTextViewText(R.id.widget_range, evLine)
            if (oilLine != null) {
                views.setViewVisibility(R.id.widget_range_oil, View.VISIBLE)
                views.setTextViewText(R.id.widget_range_oil, oilLine)
                ink.text(R.id.widget_range_oil) { it.text2 }
            } else {
                views.setViewVisibility(R.id.widget_range_oil, View.GONE)
            }
        }
        val stateWarn = data.known && (!data.locked || data.windowsOpen || data.trunkOpen)
        val stateText = if (!data.known) {
            "未同步"
        } else {
            buildString {
                append(if (data.locked) "已锁车" else "未锁车")
                if (data.windowsOpen) append(" · 窗未关")
                if (data.trunkOpen) append(" · 尾门开")
                if (data.charging) append(" · 充电中")
                if (data.airOn) append(" · 空调开")
                if (data.sentryOn) append(" · 哨兵")
            }
        }
        views.setTextViewText(R.id.widget_state, stateText)
        // 已锁是常态，状态点给绿色、字不抢眼；未锁/门窗未关整行转成提醒色。
        ink.tint(R.id.widget_dot) {
            when {
                !data.known -> it.text3
                stateWarn -> it.attn
                else -> it.positive
            }
        }
        ink.text(R.id.widget_state) {
            when {
                !data.known -> it.text3
                stateWarn -> it.attn
                else -> it.text2
            }
        }
        views.setTextViewText(
            R.id.widget_upd,
            when {
                data.updatedAt <= 0 -> "未同步"
                // 2×2 只在右上角放时间，4×2 有整行。
                !wide -> if (data.stale) "旧数据 ${data.timeText}" else data.timeText
                data.stale -> "旧数据 · ${data.timeText}"
                else -> "同步于 ${data.timeText}"
            },
        )
        ink.text(R.id.widget_upd) { if (data.stale) it.attn else it.text3 }
    }

    if (wide) {
        views.setImageViewResource(R.id.widget_car, appearance.paint.carDrawable())
        val activeButtons = WidgetButton.normalize(buttons)
        val compact = activeButtons.size >= WidgetButton.MAX_COUNT
        val vehicleState = data.toVehicleState()
        SLOT_IDS.forEachIndexed { slotIndex, (btnId, iconId, textId) ->
            val button = activeButtons.getOrNull(slotIndex)
            if (button == null) {
                views.setViewVisibility(btnId, View.GONE)
                return@forEachIndexed
            }
            val visual = button.visual(data, compact)
            val resolvedReq = button.resolveRequest(vehicleState)
            views.setViewVisibility(btnId, View.VISIBLE)
            ink.background(btnId, R.drawable.widget_btn_dark, R.drawable.widget_btn_light)
            views.setInt(iconId, "setImageAlpha", 255)
            views.setImageViewResource(iconId, visual.iconRes)
            views.setTextViewText(textId, visual.label)
            views.setTextViewTextSize(textId, TypedValue.COMPLEX_UNIT_SP, if (compact) 11.5f else 13f)
            views.setContentDescription(btnId, button.title)
            val pickColor: (ZoomColors) -> Color = when (visual.tone) {
                ButtonTone.Normal -> { c -> c.text }
                ButtonTone.Accent -> { c -> c.ink }
                ButtonTone.Warn -> { c -> c.attn }
            }
            ink.tint(iconId, pickColor)
            ink.text(textId, pickColor)
            if (interactive) {
                views.setOnClickPendingIntent(
                    btnId,
                    widgetButtonBroadcast(context, slotIndex, button, data.known, resolvedReq),
                )
            }
        }
    }

    if (interactive) {
        views.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            widgetRefreshBroadcast(context, wide),
        )
    }
    return views
}

/** 按下后立刻压暗图标并给出状态文案，等回执或重画后恢复。RemoteViews 做不了转圈。 */
internal fun markWidgetBusy(context: Context, wide: Boolean, iconId: Int?, statusText: String) {
    val manager = AppWidgetManager.getInstance(context) ?: return
    val provider = if (wide) ZoomWidgetWide::class.java else ZoomWidgetSmall::class.java
    val ids = manager.getAppWidgetIds(ComponentName(context, provider))
    if (ids.isEmpty()) return
    val layout = if (wide) R.layout.widget_wide else R.layout.widget_small
    val views = RemoteViews(context.packageName, layout)
    if (iconId != null) views.setInt(iconId, "setImageAlpha", 90)
    views.setTextViewText(R.id.widget_upd, statusText)
    runCatching { manager.partiallyUpdateAppWidget(ids, views) }
}

private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private fun widgetRefreshBroadcast(context: Context, wide: Boolean): PendingIntent {
    val intent = Intent(context, ZoomWidgetActionReceiver::class.java)
        .setAction(ZoomWidgetActionReceiver.ACTION_REFRESH)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_WIDE, wide)
    return PendingIntent.getBroadcast(
        context,
        if (wide) 1 else 2,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun widgetButtonBroadcast(
    context: Context,
    slotIndex: Int,
    button: WidgetButton,
    renderedKnown: Boolean,
    renderedReq: ControlRequest,
): PendingIntent {
    val stateArg = (renderedReq.args["frontDefrostStatus"]
        ?: renderedReq.args["openOrClose"]
        ?: renderedReq.args["sendSentryModeSwitchSts"]).orEmpty()
    val intent = Intent(context, ZoomWidgetActionReceiver::class.java)
        .setAction(ZoomWidgetActionReceiver.ACTION_BUTTON)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_WIDE, true)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_SLOT, slotIndex)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_BUTTON, button.key)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_RENDERED_KNOWN, renderedKnown)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_RENDERED_CMD, renderedReq.cmd.name)
        .putExtra(ZoomWidgetActionReceiver.EXTRA_RENDERED_STATE, stateArg)
    return PendingIntent.getBroadcast(
        context,
        100 + slotIndex,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** 颜色全从 [zoomColors] 取，和 App 内同一套主题、车漆算法。 */
private class WidgetInk(context: Context, private val views: RemoteViews, appearance: Appearance) {
    private val light = zoomColors(false, appearance.paint, appearance.techTheme, appearance.techIntensity)
    private val dark = zoomColors(true, appearance.paint, appearance.techTheme, appearance.techIntensity)

    /** 交给桌面按夜间模式挑。 */
    private val auto = appearance.themeMode == ThemeMode.System && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    private val isDark = when (appearance.themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System ->
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
    }

    fun text(id: Int, pick: (ZoomColors) -> Color) = color(id, "setTextColor", pick)

    fun tint(id: Int, pick: (ZoomColors) -> Color) = color(id, "setColorFilter", pick)

    /** layout 里默认是跟夜间模式走的那份（widget_bg 等），跟随系统时不用改。 */
    fun background(id: Int, darkRes: Int, lightRes: Int) {
        if (auto) return
        views.setInt(id, "setBackgroundResource", if (isDark) darkRes else lightRes)
    }

    private fun color(id: Int, method: String, pick: (ZoomColors) -> Color) {
        if (auto && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorInt(id, method, pick(light).toArgb(), pick(dark).toArgb())
        } else {
            views.setInt(id, method, pick(if (isDark) dark else light).toArgb())
        }
    }
}
