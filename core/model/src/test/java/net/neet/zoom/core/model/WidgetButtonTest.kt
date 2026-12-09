package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetButtonTest {

    @Test
    fun `parseList 为空或无效时回退默认三键`() {
        assertEquals(WidgetButton.Default, WidgetButton.parseList(null))
        assertEquals(WidgetButton.Default, WidgetButton.parseList(""))
        assertEquals(WidgetButton.Default, WidgetButton.parseList("unknown_key"))
    }

    @Test
    fun `parseList 支持去重、最多四个截断以及旧指令名迁移`() {
        val parsed = WidgetButton.parseList("LockDoor,air,lock,RemoteSearchCar,trunk,sentry,flash")
        assertEquals(
            listOf(
                WidgetButton.LockToggle,
                WidgetButton.AirToggle,
                WidgetButton.FindCar,
                WidgetButton.TrunkToggle,
            ),
            parsed,
        )
        assertEquals("lock,air,find,trunk", WidgetButton.serializeList(parsed))
    }

    @Test
    fun `available 按车型能力开关过滤不支持的按钮`() {
        val noChargeGun = CarFeatures(mapOf("#chargeLock" to false, "#frontDefrost" to false))
        val avail = WidgetButton.available(noChargeGun)
        assertFalse(WidgetButton.UnlockChargeGun in avail)
        assertFalse(WidgetButton.FrontDefrost in avail)
        assertTrue(WidgetButton.LockToggle in avail)

        val emptyAvail = WidgetButton.available(CarFeatures.Empty)
        assertTrue(WidgetButton.UnlockChargeGun in emptyAvail)
        assertTrue(WidgetButton.FrontDefrost in emptyAvail)
    }

    @Test
    fun `车锁合并按钮根据实时状态决定锁车或解锁，并在状态变化时判定意图改变`() {
        val lockedReq = WidgetButton.LockToggle.resolveRequest(WidgetVehicleState(locked = true))
        val unlockedReq = WidgetButton.LockToggle.resolveRequest(WidgetVehicleState(locked = false))

        assertEquals(ControlCmd.UnLockDoor, lockedReq.cmd)
        assertEquals(ControlCmd.LockDoor, unlockedReq.cmd)
        assertFalse(lockedReq.sameIntentAs(unlockedReq))
        assertTrue(lockedReq.sameIntentAs(ControlRequest(ControlCmd.UnLockDoor)))
    }

    @Test
    fun `空调与哨兵直接补全网关所需参数且能正确区分开关意图`() {
        val airOpen = WidgetButton.AirToggle.resolveRequest(WidgetVehicleState(airOn = false, airTemp = "24.5"))
        assertEquals(ControlCmd.OpenAir, airOpen.cmd)
        assertEquals("25", airOpen.args["temperature"])
        assertEquals("0", airOpen.args["airTempSupplement"])

        val airClose = WidgetButton.AirToggle.resolveRequest(WidgetVehicleState(airOn = true, airTemp = "24"))
        assertEquals(ControlCmd.CloseAir, airClose.cmd)
        assertFalse(airOpen.sameIntentAs(airClose))

        val sentryOn = WidgetButton.SentryToggle.resolveRequest(WidgetVehicleState(sentryOn = false, sentryLv = 2))
        val sentryOff = WidgetButton.SentryToggle.resolveRequest(WidgetVehicleState(sentryOn = true, sentryLv = 2))
        assertEquals("1", sentryOn.args["sendSentryModeSwitchSts"])
        assertEquals("2", sentryOn.args["sendSentryModeSensitivity"])
        assertEquals("0", sentryOff.args["sendSentryModeSwitchSts"])
        assertFalse(sentryOn.sameIntentAs(sentryOff))

        val frontOn = WidgetButton.FrontDefrost.resolveRequest(WidgetVehicleState(frontDefrostOn = false))
        val frontOff = WidgetButton.FrontDefrost.resolveRequest(WidgetVehicleState(frontDefrostOn = true))
        assertEquals("2", frontOn.args["frontDefrostStatus"])
        assertEquals("1", frontOff.args["frontDefrostStatus"])
        assertFalse(frontOn.sameIntentAs(frontOff))
    }

    @Test
    fun `纯电与增程续航在宽卡与小卡上均能正确格式化`() {
        assertEquals("纯电 — km · 燃油 — km", formatWidgetRangeWide(known = false, evKm = 0, oilKm = -1))
        assertEquals("纯电 158 km", formatWidgetRangeWide(known = true, evKm = 158, oilKm = -1))
        assertEquals("纯电 140 km · 燃油 620 km", formatWidgetRangeWide(known = true, evKm = 140, oilKm = 620))

        assertEquals("纯电 — km" to "燃油 — km", formatWidgetRangeSmall(known = false, evKm = 0, oilKm = -1))
        val (evOnly, noOil) = formatWidgetRangeSmall(known = true, evKm = 510, oilKm = -1)
        assertEquals("纯电 510 km", evOnly)
        assertNull(noOil)

        val (evHybrid, oilHybrid) = formatWidgetRangeSmall(known = true, evKm = 140, oilKm = 620)
        assertEquals("纯电 140 km", evHybrid)
        assertEquals("燃油 620 km", oilHybrid)
    }
}
