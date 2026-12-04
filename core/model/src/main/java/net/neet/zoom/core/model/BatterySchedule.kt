package net.neet.zoom.core.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 从 `yyyy-MM-dd HH:mm:ss` 或 `HH:mm` 抽出时刻。`null` / 空串表示「充满结束」。 */
fun hmOf(raw: String?): String {
    val t = raw?.trim().orEmpty()
    if (t.isBlank() || t.equals("null", true)) return ""
    val time = t.substringAfter(' ', t)
    val hm = time.take(5)
    return if (hm.length == 5 && hm[2] == ':') hm else ""
}

fun parseHm(raw: String): Pair<Int, Int> {
    val hm = hmOf(raw).ifBlank { "00:00" }
    val h = hm.substringBefore(':').toIntOrNull()?.coerceIn(0, 23) ?: 0
    val m = hm.substringAfter(':').toIntOrNull()?.coerceIn(0, 59) ?: 0
    return h to m
}

/**
 * 预约充电参数构造：本车 `#chargeRepetitionRate=1`，
 * 每天重复 `weeks=1..7`，`chargeSoc` 固定 100（`#noBookLimitShow=1` 没有上限滑条）。
 * 充满为止：不带 `stopTime`。
 */
fun VehicleSnapshot.reserveChargeArgs(
    enable: Boolean,
    startHm: String = chargeStartHm,
    stopHm: String = chargeStopHm,
    untilFull: Boolean = chargeUntilFull,
): Map<String, String> {
    val start = hmOf(startHm).ifBlank { "00:00" }
    val stop = hmOf(stopHm)
    val out = linkedMapOf(
        "active" to enable.toString(),
        "chargeSoc" to "100",
        "taskId" to chargeTaskId,
        "timeHour" to start,
        "weeks" to chargeWeeks.ifBlank { "1,2,3,4,5,6,7" },
        "startTime" to wallClock(start, nextDay = false),
    )
    if (!enable) out["cancelReserveType"] = "18"
    if (!untilFull && stop.isNotBlank()) {
        out["stopTime"] = wallClock(stop, nextDay = minutesOf(stop) <= minutesOf(start))
    }
    return out
}

/** 电池预热预约参数。取消只带 `cancelReserveType=39` + `taskId`。 */
fun VehicleSnapshot.batteryHeatArgs(
    enable: Boolean,
    hm: String = batteryHeatHm,
): Map<String, String> {
    if (!enable) {
        return linkedMapOf(
            "cancelReserveType" to "39",
            "taskId" to batteryHeatTaskId,
        )
    }
    val time = hmOf(hm).ifBlank { "00:00" }
    return linkedMapOf(
        "active" to "true",
        "taskId" to batteryHeatTaskId,
        "stopTime" to wallClock(time, nextDay = heatIsPast(time)),
    )
}

/**
 * 预约空调参数构造：
 * 新建任务 `taskId` 传空串，开启用 `ReserveCycleOpenAir`、关闭用 `CancelReserveCycleOpenAir`，
 * 两条都带同样这 5 个参数。`timeHour` 是 `HH:mm`。
 * 本车只发整度，`airTempSupplement` 固定 `0`。
 */
fun VehicleSnapshot.reserveAirArgs(
    hm: String = acPlanHm,
    temp: String = acPlanTemp,
    weeks: String = acPlanWeeks,
): Map<String, String> = linkedMapOf(
    "taskId" to acPlanTaskId,
    "airTemperature" to splitAirTemperature(temp).first,
    "airTempSupplement" to "0",
    "timeHour" to hmOf(hm).ifBlank { "07:00" },
    "weeks" to weeks.ifBlank { EveryDay },
)

const val EveryDay = "1,2,3,4,5,6,7"
const val WorkDays = "1,2,3,4,5"

/** 星期编码转文案：空串=一次，`1`=周一 … `7`=周日。 */
fun weeksLabel(weeks: String): String = when (weeks.trim()) {
    "" -> "一次"
    WorkDays -> "工作日"
    EveryDay -> "每天"
    else -> "每周" + weeks.map { ch ->
        when (ch) {
            '1' -> "一"
            '2' -> "二"
            '3' -> "三"
            '4' -> "四"
            '5' -> "五"
            '6' -> "六"
            '7' -> "日"
            else -> ch.toString()
        }
    }.joinToString("")
}

private fun minutesOf(hm: String): Int {
    val (h, m) = parseHm(hm)
    return h * 60 + m
}

/** 目标时刻已过，或距现在不超过 20 分钟时，出发时刻顺延至次日。 */
private fun heatIsPast(hm: String): Boolean {
    val now = Calendar.getInstance()
    val cur = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val target = minutesOf(hm)
    return target < cur || target - cur <= 20
}

private fun wallClock(hm: String, nextDay: Boolean): String {
    val (h, m) = parseHm(hm)
    val cal = Calendar.getInstance()
    if (nextDay) cal.add(Calendar.DATE, 1)
    cal.set(Calendar.HOUR_OF_DAY, h)
    cal.set(Calendar.MINUTE, m)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(cal.time)
}
