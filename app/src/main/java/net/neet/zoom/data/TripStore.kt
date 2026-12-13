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
 * - 下电且车速为零 → 这趟到站了，立刻落库，不用再等静止阈值
 * - 一直拿不到车况时靠 [IDLE_MS] 兜底：结束时间停在原地也算这段结束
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

    /** 当前这一段；停车时它只是一个锚点，真开出去才会变成 [live]。 */
    private var openTrip: Trip? = readOpen()

    /**
     * 这一段里见过「在动或上电」。收段只看下电的前提是它，
     * 免得车型不上报上电字段时，每次轮询都新起一段。
     */
    private var sawActive = false

    init {
        // 进程重启时把早就结束的一段收掉，别让昨天的行程挂成「进行中」。
        closeIfIdle()
    }

    /**
     * 车况采样。[speed] / [powered] 来自同一份 `car/data`：
     * 车速不为零说明还在路上，下电且车速为零说明这趟到站了。
     */
    @Synchronized
    fun ingest(
        odometerRaw: String,
        soc: Int,
        speed: Double = 0.0,
        powered: Boolean = true,
        now: Long = System.currentTimeMillis(),
    ) {
        val odo = odometerRaw.filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: return
        if (odo <= 0.0) return
        val cur = openTrip
        if (cur == null) {
            openTrip = Trip(now, now, odo, odo, soc, soc)
            sawActive = false
            persistOpen()
            publishLive()
            return
        }
        val odoUp = odo > cur.endOdo + 0.05
        val moving = odoUp || speed >= MOVING_KMH
        if (moving || powered) sawActive = true
        val next = when {
            // 第一次看到里程变化：起点取上一次静止采样，停着的那段时间不算进这趟。
            odoUp && cur.km <= MIN_KM -> cur.copy(
                startAt = cur.endAt,
                startSoc = cur.endSoc,
                endAt = now,
                endOdo = odo,
                endSoc = soc,
            )
            odoUp -> cur.copy(endAt = now, endOdo = odo, endSoc = soc)
            // 车速还在但里程读数滞后：时间照算，里程等云端追上。
            speed >= MOVING_KMH -> cur.copy(endAt = now, endSoc = soc)
            else -> cur.copy(endSoc = soc)
        }
        when {
            moving -> {
                openTrip = next
                persistOpen()
            }
            // 下电即到站。没观察到上电/移动的段不按这个收，走下面的静止兜底。
            (sawActive && !powered) || now - cur.endAt >= IDLE_MS -> {
                if (next.km >= MIN_KM) {
                    close(next)
                    openTrip = null
                    sawActive = false
                } else {
                    // 只是停着的锚点：往后挪，等真开出去再从最近一次采样起算。
                    openTrip = next.copy(endAt = now)
                }
                persistOpen()
            }
            else -> {
                // 里程没动但还没到静止阈值：更新 SOC，别把停车时的掉电算成行程能耗。
                openTrip = next
                persistOpen()
            }
        }
        publishLive()
    }

    /** 回前台时补一次静止判定：程序没在跑的那段时间也能把上一趟收掉。 */
    @Synchronized
    fun closeIfIdle(now: Long = System.currentTimeMillis()) {
        val cur = openTrip ?: return
        if (now - cur.endAt < IDLE_MS) return
        if (cur.km >= MIN_KM) close(cur)
        openTrip = null
        sawActive = false
        persistOpen()
        publishLive()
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
        sawActive = false
        prefs.edit().remove(KEY).remove(OPEN).apply()
        _trips.value = emptyList()
        _live.value = null
    }

    /** 从镜像补回数据后重新读一遍盘，见 [SettingsMirror]。 */
    fun reload() {
        _trips.value = read()
        openTrip = readOpen()
        sawActive = false
        publishLive()
    }

    private fun persistOpen() {
        prefs.edit().putString(OPEN, openTrip?.serialize().orEmpty()).apply()
    }

    private fun publishLive() {
        _live.value = openTrip?.takeIf { it.km >= LIVE_MIN_KM }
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

        /** 拿不到车况时，里程 10 分钟没变就当这段结束了。 */
        const val IDLE_MS = 10 * 60_000L
        const val MIN_KM = 0.5

        /** 至少要开出去这么远，才算「进行中」而不是停在原地的锚点。 */
        private const val LIVE_MIN_KM = 0.1
        private const val MOVING_KMH = 1.0
        const val MAX = 200
    }
}
