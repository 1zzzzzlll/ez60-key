package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 乐观保持的回归。
 *
 * 守的是：下发成功后云端车况还没跟上时，首页不能闪回旧值；
 * 云端跟上了要及时放手；钉久了（窗 30 秒、其余 2 分钟）也要放手，免得把真实状态盖住。
 */
class ControlHoldTest {

    private val t0 = 1_000_000L
    private val unlocked = VehicleSnapshot(
        driverDoorLock = IovSignals.DoorLock.UNLOCKED,
        passengerDoorLock = IovSignals.DoorLock.UNLOCKED,
        leftRearDoorLock = IovSignals.DoorLock.UNLOCKED,
        rightRearDoorLock = IovSignals.DoorLock.UNLOCKED,
    )
    private val locked = VehicleSnapshot()
    private val windowsOpen = locked.copy(diverWindow = IovSignals.Window.OPEN, leftAnteriorWindowDegree = 0.4)

    private fun pinned(prev: VehicleSnapshot, cmd: ControlCmd, args: Map<String, String> = emptyMap()): ControlHold {
        val req = ControlRequest(cmd, args)
        return null.pin(req, prev.applyControl(req), t0)
    }

    @Test
    fun `锁车后云端还是未锁，显示已锁`() {
        val hold = pinned(unlocked, ControlCmd.LockDoor)
        val m = mergeHeld(unlocked, unlocked, hold, t0 + 5_000)
        assertTrue(m.vehicle.doorsLocked)
        assertEquals(IovSignals.DoorLock.LOCKED, m.vehicle.rightRearDoorLock)
        assertEquals(IovSignals.DoorLock.LOCKED, m.hold?.locks)
    }

    @Test
    fun `云端跟上锁车后放手`() {
        val hold = pinned(unlocked, ControlCmd.LockDoor)
        val m = mergeHeld(unlocked, locked, hold, t0 + 5_000)
        assertTrue(m.vehicle.doorsLocked)
        assertNull(m.hold?.locks)
    }

    @Test
    fun `钉住超过两分钟就信云端`() {
        val hold = pinned(unlocked, ControlCmd.LockDoor)
        val m = mergeHeld(unlocked, unlocked, hold, t0 + ControlHold.HOLD_MS + 1)
        assertFalse(m.vehicle.doorsLocked)
        assertNull(m.hold)
    }

    @Test
    fun `关窗后云端还开着，窗口期内显示已关`() {
        val hold = pinned(windowsOpen, ControlCmd.CloseWindow)
        val m = mergeHeld(windowsOpen, windowsOpen, hold, t0 + 10_000)
        assertFalse(m.vehicle.windowsOpen)
        assertEquals(0.0, m.vehicle.leftAnteriorWindowDegree)
        assertFalse(m.windowsLeftOpen)
    }

    @Test
    fun `关窗钉住到期时窗还开着且车已锁，要提醒`() {
        val hold = pinned(windowsOpen, ControlCmd.LockDoor)
        val m = mergeHeld(windowsOpen, windowsOpen, hold, t0 + ControlHold.WINDOW_HOLD_MS)
        assertTrue(m.vehicle.windowsOpen)
        assertTrue(m.windowsLeftOpen)
        assertNull(m.hold?.windowsClosed)
    }

    @Test
    fun `开窗后云端还关着，显示已开`() {
        val hold = pinned(locked, ControlCmd.OpenWindow)
        val m = mergeHeld(locked, locked, hold, t0 + 3_000)
        assertTrue(m.vehicle.windowsOpen)
        assertEquals(1.0, m.vehicle.rightRearWindowDegree)
    }

    @Test
    fun `解锁不钉车窗`() {
        val hold = pinned(locked, ControlCmd.UnLockDoor)
        assertNull(hold.windowsClosed)
        assertEquals(0L, hold.windowsUntil)
    }

    @Test
    fun `哨兵车况不是云端来的，一直显示钉住值`() {
        val hold = null.pin(ControlRequest(ControlCmd.SetSentryMode), locked.copy(sentry = 1), t0)
        val m = mergeHeld(locked, locked.copy(sentry = 0, sentryFromCloud = false), hold, t0 + 5_000)
        assertEquals(1, m.vehicle.sentry)
        assertEquals(1, m.hold?.sentry)
    }

    @Test
    fun `哨兵云端没跟上显示钉住值，跟上后放手`() {
        val hold = null.pin(ControlRequest(ControlCmd.SetSentryMode), locked.copy(sentry = 1), t0)
        val stale = mergeHeld(locked, locked.copy(sentry = 0, sentryFromCloud = true), hold, t0 + 5_000)
        assertEquals(1, stale.vehicle.sentry)
        val caught = mergeHeld(locked, locked.copy(sentry = 1, sentryFromCloud = true), stale.hold, t0 + 9_000)
        assertEquals(1, caught.vehicle.sentry)
        assertNull(caught.hold)
    }

