package net.neet.zoom.core.model

/**
 * 电费估算全部在本地算——官方没有这个能力，也没有接口能拿到电价。
 *
 * 电池容量必须由用户填：车况接口里没有可用容量字段，
 * 用「续航 ÷ SOC」反推出来的数在冬天能差三成，不如让用户照铭牌填一次。
 */
data class ChargePlan(
    /** 谷电电价，元/kWh。0 表示没填。 */
    val valleyPrice: Double = 0.0,
    /** 平段电价，元/kWh。0 表示没填。 */
    val flatPrice: Double = 0.0,
    /** 电池可用容量 kWh。0 表示没填。 */
    val batteryKwh: Double = 0.0,
) {
    val hasPrice: Boolean get() = valleyPrice > 0 || flatPrice > 0
    val ready: Boolean get() = batteryKwh > 0 && hasPrice
}

/**
 * 各地峰谷时段不一样，这里只给最常见的几档模板，选中后直接写进预约充电窗口。
 * 不联网查电价，也不按城市猜——用户自己知道当地是几点到几点。
 */
data class ValleyTemplate(val label: String, val startHm: String, val stopHm: String)

val ValleyTemplates = listOf(
    ValleyTemplate("23:00 – 07:00", "23:00", "07:00"),
    ValleyTemplate("22:00 – 08:00", "22:00", "08:00"),
    ValleyTemplate("00:00 – 08:00", "00:00", "08:00"),
    ValleyTemplate("21:00 – 05:00", "21:00", "05:00"),
)

data class ChargeEstimate(
    /** 补到 100% 还需要的电量 kWh。 */
    val needKwh: Double,
    /** 按谷电价算的钱。电价没填时为 0。 */
    val valleyCost: Double,
    /** 按平段电价算的钱。 */
    val flatCost: Double,
) {
    val saved: Double get() = (flatCost - valleyCost).coerceAtLeast(0.0)
}

/**
 * 充电损耗按 8% 计。这是交流慢充的常见值，不是从官方接口来的，
 * 所以界面上要写明「估算」，别让用户当账单看。
 */
private const val LOSS = 1.08

fun ChargePlan.estimate(socDsp: Int): ChargeEstimate? {
    if (batteryKwh <= 0) return null
    val missing = (100 - socDsp.coerceIn(0, 100)) / 100.0
    if (missing <= 0.0) return ChargeEstimate(0.0, 0.0, 0.0)
    val need = batteryKwh * missing * LOSS
    return ChargeEstimate(
        needKwh = need,
        valleyCost = need * valleyPrice,
        flatCost = need * flatPrice,
    )
}

/** 保留两位，去掉多余的 0。给钱和度数共用。 */
fun Double.money(): String {
    if (this <= 0.0) return "0"
    val r = Math.round(this * 100.0) / 100.0
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}
