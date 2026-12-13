package net.neet.zoom.service

import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WashModeRulesTest {
    private fun snapshot(
        locked: Boolean = true,
        speed: Double = 0.0,
        acc: Int = 0,
        power: Int = 0,
        stale: Boolean = false,
    ) = VehicleSnapshot(
        driverDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        passengerDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        leftRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        rightRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        vehicleSpeed = speed,
        accStatus = acc,
        powerStatusFeedBack = power,
        stale = stale,
    )

    @Test
    fun `车锁着且已停稳熄火时解锁`() {
        assertEquals(WashAction.Unlock, WashModeRules().check(snapshot(), now = 1_000L))
    }

    @Test
    fun `车没锁时不用处理`() {
        assertEquals(WashAction.None, WashModeRules().check(snapshot(locked = false), now = 1_000L))
    }

    @Test
    fun `车况拉不到或已过期时不动`() {
        val rules = WashModeRules()
        assertEquals(WashAction.Wait, rules.check(null, now = 1_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(stale = true), now = 1_000L))
    }

    @Test
    fun `车辆行驶中或通电时不解锁`() {
        val rules = WashModeRules()
        assertEquals(WashAction.Wait, rules.check(snapshot(speed = 12.0), now = 1_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(acc = 1), now = 1_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(power = 2), now = 1_000L))
    }

    @Test
    fun `下发后留时间给车况跟上 这段时间不重复下发`() {
        val rules = WashModeRules()
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 10_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(), now = 10_000L + 89_999L))
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 10_000L + 90_000L))
    }

    @Test
    fun `车确认未锁后再次上锁立即处理`() {
        val rules = WashModeRules()
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 1_000L))
        assertEquals(WashAction.None, rules.check(snapshot(locked = false), now = 2_000L))
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 3_000L))
    }

    @Test
    fun `连续三轮没能解锁后暂停十分钟`() {
        val rules = WashModeRules()
        repeat(3) { i ->
            assertEquals(WashAction.Unlock, rules.check(snapshot(), now = i * 120_000L))
        }
        assertEquals(WashAction.Paused, rules.check(snapshot(), now = 3 * 120_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(), now = 3 * 120_000L + 1))
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 3 * 120_000L + 600_000L))
    }

    @Test
    fun `下发失败计入连续次数 同一轮不重复计`() {
        val rules = WashModeRules()
        repeat(2) { i ->
            val at = 1_000L + i * 120_000L
            assertEquals(WashAction.Unlock, rules.check(snapshot(), now = at))
            assertFalse(rules.failed(at))
        }
        assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 1_000L + 2 * 120_000L))
        assertTrue(rules.failed(1_000L + 2 * 120_000L))
        assertEquals(WashAction.Wait, rules.check(snapshot(), now = 1_000L + 2 * 120_000L + 1))
    }

    @Test
    fun `车确认解锁后连续次数清零`() {
        val rules = WashModeRules()
        repeat(2) { i ->
            val at = 1_000L + i * 120_000L
            assertEquals(WashAction.Unlock, rules.check(snapshot(), now = at))
            rules.failed(at)
        }
        assertEquals(WashAction.None, rules.check(snapshot(locked = false), now = 300_000L))
        repeat(3) { i ->
            assertEquals(WashAction.Unlock, rules.check(snapshot(), now = 400_000L + i * 120_000L))
        }
        assertEquals(WashAction.Paused, rules.check(snapshot(), now = 400_000L + 3 * 120_000L))
    }

    @Test
    fun `开启满十二小时即到期`() {
        val opened = 1_000_000L
        assertFalse(WashModeRules.expired(opened, now = opened + 12 * 3_600_000L - 1))
        assertTrue(WashModeRules.expired(opened, now = opened + 12 * 3_600_000L))
    }
}
