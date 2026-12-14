package net.neet.zoom.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.Trip
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用总里程的变化切行程段：
 * - 里程比上次多、或者车况里车速不为零 → 车在开，把这段的结束点往后推
 * - 下电且车速为零 → 这趟到站了，等总里程和电量更新后再落库
 *
 * 只在 App 拉到车况时被调用，所以记录天生不完整（后台没有常驻服务）。
 * 这是刻意的取舍：为了记全程要么常驻定位要么常驻轮询，两个都不值得。
 */
@Singleton
class TripStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("zoom_trips", Context.MODE_PRIVATE)
    private val _trips = MutableStateFlow(read())
    val trips: StateFlow<List<Trip>> = _trips.asStateFlow()

    /** 正在开、还没收段的那一趟；停车锚点（0 km）不算，见 [LIVE_MIN_KM]。 */
    private val _live = MutableStateFlow<Trip?>(null)
    val live: StateFlow<Trip?> = _live.asStateFlow()

    private val _reportNoteSeen = MutableStateFlow(prefs.getBoolean(NOTE_SEEN, false))

    /** 月报顶部「数据是手机上记的」提示关过一次就不再出现；说明本身右上角 ⓘ 随时能看。 */
    val reportNoteSeen: StateFlow<Boolean> = _reportNoteSeen.asStateFlow()

    fun markReportNoteSeen() {
        prefs.edit().putBoolean(NOTE_SEEN, true).apply()
        _reportNoteSeen.value = true
    }

    private var recorder = TripRecorder(readOpen())
    private var openCar = prefs.getString(OPEN_CAR, "").orEmpty()

    init {
        refreshLive()
    }

    /** 所有值来自同一份车况；缺电量的帧不能覆盖行程端点。 */
    @Synchronized
    fun ingest(
        carId: String,
        odometerRaw: String,
        soc: Int?,
        speed: Double,
        powered: Boolean?,
        pluggedIn: Boolean,
        now: Long = System.currentTimeMillis(),
    ) {
        if (soc == null || soc !in 0..100) return
        val odo = odometerRaw.trim().lowercase().removeSuffix("km").trim().replace(",", "")
            .toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: return
        if (openCar.isNotEmpty() && openCar != carId) recorder = TripRecorder()
        openCar = carId
        val finished = recorder.ingest(odo, soc, speed, powered, pluggedIn, now)
        val list = finished?.let { (listOf(it) + _trips.value).take(MAX) }
        prefs.edit().apply {
            putString(OPEN, recorder.progress?.serialize().orEmpty())
            putString(OPEN_CAR, openCar)
            if (list != null) putString(KEY, list.joinToString("\n") { it.serialize() })
        }.apply()
        if (list != null) _trips.value = list
        refreshLive(now)
    }

    /** 过期的进行中提示先隐藏；最新采样到手前不能提前结算或丢掉出发锚点。 */
    @Synchronized
    fun refreshLive(now: Long = System.currentTimeMillis()) {
        _live.value = recorder.progress?.trip?.takeIf { it.km >= LIVE_MIN_KM && now - it.endAt < IDLE_MS }
    }

    @Synchronized
    fun clear() {
        recorder = TripRecorder()
        openCar = ""
        prefs.edit().remove(KEY).remove(OPEN).remove(OPEN_CAR).apply()
        _trips.value = emptyList()
        _live.value = null
    }

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    @Synchronized
    fun reload() {
        _trips.value = read()
        recorder = TripRecorder(readOpen())
        openCar = prefs.getString(OPEN_CAR, "").orEmpty()
        refreshLive()
    }

    private fun readOpen(): TripProgress? =
        prefs.getString(OPEN, "").orEmpty().takeIf { it.isNotBlank() }?.let(TripProgress::parse)

    private fun read(): List<Trip> =
        prefs.getString(KEY, "").orEmpty()
            .split('\n')
            .mapNotNull { if (it.isBlank()) null else Trip.parse(it) }

    companion object {
        private const val KEY = "trips"
        private const val OPEN = "open"
        private const val OPEN_CAR = "open_car"
        private const val NOTE_SEEN = "report_note_seen"

        const val IDLE_MS = TripRecorder.IDLE_MS
        const val MIN_KM = TripRecorder.MIN_KM

        /** 至少要开出去这么远，才算「进行中」而不是停在原地的锚点。 */
        private const val LIVE_MIN_KM = 0.1
        const val MAX = 200
    }
}
