package net.neet.zoom.core.model

/**
 * 车辆健康。
 *
 * 数据源是 `POST /app-third/api/car/data`。
 *
 * `/app-third/api/qy-cell-manage` 系列接口（charge-ratio / fault-info / situation /
 * soc-interval / save-emission）在当前网关**全部返回 404**，不走那条链路。
 * 报警位与故障计数是 GB/T 32960.3 的标准信号，`0` = 正常。
 */
data class VehicleHealth(
    val synced: Boolean = false,
    /** GB/T 32960 最高报警等级：0=无故障，1/2/3=报警等级，0xFE=异常，0xFF=无效。 */
    val maxAlarmLevel: Int = INVALID,
    val alarms: List<HealthFlag> = emptyList(),
    val faults: List<HealthFault> = emptyList(),
    val tyres: List<TyreReading> = emptyList(),
    val pack: PackReading? = null,
    val engine: EngineReading? = null,
    /** `maintainMileageRemaind` / `leaveMaintainDay`，车况给 0 时视为未提供。 */
    val maintainKm: Int = 0,
    val maintainDays: Int = 0,
) {
    val alarmLevelText: String
        get() = when (maxAlarmLevel) {
            0 -> "无报警"
            1 -> "1 级报警"
            2 -> "2 级报警"
            3 -> "3 级报警（最严重）"
            0xFE -> "等级异常"
            else -> "未上报"
        }

    val abnormalAlarms: List<HealthFlag> get() = alarms.filter { it.abnormal }

    val faultTotal: Int get() = faults.sumOf { it.count.coerceAtLeast(0) }

    val warningTyres: List<TyreReading> get() = tyres.filter { it.warning }

    /** 报警位、故障数、胎压三项都干净才算整体正常。等级未上报不算异常。 */
    val allClear: Boolean
        get() = synced &&
            abnormalAlarms.isEmpty() &&
            faultTotal == 0 &&
            warningTyres.isEmpty() &&
            maxAlarmLevel <= 0

    val summary: String
        get() = when {
            !synced -> "尚未同步"
            allClear -> "未发现异常"
            else -> buildList {
                if (abnormalAlarms.isNotEmpty()) add("${abnormalAlarms.size} 项报警")
                if (faultTotal > 0) add("$faultTotal 条故障码")
                if (warningTyres.isNotEmpty()) add("${warningTyres.size} 个轮胎胎压报警")
                if (maxAlarmLevel > 0) add(alarmLevelText)
            }.joinToString(" · ")
        }

    companion object {
        const val INVALID = -1
    }
}

/** 单个报警标志位。`raw` 原样保留，`0` 之外都当异常。 */
data class HealthFlag(
    val label: String,
    val key: String,
    val raw: Int,
) {
    val abnormal: Boolean get() = raw != 0
    val text: String get() = if (abnormal) "报警" else "正常"
}

/** GB/T 32960 的故障计数 + 故障码列表。 */
data class HealthFault(
    val label: String,
    val count: Int,
    val codes: String,
) {
    val abnormal: Boolean get() = count > 0 || codes.isNotBlank()
    val text: String get() = if (abnormal) "$count 条" else "正常"
}

/** 单个轮胎。`kpa` 是车况原值，`warning` 直接使用车况 `*PressureWarning` 标志位，不自己定阈值。 */
data class TyreReading(
    val label: String,
    val kpa: Int,
    val warning: Boolean,
) {
    val text: String get() = if (kpa > 0) "$kpa kPa" else "未上报"
}

/**
 * 动力电池组读数。单位按 GB/T 32960.3：单体电压 V，温度 ℃，绝缘电阻 kΩ。
 * `auxVolt` 是车况顶层 `batteryVoltage`，14V 量级，即低压蓄电池。
 */
data class PackReading(
    val cellMaxVolt: Double = 0.0,
    val cellMinVolt: Double = 0.0,
    val tempMax: Int = 0,
    val tempMin: Int = 0,
    val insulationKohm: Int = 0,
    val totalVolt: Double = 0.0,
    val totalCurrent: Double = 0.0,
    val auxVolt: Double = 0.0,
) {
    /** 单体压差，毫伏。一致性差报警的直观来源。 */
    val cellSpreadMv: Int
        get() = if (cellMaxVolt <= 0.0 || cellMinVolt <= 0.0) -1
        else ((cellMaxVolt - cellMinVolt) * 1000).toInt()

    val tempSpread: Int
        get() = if (tempMax == 0 && tempMin == 0) -1 else tempMax - tempMin

    val hasData: Boolean
        get() = cellMaxVolt > 0.0 || insulationKohm > 0 || totalVolt > 0.0 || auxVolt > 0.0
}

/** 增程车型增程器（发动机）状态读数；纯电车型为 null。 */
data class EngineReading(
    val running: Boolean = false,
    val rpm: Int = 0,
    val runMileageKm: Double = 0.0,
    val waterTempC: Double? = null,
    val fuelPer100Km: Double = 0.0,
) {
    val hasData: Boolean
        get() = running || rpm > 0 || runMileageKm > 0.0 || waterTempC != null || fuelPer100Km > 0.0
}
