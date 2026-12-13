package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 洗车/维修模式开关。卸载重装后由 SettingsMirror 恢复。 */
@Singleton
class WashModeStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_wash_mode", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getLong(KEY_ENABLED_AT, 0L) > 0L)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** 开启的时刻；没开启时无意义。到期判断用它，见 WashModeRules.expired。 */
    fun enabledAt(): Long = prefs.getLong(KEY_ENABLED_AT, 0L)

    fun setEnabled(on: Boolean) {
        prefs.edit().putLong(KEY_ENABLED_AT, if (on) System.currentTimeMillis() else 0L).apply()
        _enabled.value = on
    }

    fun reload() {
        _enabled.value = prefs.getLong(KEY_ENABLED_AT, 0L) > 0L
    }

    private companion object {
        const val KEY_ENABLED_AT = "enabled_at"
    }
}
