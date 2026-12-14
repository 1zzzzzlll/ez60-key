package net.neet.zoom.core.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VehicleReadingsTest {
    @Test
    fun `增程器车况的四项读数换算到实际单位`() {
        val engine = assertNotNull(json("""
            {"engine":{"engineSpeed":"21500","engineRunMileage":12345,"engineWaterTemp":823,"fuelConsumption100km":58}}
        """).readRangeExtender())

        assertTrue(engine.running)
        assertEquals(2_150, engine.rpm)
        assertEquals(1_234.5, engine.runMileageKm)
        assertEquals(82.3, engine.waterTempC)
        assertEquals(5.8, engine.fuelPer100Km)
    }

    @Test
    fun `离散运行状态原样处理 并保留零下水温`() {
        assertTrue(assertNotNull(json("""{"engineStatus":1}""").readRangeExtender()).running)
        val stopped = assertNotNull(json("""{"engineStatus":0,"engineSpeed":0,"engineWaterTemp":-55}""").readRangeExtender())
        assertFalse(stopped.running)
        assertEquals(-5.5, stopped.waterTempC)
        assertNull(json("{}").readRangeExtender())
    }

    @Test
    fun `缺失和越界电量不当成零 真实零电量仍可记录`() {
        assertNull(json("{}").readReportedSoc())
        assertNull(json("""{"socDsp":255,"soc":-1}""").readReportedSoc())
        assertEquals(73, json("""{"socDsp":255,"soc":"73.0"}""").readReportedSoc())
        assertEquals(0, json("""{"socDsp":0,"soc":50}""").readReportedSoc())
    }

    private fun json(source: String) = Json.parseToJsonElement(source).jsonObject
}
