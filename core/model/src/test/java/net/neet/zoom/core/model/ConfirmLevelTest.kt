package net.neet.zoom.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 长按降级的回归。
 *
 * 守的是三件容易搞反的事：
 * 1. [ConfirmLevel.Hold] 防的是**远程**误触，所以近场该降级；
 * 2. [ConfirmLevel.Pin] 防的是别人拿着我的手机，站得再近也不该降级；
 * 3. 没有 RKE 码的指令（空调、哨兵、车窗留缝）压根走不了蓝牙，
 *    降了级就等于界面说「点一下就行」、实际却悄悄走了云端还不要确认。
 */
class ConfirmLevelTest {

    @Test
    fun `远程开车窗要长按`() {
        assertEquals(ConfirmLevel.Hold, ControlCmd.OpenWindow.confirmVia(bleReady = false))
    }

    @Test
    fun `近车开车窗点一下就行`() {
        assertEquals(ConfirmLevel.Tap, ControlCmd.OpenWindow.confirmVia(bleReady = true))
    }

    @Test
    fun `远程开尾门要长按`() {
        assertEquals(ConfirmLevel.Hold, ControlCmd.OpenTrunk.confirmVia(bleReady = false))
    }

    @Test
    fun `近车开尾门点一下就行`() {
        assertEquals(ConfirmLevel.Tap, ControlCmd.OpenTrunk.confirmVia(bleReady = true))
    }

    @Test
    fun `关尾门本来就是单击`() {
        assertEquals(ConfirmLevel.Tap, ControlCmd.CloseTrunk.confirmVia(bleReady = false))
        assertEquals(ConfirmLevel.Tap, ControlCmd.CloseTrunk.confirmVia(bleReady = true))
    }

    @Test
    fun `车窗留缝没有蓝牙通道所以照旧长按`() {
        assertEquals(ConfirmLevel.Hold, ControlCmd.WindowSlit.confirmVia(bleReady = true))
    }

    @Test
    fun `慢充枪解锁没有蓝牙通道所以照旧长按`() {
        assertEquals(ConfirmLevel.Hold, ControlCmd.UnlockChargingGun.confirmVia(bleReady = true))
    }

    @Test
    fun `无钥匙驾驶的PIN不因为站在车边就免了`() {
        assertEquals(ConfirmLevel.Pin, ControlCmd.UnlockKeyDriving.confirmVia(bleReady = true))
    }

    /**
     * 兜住以后新加的指令：有 RKE 码的长按项必须能降级，没有的必须留着长按。
     * 新增指令时忘了想这件事，会在这里被拦下，而不是等到站在车边发现要长按 0.8 秒。
     */
    @Test
    fun `所有长按指令的降级方向都对`() {
        ControlCmd.entries.filter { it.level == ConfirmLevel.Hold }.forEach { cmd ->
            assertEquals(
                ConfirmLevel.Hold,
                cmd.confirmVia(bleReady = false),
                "${cmd.name} 远程时必须保持长按",
            )
            val near = if (cmd.ble != null) ConfirmLevel.Tap else ConfirmLevel.Hold
            assertEquals(near, cmd.confirmVia(bleReady = true), "${cmd.name} 近场降级方向不对")
        }
    }

    /** PIN 一档不管通道怎么变都不动。 */
    @Test
    fun `PIN档永不降级`() {
        ControlCmd.entries.filter { it.level == ConfirmLevel.Pin }.forEach { cmd ->
            assertEquals(ConfirmLevel.Pin, cmd.confirmVia(bleReady = true), cmd.name)
            assertEquals(ConfirmLevel.Pin, cmd.confirmVia(bleReady = false), cmd.name)
        }
    }

    /** 单击已经是最低档，没有可降的空间。 */
    @Test
    fun `单击档不受通道影响`() {
        ControlCmd.entries.filter { it.level == ConfirmLevel.Tap }.forEach { cmd ->
            assertEquals(ConfirmLevel.Tap, cmd.confirmVia(bleReady = true), cmd.name)
            assertEquals(ConfirmLevel.Tap, cmd.confirmVia(bleReady = false), cmd.name)
        }
    }
}
