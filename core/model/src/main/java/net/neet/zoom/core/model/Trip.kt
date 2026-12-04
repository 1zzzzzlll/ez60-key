package net.neet.zoom.core.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 一段行程。
 *
 * 判定完全靠**总里程变化**：车况里没有车速字段，
 * `totalOdometer` 涨了就说明这段时间在开。这也意味着采样只在 App 拉车况时发生，
 * 后台不常驻、不申请后台定位（那是官方 App 的做法，不是这个 App 的取舍）。
 * 所以行程记录必然是不完整的，界面上要说清楚。
 */
data class Trip(
    val startAt: Long,
    val endAt: Long,
    val startOdo: Double,
    val endOdo: Double,
    val startSoc: Int,
    val endSoc: Int,
) {
    val km: Double get() = (endOdo - startOdo).coerceAtLeast(0.0)

    val minutes: Long get() = ((endAt - startAt) / 60_000L).coerceAtLeast(0L)

    /** 掉了多少个百分点。充电中的段会是负数，这种段不入库。 */
    val socUsed: Int get() = startSoc - endSoc

    val dateText: String
        get() = SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(startAt))

    val endText: String
        get() = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(endAt))

    val durationText: String
        get() = when {
            minutes < 1 -> "不到 1 分钟"
            minutes < 60 -> "$minutes 分钟"
            else -> "${minutes / 60} 小时 ${minutes % 60} 分"
        }

    /** 百公里电耗。没有电池容量就算不出来。 */
    fun kwhPer100km(batteryKwh: Double): Double? {
        if (batteryKwh <= 0 || km < 1.0 || socUsed <= 0) return null
        val used = batteryKwh * socUsed / 100.0
        return used / km * 100.0
    }

    fun serialize(): String =
        listOf(startAt, endAt, startOdo, endOdo, startSoc, endSoc).joinToString(",")

    companion object {
        fun parse(raw: String): Trip? {
            val p = raw.split(',')
            if (p.size < 6) return null
            return Trip(
                startAt = p[0].toLongOrNull() ?: return null,
                endAt = p[1].toLongOrNull() ?: return null,
                startOdo = p[2].toDoubleOrNull() ?: return null,
                endOdo = p[3].toDoubleOrNull() ?: return null,
                startSoc = p[4].toIntOrNull() ?: 0,
                endSoc = p[5].toIntOrNull() ?: 0,
            )
        }
    }
}

/** 一组行程的汇总，给月报用。 */
data class TripSummary(
    val count: Int,
    val km: Double,
    val minutes: Long,
    val socUsed: Int,
) {
    fun kwh(batteryKwh: Double): Double? =
        if (batteryKwh <= 0 || socUsed <= 0) null else batteryKwh * socUsed / 100.0

    fun kwhPer100km(batteryKwh: Double): Double? {
        val total = kwh(batteryKwh) ?: return null
        if (km < 1.0) return null
        return total / km * 100.0
    }

    val avgKm: Double get() = if (count == 0) 0.0 else km / count
}

fun List<Trip>.summarize(): TripSummary = TripSummary(
    count = size,
    km = sumOf { it.km },
    minutes = sumOf { it.minutes },
    socUsed = sumOf { it.socUsed.coerceAtLeast(0) },
)

/** 按自然月分组，键是 `yyyy-MM`。 */
fun List<Trip>.byMonth(): Map<String, List<Trip>> {
    val fmt = SimpleDateFormat("yyyy-MM", Locale.getDefault())
    return groupBy { fmt.format(Date(it.startAt)) }
}

fun monthLabel(key: String): String {
    val parts = key.split('-')
    if (parts.size < 2) return key
    return "${parts[0]} 年 ${parts[1].trimStart('0')} 月"
}

/** 1 位小数，整数不带小数点。 */
fun Double.km1(): String {
    val r = (this * 10).roundToInt() / 10.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}
