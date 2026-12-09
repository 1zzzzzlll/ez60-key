package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 遮阳帘指令的回归。
 *
 * 守的是：「开遮阳帘」要发官方的打开指令 `OpenDormer`。
 * 以前发的是 `SkyWindowLiftUp`（官方含义是「天窗翘起」），那是从上游 EZ-6 继承来的对应关系；
 * EZ-60 是固定天幕加电动遮阳帘，没有能掀起的天窗，这条指令被网关收下后车端一直不执行。
 */
class SunshadeCommandTest {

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
}
