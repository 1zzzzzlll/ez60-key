package net.neet.zoom.wear.ui

import net.neet.zoom.core.model.ControlCmd
import kotlin.test.Test
import kotlin.test.assertEquals

class ClimateHintTest {

    private val network = "车控服务暂时连不上，请检查网络后重试"
    private val offline = "空调只能走云端，手表当前没有网络：打开手机蓝牙或连上 Wi-Fi 后重试"

    @Test
    fun `空调因网络失败时提示手表没网`() {
        assertEquals(offline, climateOfflineHint(ControlCmd.OpenAir, network))
        assertEquals(offline, climateOfflineHint(ControlCmd.CloseAir, network))
    }

    @Test
    fun `其他指令和其他原因保持原文`() {
        assertEquals(network, climateOfflineHint(ControlCmd.LockDoor, network))
        assertEquals("车辆已处于锁定车门状态", climateOfflineHint(ControlCmd.LockDoor, "车辆已处于锁定车门状态"))
        assertEquals("OFF 档", climateOfflineHint(ControlCmd.OpenAir, "OFF 档"))
    }
}