    /** 以前哨兵这一支拿原 hold 覆盖，会把同一轮已经摘掉的锁又钉回去。 */
    @Test
    fun `锁和哨兵同一轮都跟上，整条 hold 丢掉`() {
        val afterLock = pinned(unlocked, ControlCmd.LockDoor)
        val hold = afterLock.pin(ControlRequest(ControlCmd.SetSentryMode), locked.copy(sentry = 1), t0)
        val remote = locked.copy(sentry = 1, sentryFromCloud = true)
        val m = mergeHeld(unlocked, remote, hold, t0 + ControlHold.WINDOW_HOLD_MS + 1)
        assertNull(m.hold)
    }

    @Test
    fun `预约充电云端没跟上，显示钉住的开关和时间`() {
        val applied = locked.copy(chargeReserveOn = true, chargeStartHm = "00:00", chargeStopHm = "08:00", chargeUntilFull = false)
        val hold = null.pin(ControlRequest(ControlCmd.ReserveCharge), applied, t0)
        val m = mergeHeld(locked, locked.copy(chargeTasksSynced = true), hold, t0 + 5_000)
        assertTrue(m.vehicle.chargeReserveOn)
        assertEquals("00:00", m.vehicle.chargeStartHm)
        assertEquals("08:00", m.vehicle.chargeStopHm)
        assertFalse(m.vehicle.chargeUntilFull)
    }

    @Test
    fun `预约任务没同步时沿用上一帧的开始时间`() {
        val prev = locked.copy(chargeStartHm = "23:00", chargeTasksSynced = true)
        val m = mergeHeld(prev, locked.copy(chargeStartHm = "", chargeTasksSynced = false), null, t0)
        assertEquals("23:00", m.vehicle.chargeStartHm)
        assertTrue(m.vehicle.chargeTasksSynced)
    }

    @Test
    fun `前除霜钉住到云端跟上`() {
        val hold = pinned(locked, ControlCmd.OpenAir, mapOf("frontDefrostStatus" to "2"))
        assertEquals(IovSignals.Defrost.ON, hold.frontDefrost)
        val stale = mergeHeld(locked, locked, hold, t0 + 5_000)
        assertEquals(IovSignals.Defrost.ON, stale.vehicle.frontDefrosterSwitch)
        val caught = mergeHeld(locked, locked.copy(frontDefrosterSwitch = IovSignals.Defrost.ON), stale.hold, t0 + 9_000)
        assertNull(caught.hold)
    }

    @Test
    fun `走远自动锁只改锁，其余钉住项保留`() {
        val hold = null.pin(ControlRequest(ControlCmd.SetSentryMode), locked.copy(sentry = 1), t0)
        val walked = hold.walkAwayLocked(t0 + 1_000)
        assertEquals(IovSignals.DoorLock.LOCKED, walked.locks)
        assertEquals(1, walked.sentry)
        assertEquals(t0 + 1_000 + ControlHold.HOLD_MS, walked.until)
    }

    @Test
    fun `没有 hold 时原样透传云端值`() {
        val remote = windowsOpen.copy(sentry = 1, sentryFromCloud = true, frontDefrosterSwitch = IovSignals.Defrost.ON)
        val m = mergeHeld(locked, remote, null, t0)
        assertEquals(remote, m.vehicle.copy(chargeTasksSynced = remote.chargeTasksSynced))
        assertNull(m.hold)
    }

    @Test
    fun `开空调钉住目标温度，云端未跟上或先报32度占位值时不回闪，跟上后放手`() {
        val off32 = locked.copy(airStatus = 0, airConditioningSetTemperature = "32", vehicleTemperature = "24.0")
        val hold = pinned(off32, ControlCmd.OpenAir, mapOf("temperature" to "24"))
        assertTrue(hold.air?.on == true)
        assertEquals("24", hold.air?.temp)

        val stillOff = mergeHeld(off32, off32, hold, t0 + 2_000)
        assertTrue(stillOff.vehicle.airOn)
        assertEquals(24, stillOff.vehicle.resolvedAirTemp())

        val onWithStale32 = mergeHeld(
            off32,
            off32.copy(airStatus = 1, airConditioningSetTemperature = "32"),
            stillOff.hold,
            t0 + 8_000,
        )
        assertTrue(onWithStale32.vehicle.airOn)
        assertEquals(24, onWithStale32.vehicle.resolvedAirTemp())

        val caught = mergeHeld(
            off32,
            off32.copy(airStatus = 1, airConditioningSetTemperature = "24.0"),
            onWithStale32.hold,
            t0 + 12_000,
        )
        assertTrue(caught.vehicle.airOn)
        assertEquals(24, caught.vehicle.resolvedAirTemp())
        assertNull(caught.hold)
    }

    @Test
    fun `关空调钉住关闭态，云端跟上后放手`() {
        val on24 = locked.copy(airStatus = 1, frontReqWindLevel = 3, airConditioningSetTemperature = "24.0")
        val hold = pinned(on24, ControlCmd.CloseAir)
        assertTrue(hold.air?.on == false)

        val stillOn = mergeHeld(on24, on24, hold, t0 + 3_000)
        assertFalse(stillOn.vehicle.airOn)

        val caught = mergeHeld(
            on24,
            on24.copy(airStatus = 0, frontReqWindLevel = 0),
            stillOn.hold,
            t0 + 9_000,
        )
        assertFalse(caught.vehicle.airOn)
        assertNull(caught.hold)
    }
}
