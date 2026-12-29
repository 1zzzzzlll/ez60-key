package net.neet.zoom.service

import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoKeyRulesTest {
    private fun snapshot(
        locked: Boolean = false,
        speed: Double = 0.0,
        acc: Int = 0,
        power: Int = 0,
        stale: Boolean = false,
        doorsOpen: Boolean = false,
        trunk: Int = IovSignals.Door.CLOSE,
    ) = VehicleSnapshot(
        driverDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        passengerDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        leftRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        rightRearDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        vehicleSpeed = speed,
        accStatus = acc,
        powerStatusFeedBack = power,
        stale = stale,
        doorsOpen = doorsOpen,
        trunk = trunk,
    )

    @Test
    fun `信号够强且在停车状态时自动解锁`() {
        val rules = AutoKeyRules()
        assertEquals(
            AutoKeyAction.Unlock,
            rules.approachAction(listOf(-80, -72, -70), snapshot(), offlineLeft = 50),
        )
    }

    @Test
    fun `无读数或信号弱于阈值不解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.None, rules.approachAction(emptyList(), snapshot(), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-85, -71), snapshot(), 50))
    }

    @Test
    fun `车况未知或过期或行驶上电状态不解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), null, 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(stale = true), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(speed = 12.0), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(acc = 1), 50))
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(power = 2), 50))
    }

    @Test
    fun `离线额度耗尽不解锁`() {
        assertEquals(AutoKeyAction.None, AutoKeyRules().approachAction(listOf(-60), snapshot(), 0))
    }

    @Test
    fun `解锁成功后必须走远再回来才会再次解锁`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.Unlock, rules.approachAction(listOf(-60), snapshot(), 50))
        rules.decidedUnlock()
        assertFalse(rules.armedUnlock)
        assertEquals(AutoKeyAction.None, rules.approachAction(listOf(-60), snapshot(), 50))
        rules.decidedWalkAway()
        assertTrue(rules.armedUnlock)
        assertEquals(AutoKeyAction.Unlock, rules.approachAction(listOf(-60), snapshot(), 50))
    }

    @Test
    fun `信号越过近车阈值即进入近车 连续三次低于走远阈值才进入走远`() {
        val rules = AutoKeyRules()
        assertEquals(Proximity.UNKNOWN, rules.observeRssi(-90))
        assertEquals(Proximity.NEAR, rules.observeRssi(-69))
        assertEquals(Proximity.NEAR, rules.observeRssi(-84))
        assertEquals(Proximity.NEAR, rules.observeRssi(-90))
        assertEquals(Proximity.NEAR, rules.observeRssi(-91))
        assertEquals(Proximity.FAR, rules.observeRssi(-92))
    }

    @Test
    fun `走远途中信号回升或无读数不判走远`() {
        val rules = AutoKeyRules()
        rules.observeRssi(-60)
        rules.observeRssi(-90)
        rules.observeRssi(-91)
        assertEquals(Proximity.NEAR, rules.observeRssi(-80))
        rules.observeRssi(-90)
        rules.observeRssi(-91)
        assertEquals(Proximity.UNKNOWN, rules.observeRssi(null))
        rules.observeRssi(-90)
        rules.observeRssi(-91)
        assertEquals(Proximity.FAR, rules.observeRssi(-92))
    }

    @Test
    fun `走远锁车 车况未知按未锁下发 已锁和车门未关跳过`() {
        val rules = AutoKeyRules()
        assertEquals(AutoKeyAction.Lock, rules.walkAwayAction(null))
        assertEquals(AutoKeyAction.Lock, rules.walkAwayAction(snapshot(locked = false)))
        assertEquals(AutoKeyAction.SkipLocked, rules.walkAwayAction(snapshot(locked = true)))
        assertEquals(AutoKeyAction.SkipDoorOpen, rules.walkAwayAction(snapshot(doorsOpen = true)))
        assertEquals(
            AutoKeyAction.SkipDoorOpen,
            rules.walkAwayAction(snapshot(trunk = IovSignals.Door.OPEN)),
        )
    }

    @Test
    fun `链路从连上变为断开时触发走远锁车`() {
        val rules = AutoKeyRules()
        rules.onLinkState(connected = true, autoEnabled = false, yielding = false)
        assertEquals(
            LinkEdgeAction.WalkAway,
            rules.onLinkState(connected = false, autoEnabled = true, yielding = false),
        )
    }

    @Test
    fun `链路连上时触发靠近解锁`() {
        val rules = AutoKeyRules()
        assertEquals(
            LinkEdgeAction.Approach,
            rules.onLinkState(connected = true, autoEnabled = true, yielding = false),
        )
    }

    @Test
    fun `为悦马星空让路而断开的链路不触发走远锁车`() {
        val rules = AutoKeyRules()
        rules.onLinkState(connected = true, autoEnabled = false, yielding = false)
        assertEquals(
            LinkEdgeAction.CancelUnlock,
            rules.onLinkState(connected = false, autoEnabled = true, yielding = true),
        )
    }

    @Test
    fun `无感开闭锁关闭时链路变化只取消进行中的动作`() {
        val rules = AutoKeyRules()
        assertEquals(
            LinkEdgeAction.CancelWalkAway,
            rules.onLinkState(connected = true, autoEnabled = false, yielding = false),
        )
        assertEquals(
            LinkEdgeAction.CancelUnlock,
            rules.onLinkState(connected = false, autoEnabled = false, yielding = false),
        )
    }

    @Test
    fun `链路状态没变时什么都不做`() {
        val rules = AutoKeyRules()
        rules.onLinkState(connected = true, autoEnabled = true, yielding = false)
        assertEquals(LinkEdgeAction.None, rules.onLinkState(connected = true, autoEnabled = true, yielding = false))
        rules.onLinkState(connected = false, autoEnabled = true, yielding = false)
        assertEquals(LinkEdgeAction.None, rules.onLinkState(connected = false, autoEnabled = true, yielding = false))
    }
}