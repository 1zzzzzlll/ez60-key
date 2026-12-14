package net.neet.zoom.core.auth

import kotlinx.serialization.json.JsonObject
import net.neet.zoom.core.model.EngineReading
import net.neet.zoom.core.network.json.deepDouble
import net.neet.zoom.core.network.json.deepInt
import kotlin.math.roundToInt

internal fun JsonObject.readReportedSoc(): Int? =
    sequenceOf("socDsp", "soc")
        .map { deepDouble(it, default = Double.NaN) }
        .firstOrNull { it in 0.0..100.0 }
        ?.toInt()

/** 增程器模拟量按十分之一物理单位上报，运行状态则是离散枚举。 */
internal fun JsonObject.readRangeExtender(): EngineReading? {
    fun reading(key: String): Double? =
        deepDouble(key, default = Double.NaN).takeIf { it.isFinite() }?.div(10.0)

    val speed = reading("engineSpeed")?.takeIf { it >= 0.0 } ?: 0.0
    return EngineReading(
        running = deepInt("engineStatus") == 1 || speed > 0.0,
        rpm = speed.roundToInt(),
        runMileageKm = reading("engineRunMileage") ?: 0.0,
        waterTempC = reading("engineWaterTemp"),
        fuelPer100Km = reading("fuelConsumption100km") ?: 0.0,
    ).takeIf { it.hasData }
}
