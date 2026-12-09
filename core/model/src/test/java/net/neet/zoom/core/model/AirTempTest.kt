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
    }
}
