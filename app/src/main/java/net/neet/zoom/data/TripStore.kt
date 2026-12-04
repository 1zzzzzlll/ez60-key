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
 * - 里程比上次多 → 车在开，把这段的结束点往后推
 * - 里程连着 [IDLE_MS] 没变 → 这段结束，落库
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

    private val _reportNoteSeen = MutableStateFlow(prefs.getBoolean(NOTE_SEEN, false))

    /** 月报顶部「数据是手机上记的」提示关过一次就不再出现；说明本身右上角 ⓘ 随时能看。 */
    val reportNoteSeen: StateFlow<Boolean> = _reportNoteSeen.asStateFlow()

    fun markReportNoteSeen() {
        prefs.edit().putBoolean(NOTE_SEEN, true).apply()
        _reportNoteSeen.value = true
    }

    /** 进行中的那一段。 */
    private var openTrip: Trip? = readOpen()

    fun ingest(odometerRaw: String, soc: Int, now: Long = System.currentTimeMillis()) {
        val odo = odometerRaw.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return
        if (odo <= 0.0) return
        val cur = openTrip
        if (cur == null) {
            openTrip = Trip(now, now, odo, odo, soc, soc)
            persistOpen()
            return
        }
        when {
            odo > cur.endOdo + 0.05 -> {
                openTrip = cur.copy(endAt = now, endOdo = odo, endSoc = soc)
                persistOpen()
            }
            now - cur.endAt >= IDLE_MS -> {
                close(cur)
                openTrip = Trip(now, now, odo, odo, soc, soc)
                persistOpen()
            }
            else -> {
                // 里程没动但还没到静止阈值：更新 SOC，别把停车时的掉电算成行程能耗。
                openTrip = cur.copy(endSoc = soc)
                persistOpen()
            }
        }
    }

    /** 太短的段不留：停车场里挪个位、或者只是里程读数抖了一下。 */
    private fun close(trip: Trip) {
        if (trip.km < MIN_KM) return
        val list = (listOf(trip) + _trips.value).take(MAX)
        prefs.edit().putString(KEY, list.joinToString("\n") { it.serialize() }).apply()
        _trips.value = list
    }

    fun clear() {
        openTrip = null
        prefs.edit().remove(KEY).remove(OPEN).apply()
        _trips.value = emptyList()
    }

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    fun reload() {
        _trips.value = read()
        openTrip = readOpen()
    }

    private fun persistOpen() {
        prefs.edit().putString(OPEN, openTrip?.serialize().orEmpty()).apply()
    }

    private fun readOpen(): Trip? =
        prefs.getString(OPEN, "").orEmpty().takeIf { it.isNotBlank() }?.let(Trip::parse)

    private fun read(): List<Trip> =
        prefs.getString(KEY, "").orEmpty()
            .split('\n')
            .mapNotNull { if (it.isBlank()) null else Trip.parse(it) }

    companion object {
        private const val KEY = "trips"
        private const val OPEN = "open"
        private const val NOTE_SEEN = "report_note_seen"

        /** 里程 10 分钟没变就当这段结束了。 */
        const val IDLE_MS = 10 * 60_000L
        const val MIN_KM = 0.5
        const val MAX = 200
    }
}
