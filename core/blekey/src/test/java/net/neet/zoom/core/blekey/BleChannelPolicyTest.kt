package net.neet.zoom.core.blekey

import net.neet.zoom.core.model.ControlCmd
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BleChannelPolicyTest {

    @Test
    fun `远端状态 Idle Scanning Unavailable 时锁车和解锁直接走云端不触发近端蓝牙查找`() {
        listOf(BleLinkState.Idle, BleLinkState.Scanning, BleLinkState.Unavailable).forEach { state ->
            assertFalse(
                shouldPreferBle(
                    cmd = ControlCmd.LockDoor,
                    keyReady = true,
                    offlineLeft = 50,
                    bluetoothEnabled = true,
                    state = state,
                ),
                "state=$state 不应优先走蓝牙锁车",
            )
            assertFalse(
                shouldPreferBle(
                    cmd = ControlCmd.UnLockDoor,
                    keyReady = true,
                    offlineLeft = 50,
                    bluetoothEnabled = true,
                    state = state,
                ),
                "state=$state 不应优先走蓝牙解锁",
            )
        }
    }

    @Test
    fun `近车状态 Nearby 或 Connected 且蓝牙和钥匙条件满足时优先走蓝牙`() {
        listOf(BleLinkState.Nearby, BleLinkState.Connected).forEach { state ->
            assertTrue(
                shouldPreferBle(
                    cmd = ControlCmd.LockDoor,
                    keyReady = true,
                    offlineLeft = 50,
                    bluetoothEnabled = true,
                    state = state,
                ),
            )
            assertTrue(
                shouldPreferBle(
                    cmd = ControlCmd.UnLockDoor,
                    keyReady = true,
                    offlineLeft = 50,
                    bluetoothEnabled = true,
                    state = state,
                ),
            )
        }
    }

    @Test
    fun `离线额度耗尽 钥匙未就绪 蓝牙关闭 或非RKE指令时返回false`() {
        assertFalse(shouldPreferBle(ControlCmd.LockDoor, keyReady = true, offlineLeft = 0, bluetoothEnabled = true, state = BleLinkState.Connected))
        assertFalse(shouldPreferBle(ControlCmd.LockDoor, keyReady = false, offlineLeft = 50, bluetoothEnabled = true, state = BleLinkState.Connected))
        assertFalse(shouldPreferBle(ControlCmd.LockDoor, keyReady = true, offlineLeft = 50, bluetoothEnabled = false, state = BleLinkState.Connected))
        assertFalse(shouldPreferBle(ControlCmd.OpenAir, keyReady = true, offlineLeft = 50, bluetoothEnabled = true, state = BleLinkState.Connected))
        assertFalse(shouldPreferBle(ControlCmd.WindowSlit, keyReady = true, offlineLeft = 50, bluetoothEnabled = true, state = BleLinkState.Connected))
        assertFalse(shouldPreferBle(ControlCmd.SetSentryMode, keyReady = true, offlineLeft = 50, bluetoothEnabled = true, state = BleLinkState.Connected))
    }

    @Test
    fun `扫描频率限制在窗口内前5次无延迟 第6次等待至窗口滑出`() {
        val t0 = 100_000L
        assertEquals(0L, scanThrottleDelayMs(listOf(t0, t0 + 1_000L, t0 + 2_000L), nowMs = t0 + 3_000L))

        val fiveStarts = listOf(t0, t0 + 5_000L, t0 + 10_000L, t0 + 15_000L, t0 + 20_000L)
        assertEquals(5_500L, scanThrottleDelayMs(fiveStarts, nowMs = t0 + 25_000L))
        assertEquals(0L, scanThrottleDelayMs(fiveStarts, nowMs = t0 + SCAN_WINDOW_MS))
    }
}
