package net.neet.zoom.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirTempTest {
    @Test
    fun `parseValidAirTemperature handles normal, x10, and invalid sentinel values`() {
        assertEquals(23, parseValidAirTemperature("230"))
        assertEquals(25, parseValidAirTemperature("245"))
        assertEquals(18, parseValidAirTemperature("LO"))
        assertEquals(32, parseValidAirTemperature("HI"))
        assertEquals(24, parseValidAirTemperature("24.0°"))
        assertNull(parseValidAirTemperature("255"))
        assertNull(parseValidAirTemperature("63.5"))
        assertNull(parseValidAirTemperature("0"))
        assertNull(parseValidAirTemperature(""))
    }

    @Test
    fun `resolvedAirTemp avoids sticky 32 when AC is off and falls back to cabin temperature`() {
        val offWithDefault32 = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "32",
            vehicleTemperature = "23.0",
        )
        assertEquals(23, offWithDefault32.resolvedAirTemp())

        val offWithInvalidSentinel = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "255",
            vehicleTemperature = "22.5",
        )
        assertEquals(23, offWithInvalidSentinel.resolvedAirTemp())

        val onWith32 = VehicleSnapshot(
            airStatus = 1,
            airConditioningSetTemperature = "32",
            vehicleTemperature = "20.0",
        )
        assertEquals(32, onWith32.resolvedAirTemp())

        val offWith32And24Cabin = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "32",
            vehicleTemperature = "24.0",
        )
        assertEquals(24, offWith32And24Cabin.resolvedAirTemp())

        val offWith320AndBlankCabin = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "320",
            vehicleTemperature = "",
        )
        assertEquals(24, offWith320AndBlankCabin.resolvedAirTemp())

        val offWith32AndColdCabin = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "32",
            vehicleTemperature = "5.0",
        )
        assertEquals(24, offWith32AndColdCabin.resolvedAirTemp())
    }

    @Test
    fun `openAirArgs and applyControl use resolvedAirTemp instead of off-state 32 placeholder`() {
        val offHttp32 = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "32",
            vehicleTemperature = "24.0",
        )
        val argsHttp = offHttp32.openAirArgs()
        assertEquals("24", argsHttp["temperature"])
        assertEquals("0", argsHttp["airTempSupplement"])

        val offMqtt320 = VehicleSnapshot(
            airStatus = 0,
            airConditioningSetTemperature = "320",
            vehicleTemperature = "",
        )
        val argsMqtt = offMqtt320.openAirArgs()
        assertEquals("24", argsMqtt["temperature"])
        assertEquals("0", argsMqtt["airTempSupplement"])

        val applied = offHttp32.applyControl(ControlRequest(ControlCmd.OpenAir))
        assertEquals(true, applied.airOn)
        assertEquals("24", applied.airConditioningSetTemperature)
        assertEquals(24, applied.resolvedAirTemp())
    }
}
