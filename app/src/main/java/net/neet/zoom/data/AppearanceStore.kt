package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.ChargePlan
import net.neet.zoom.core.model.CornerStyle
import net.neet.zoom.core.model.HomeModule
import net.neet.zoom.core.model.LauncherIcon
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.QuickButtons
import net.neet.zoom.core.model.TechTheme
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.widget.refreshWidgets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppearanceStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_ui", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Appearance> = _state.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _state.value = _state.value.copy(themeMode = mode)
        refreshWidgets(context, _state.value)
    }

    fun setTechTheme(theme: TechTheme) {
        prefs.edit().putString("tech_theme", theme.id).apply()
        _state.value = _state.value.copy(techTheme = theme)
        refreshWidgets(context, _state.value)
    }

    fun setTechIntensity(level: Int) {
        val clamped = level.coerceIn(0, 3)
        prefs.edit().putInt("tech_intensity", clamped).apply()
        _state.value = _state.value.copy(techIntensity = clamped)
        refreshWidgets(context, _state.value)
    }

    fun setUiScale(scale: Float) {
        val clamped = scale.coerceIn(0.88f, 1.24f)
        prefs.edit().putFloat("ui_scale", clamped).apply()
        _state.value = _state.value.copy(uiScale = clamped)
    }

    fun setFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.30f)
        prefs.edit().putFloat("font_scale", clamped).apply()
        _state.value = _state.value.copy(fontScale = clamped)
    }

    fun setIconScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.45f)
        prefs.edit().putFloat("icon_scale", clamped).apply()
        _state.value = _state.value.copy(iconScale = clamped)
    }

    fun setCornerStyle(corner: CornerStyle) {
        prefs.edit().putString("corner_style", corner.id).apply()
        _state.value = _state.value.copy(cornerStyle = corner)
    }

    fun setPaint(id: PaintId) {
        prefs.edit().putString("paint", id.asset).apply()
        _state.value = _state.value.copy(paint = id)
        refreshWidgets(context, _state.value)
    }

    fun setLauncherIcon(icon: LauncherIcon) {
        prefs.edit().putString("launcher_icon", icon.id).apply()
        _state.value = _state.value.copy(launcherIcon = icon)
        applyLauncherIcon(context, icon)
    }

    fun setHomeModules(modules: List<HomeModule>) {
        val normalized = HomeModule.normalize(modules)
        prefs.edit().putString("home_modules", HomeModule.serializeList(normalized)).apply()
        _state.value = _state.value.copy(homeModules = normalized)
    }

    fun setQuickButtons(buttons: List<WidgetButton>) {
        val normalized = QuickButtons.normalize(buttons)
        prefs.edit().putString("quick_buttons", QuickButtons.serializeList(normalized)).apply()
        _state.value = _state.value.copy(quickButtons = normalized)
    }

    fun setWidgetButtons(buttons: List<WidgetButton>) {
        val normalized = WidgetButton.normalize(buttons)
        prefs.edit().putString("widget_buttons", WidgetButton.serializeList(normalized)).apply()
        _state.value = _state.value.copy(widgetButtons = normalized)
        refreshWidgets(context, _state.value)
    }

    fun resetDefaults() {
        val prevLauncher = _state.value.launcherIcon
        val def = Appearance()
        prefs.edit()
            .putString("theme_mode", def.themeMode.name)
            .putString("tech_theme", def.techTheme.id)
            .putInt("tech_intensity", def.techIntensity)
            .putFloat("ui_scale", def.uiScale)
            .putFloat("font_scale", def.fontScale)
            .putFloat("icon_scale", def.iconScale)
            .putString("corner_style", def.cornerStyle.id)
            .putString("paint", def.paint.asset)
            .putString("launcher_icon", def.launcherIcon.id)
            .putString("home_modules", HomeModule.serializeList(def.homeModules))
            .putString("quick_buttons", QuickButtons.serializeList(def.quickButtons))
            .putString("widget_buttons", WidgetButton.serializeList(def.widgetButtons))
            .apply()
        _state.value = def
        if (prevLauncher != def.launcherIcon) {
            applyLauncherIcon(context, def.launcherIcon)
        }
        refreshWidgets(context, def)
    }

    private fun nickKey(vin: String?): String {
        val clean = vin?.trim()?.uppercase().orEmpty()
        return if (clean.isNotBlank()) "car_nick_$clean" else "car_nick_default"
    }

    /** 按车架号保存在本地的车辆昵称；未设置返回空串。 */
    fun carNickname(vin: String?): String =
        prefs.getString(nickKey(vin), "")?.trim().orEmpty()

    fun setCarNickname(vin: String?, nickname: String) {
        val trimmed = nickname.trim()
        val key = nickKey(vin)
        val ed = prefs.edit()
        if (trimmed.isBlank()) ed.remove(key) else ed.putString(key, trimmed)
        ed.apply()
    }

    fun sentryAuto(): Boolean = prefs.getBoolean("sentry_auto", true)

    fun setSentryAuto(on: Boolean) {
        prefs.edit().putBoolean("sentry_auto", on).apply()
    }

    fun sentryLv(): Int = prefs.getInt("sentry_lv", 1).coerceIn(0, 2)

    fun setSentryLv(lv: Int) {
        prefs.edit().putInt("sentry_lv", lv.coerceIn(0, 2)).apply()
    }

    /** 发现新一期会员日时，后台系统通知看这一个开关。 */
    fun memberDayNotify(): Boolean = prefs.getBoolean("member_day_notify", true)

    fun setMemberDayNotify(on: Boolean) {
        prefs.edit().putBoolean("member_day_notify", on).apply()
    }

    fun chargePlan(): ChargePlan = ChargePlan(
        valleyPrice = prefs.getFloat("price_valley", 0f).toDouble(),
        flatPrice = prefs.getFloat("price_flat", 0f).toDouble(),
        batteryKwh = prefs.getFloat("battery_kwh", 0f).toDouble(),
    )

    fun setChargePlan(plan: ChargePlan) {
        prefs.edit()
            .putFloat("price_valley", plan.valleyPrice.toFloat())
            .putFloat("price_flat", plan.flatPrice.toFloat())
            .putFloat("battery_kwh", plan.batteryKwh.toFloat())
            .apply()
    }

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    fun reload() {
        _state.value = read()
        refreshWidgets(context, _state.value)
    }

    private fun read(): Appearance {
        val stored = prefs.getString("theme_mode", null)
        val theme = ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.Dark
        if (stored == null) {
            prefs.edit().putString("theme_mode", ThemeMode.Dark.name).apply()
        }
        return Appearance(
            themeMode = theme,
            techTheme = TechTheme.fromId(prefs.getString("tech_theme", TechTheme.Cyber.id)),
            techIntensity = prefs.getInt("tech_intensity", 2).coerceIn(0, 3),
            uiScale = prefs.getFloat("ui_scale", 1.0f).coerceIn(0.88f, 1.24f),
            fontScale = prefs.getFloat("font_scale", 1.0f).coerceIn(0.85f, 1.30f),
            iconScale = prefs.getFloat("icon_scale", 1.15f).coerceIn(0.85f, 1.45f),
            cornerStyle = CornerStyle.fromId(prefs.getString("corner_style", CornerStyle.Tech.id)),
            paint = PaintId.fromId(prefs.getString("paint", PaintId.RedBt.asset)),
            launcherIcon = LauncherIcon.fromId(prefs.getString("launcher_icon", LauncherIcon.Cyan.id)),
            homeModules = HomeModule.parseList(prefs.getString("home_modules", null)),
            quickButtons = QuickButtons.parseList(prefs.getString("quick_buttons", null)),
            widgetButtons = WidgetButton.parseList(prefs.getString("widget_buttons", null)),
        )
    }
}
