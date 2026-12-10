package net.neet.zoom.wear.data

import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CachedStatusTest {

    @Test
    fun `车况转成缓存再转回来 四个状态保持不变`() {
        val vehicle = VehicleSnapshot(
            driverDoorLock = IovSignals.DoorLock.UNLOCKED,
            trunk = IovSignals.Door.OPEN,
            airStatus = 1,
            airConditioningSetTemperature = "26",
        )

        val back = CachedStatus.from(vehicle, updatedAt = 123L).toSnapshot()

        assertFalse(back.doorsLocked)
        assertTrue(back.trunkOpen)
        assertTrue(back.airOn)
        assertEquals("26", back.airTempText)
    }

    @Test
    fun `默认缓存是锁门 空调关 尾门关`() {
        val back = CachedStatus().toSnapshot()

        assertTrue(back.doorsLocked)
        assertFalse(back.trunkOpen)
        assertFalse(back.airOn)
    }
}
