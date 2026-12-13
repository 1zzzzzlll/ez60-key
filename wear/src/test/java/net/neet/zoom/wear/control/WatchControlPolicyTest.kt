package net.neet.zoom.wear.control

import kotlinx.coroutines.test.runTest
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.wear.data.WatchAutomation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchControlPolicyTest {
    @Test fun `锁车开启哨兵默认关闭`() {
        assertFalse(WatchAutomation().sentryOnLock)
    }

    @Test fun `仅确切 OFF 档错误和已知下电车况允许恢复调温`() {
        assertTrue(Outcome.Err("车辆不为 OFF 档，无法调用").isOffPositionRejection())
        assertTrue(Outcome.Err("车辆不在OFF挡").isOffPositionRejection())
        assertFalse(Outcome.Err("车辆未联网").isOffPositionRejection())
        val parked = VehicleSnapshot(stale = false, powerStateKnown = true)
        assertTrue(parked.canRecoverClimate())
        assertFalse(parked.copy(powerStateKnown = false).canRecoverClimate())
        assertFalse(parked.copy(powerStatusFeedBack = 3).canRecoverClimate())
        assertFalse(parked.copy(accStatus = 1).canRecoverClimate())
        assertFalse(parked.copy(vehicleSpeed = 4.0).canRecoverClimate())
    }

    @Test fun `首次云端验证成功才保存 后续请求带码 错码清除并还给键盘`() = runTest {
        var stored: String? = null
        val cmd = ControlRequest(ControlCmd.UnLockDoor)
        val entered = cmd.copy(pin = "035912")
        submitWithRememberedPin(entered, stored, { stored = it }, { stored = null }) { _, _, _ ->
            Outcome.Ok(Unit) // BLE success
        }
        assertNull(stored)
        submitWithRememberedPin(entered, stored, { stored = it }, { stored = null }) { req, cloud, accepted ->
            assertEquals(entered.pin, req.pin)
            accepted()
            Outcome.Err("车辆未联网").also(cloud)
        }
        assertEquals(entered.pin, stored)
        val repeated = submitWithRememberedPin(cmd, stored, { stored = it }, { stored = null }) { req, cloud, _ ->
            assertEquals(entered.pin, req.pin)
            Outcome.Err(CloudControlImpl.PIN_REQUIRED).also(cloud)
        }
        assertFalse(assertIs<Outcome.Err>(repeated).message == CloudControlImpl.PIN_REQUIRED)
        assertEquals(entered.pin, stored)
        val rejected = submitWithRememberedPin(cmd, stored, { stored = it }, { stored = null }) { req, cloud, _ ->
            assertEquals(entered.pin, req.pin)
            Outcome.Err(CloudControlImpl.PIN_REQUIRED, code = CloudControlImpl.PIN_WRONG_CODE).also(cloud)
        }
        assertEquals(CloudControlImpl.PIN_WRONG_CODE, assertIs<Outcome.Err>(rejected).code)
        assertNull(stored)
    }
}
