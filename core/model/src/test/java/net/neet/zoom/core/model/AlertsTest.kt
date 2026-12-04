package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 本地提醒的回归。
 *
 * 守的是：开车会让本车自己退出哨兵，那不是「意外」；
 * 两份车况隔了一趟车的时间，不能当成刚发生的跳变；
 * 已经好了的事，通知栏里那条要能被撤掉。
 */
class AlertsTest {

    private val locked = VehicleSnapshot(stale = false, sentryFromCloud = true)
    private val unlocked = locked.copy(
        driverDoorLock = IovSignals.DoorLock.UNLOCKED,
        passengerDoorLock = IovSignals.DoorLock.UNLOCKED,
        leftRearDoorLock = IovSignals.DoorLock.UNLOCKED,
        rightRearDoorLock = IovSignals.DoorLock.UNLOCKED,
    )
    private val guarded = locked.copy(sentry = IovSignals.Sentry.ON)

    private fun rules(prev: VehicleSnapshot, next: VehicleSnapshot, gapMs: Long = 30_000L) =
        evaluateAlerts(prev, next, gapMs).map { it.rule }

    @Test
    fun `停着锁着哨兵自己掉了，报`() {
        assertEquals(listOf(AlertRule.SentryTriggered), rules(guarded, locked))
    }

    @Test
    fun `开完车回来隔了几十分钟才拉到，哨兵关不算意外`() {
        // 10-09 09:13：出发前那份是「哨兵开」，到目的地锁车后才拉到「哨兵关」。
        assertFalse(AlertRule.SentryTriggered in rules(guarded, locked, gapMs = 41 * 60_000L))
    }

    @Test
    fun `上电时哨兵退出不报`() {
        val driving = locked.copy(powerStatusFeedBack = 2, vehicleSpeed = 30.0)
        assertFalse(AlertRule.SentryTriggered in rules(guarded, driving))
    }

    @Test
    fun `解锁后哨兵关不报`() {
        assertFalse(AlertRule.SentryTriggered in rules(guarded, unlocked))
    }

    @Test
    fun `哨兵重新开了或人回到车边，哨兵提醒撤掉`() {
        assertTrue(AlertRule.SentryTriggered in resolvedAlerts(guarded))
        assertTrue(AlertRule.SentryTriggered in resolvedAlerts(unlocked))
        assertFalse(AlertRule.SentryTriggered in resolvedAlerts(locked))
    }

    @Test
    fun `熄火没锁刚报出来，不会因为 ACC 还亮着被自己撤掉`() {
        val running = unlocked.copy(engineStatus = 1)
        val parked = unlocked.copy(engineStatus = 0, accStatus = 1)
        assertEquals(listOf(AlertRule.LeftUnlocked), rules(running, parked))
        assertFalse(AlertRule.LeftUnlocked in resolvedAlerts(parked))
        assertTrue(AlertRule.LeftUnlocked in resolvedAlerts(parked.copy(driverDoorLock = IovSignals.DoorLock.LOCKED)))
    }

    @Test
    fun `报出来的提醒在同一份车况下都不算已解决`() {
        val windowOpen = locked.copy(diverWindow = IovSignals.Window.OPEN)
        val charging = locked.copy(batteryChargeStatus = IovSignals.Charge.CHARGING, acChargeGunConnectionState = IovSignals.Gun.OPEN)
        val stopped = charging.copy(batteryChargeStatus = 0)
        val cases = listOf(
            unlocked to windowOpen,
            charging to stopped,
            guarded to locked,
            locked.copy(socDsp = 25) to locked.copy(socDsp = 15),
        )
        for ((prev, next) in cases) {
            val fired = rules(prev, next)
            assertTrue(fired.isNotEmpty(), "没报：$fired")
            assertTrue(fired.none { it in resolvedAlerts(next) }, "刚报就算已解决：$fired")
        }
    }

    @Test
    fun `首帧不报也不撤`() {
        val first = VehicleSnapshot()
        assertTrue(rules(first, locked).isEmpty())
        assertTrue(resolvedAlerts(first).isEmpty())
    }
}
