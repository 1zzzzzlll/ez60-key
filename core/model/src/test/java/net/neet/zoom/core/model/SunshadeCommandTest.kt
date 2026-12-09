package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 遮阳帘指令的回归。
 *
 * 守的是：「开遮阳帘」要发官方的打开指令 `OpenDormer`。
 * 以前发的是 `SkyWindowLiftUp`（官方含义是「天窗翘起」），那是从上游 EZ-6 继承来的对应关系。
 *
 * 更要紧的是：服务端按车型下发天窗能力位 `#dormerBtn`。实测 EZ-60 上它是 0，
 * 两条指令发出去车端都回「控制器响应超时」——这种车就不该出现遮阳帘按钮。
 */
class SunshadeCommandTest {

    private val unsupported = CarFeatures(mapOf("#dormerBtn" to false))

    @Test
    fun `开遮阳帘发 OpenDormer 关遮阳帘发 CloseDormer`() {
        assertEquals("OpenDormer", ControlCmd.OpenDormer.cloud)
        assertEquals("CloseDormer", ControlCmd.CloseDormer.cloud)
    }

    @Test
    fun `遮阳帘关着时点一下发的是打开`() {
        val req = WidgetButton.SunroofToggle.resolveRequest(WidgetVehicleState())

        assertEquals(ControlCmd.OpenDormer, req.cmd)
    }

    @Test
    fun `能力位拿不到时按支持处理 为 0 才算不支持`() {
        assertTrue(CarFeatures.Empty.sunroof)
        assertTrue(CarFeatures(mapOf("#dormerBtn" to true)).sunroof)
        assertFalse(unsupported.sunroof)
    }

    @Test
    fun `这辆车没有天窗能力时 选按钮的列表里不再有遮阳帘`() {
        assertFalse(WidgetButton.available(unsupported).contains(WidgetButton.SunroofToggle))
        assertTrue(WidgetButton.available(CarFeatures.Empty).contains(WidgetButton.SunroofToggle))
    }

    @Test
    fun `已保存的按钮里把不支持的遮阳帘去掉 其它保留`() {
        val saved = listOf(WidgetButton.LockToggle, WidgetButton.SunroofToggle, WidgetButton.FindCar)

        assertEquals(listOf(WidgetButton.LockToggle, WidgetButton.FindCar), saved.supportedOn(unsupported))
        assertEquals(saved, saved.supportedOn(CarFeatures.Empty))
    }
}
