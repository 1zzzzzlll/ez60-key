package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.ChargePlan
import net.neet.zoom.core.model.PaintId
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

    fun setPaint(id: PaintId) {
        prefs.edit().putString("paint", id.asset).apply()
        _state.value = _state.value.copy(paint = id)
        refreshWidgets(context, _state.value)
    }

    fun setWidgetButtons(buttons: List<WidgetButton>) {
        val normalized = WidgetButton.normalize(buttons)
        prefs.edit().putString("widget_buttons", WidgetButton.serializeList(normalized)).apply()
        _state.value = _state.value.copy(widgetButtons = normalized)
        refreshWidgets(context, _state.value)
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
            paint = PaintId.fromId(prefs.getString("paint", PaintId.RedBt.asset)),
            widgetButtons = WidgetButton.parseList(prefs.getString("widget_buttons", null)),
        )
    }
}
