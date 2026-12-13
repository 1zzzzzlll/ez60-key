package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 无感开闭锁总开关。卸载重装后由 SettingsMirror 恢复。 */
@Singleton
class AutoKeyStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_auto_key", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    fun reload() {
        _enabled.value = prefs.getBoolean(KEY_ENABLED, false)
    }

    /** 记住最近一次车辆位置（车况快照带 GCJ-02 坐标）；位置门控用它决定何时开蓝牙扫描。 */
    fun saveCarLocation(lat: Double, lng: Double) {
        prefs.edit()
            .putString(KEY_CAR_LAT, lat.toString())
            .putString(KEY_CAR_LNG, lng.toString())
            .putLong(KEY_CAR_AT, System.currentTimeMillis())
            .apply()
    }

    /** 车辆位置未知（从没拿到过定位）时为 null。 */
    fun carLocation(): Pair<Double, Double>? {
        val lat = prefs.getString(KEY_CAR_LAT, null)?.toDoubleOrNull() ?: return null
        val lng = prefs.getString(KEY_CAR_LNG, null)?.toDoubleOrNull() ?: return null
        if (lat == 0.0 && lng == 0.0) return null
        return lat to lng
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_CAR_LAT = "car_lat"
        const val KEY_CAR_LNG = "car_lng"
        const val KEY_CAR_AT = "car_at"
    }
}