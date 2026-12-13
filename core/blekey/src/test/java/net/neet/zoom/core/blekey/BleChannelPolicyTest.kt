package net.neet.zoom.core.blekey

import net.neet.zoom.core.model.ControlCmd
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
    fun `手表主动查找模式可以在还未发现车辆时先试蓝牙`() {
        listOf(BleLinkState.Idle, BleLinkState.Scanning).forEach { state ->
            assertTrue(shouldPreferBle(ControlCmd.UnLockDoor, true, 10, true, state, discover = true))
            assertFalse(shouldPreferBle(ControlCmd.OpenAir, true, 10, true, state, discover = true))
            assertFalse(shouldPreferBle(ControlCmd.LockDoor, false, 10, true, state, discover = true))
        }
    }

    @Test
    fun `蓝牙被挡住时给出挡在那一关的具体原因`() {
        assertEquals(
            "no-rke-code",
            bleBlockReason(ControlCmd.OpenAir, true, 50, true, BleLinkState.Connected),
        )
        assertEquals(
            "key-not-ready",
            bleBlockReason(ControlCmd.LockDoor, false, 50, true, BleLinkState.Connected),
        )
        assertEquals(
            "offline-quota-empty",
            bleBlockReason(ControlCmd.LockDoor, true, 0, true, BleLinkState.Connected),
        )
        assertEquals(
            "bluetooth-off-or-no-permission",
            bleBlockReason(ControlCmd.LockDoor, true, 50, false, BleLinkState.Connected),
        )
        assertEquals(
            "not-near-car",
            bleBlockReason(ControlCmd.LockDoor, true, 50, true, BleLinkState.Idle),
        )
        assertNull(bleBlockReason(ControlCmd.LockDoor, true, 50, true, BleLinkState.Nearby))
        assertNull(bleBlockReason(ControlCmd.LockDoor, true, 50, true, BleLinkState.Idle, discover = true))
    }

    @Test
    fun `原因判定与优先走蓝牙的判定在所有组合上一致`() {
        val states = BleLinkState.entries
        val cmds = listOf(ControlCmd.LockDoor, ControlCmd.UnLockDoor, ControlCmd.OpenAir)
        for (cmd in cmds) {
            for (state in states) {
                for (keyReady in listOf(true, false)) {
                    for (offline in listOf(0, 50)) {
                        for (bt in listOf(true, false)) {
                            for (discover in listOf(true, false)) {
                                val reason = bleBlockReason(cmd, keyReady, offline, bt, state, discover)
                                assertEquals(
                                    reason == null,
                                    shouldPreferBle(cmd, keyReady, offline, bt, state, discover),
                                    "cmd=$cmd state=$state key=$keyReady offline=$offline bt=$bt discover=$discover",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `候选设备按地址去重取最强信号 从强到弱排序并限量`() {
        val list = listOf(
            AdvCandidate("AA:BB:CC:DD:EE:01", -90),
            AdvCandidate("aa:bb:cc:dd:ee:01", -80),
            AdvCandidate("AA:BB:CC:DD:EE:02", -70),
            AdvCandidate("AA:BB:CC:DD:EE:03", -85),
            AdvCandidate("AA:BB:CC:DD:EE:04", -60),
        )
        val ranked = rankCandidates(list, limit = 3)
        assertEquals(3, ranked.size)
        assertEquals(
            listOf("AA:BB:CC:DD:EE:04", "AA:BB:CC:DD:EE:02", "AA:BB:CC:DD:EE:01"),
            ranked.map { it.address },
        )
        assertEquals(-80, ranked[2].rssi)
        assertTrue(rankCandidates(emptyList(), limit = 3).isEmpty())
    }

    @Test
    fun `瞬断和握手超时可以重试 配对未完成和坏钥匙不反复握手`() {
        assertTrue(retryableHandshakeFailure("蓝牙连接断开"))
        assertTrue(retryableHandshakeFailure("蓝牙钥匙握手超时"))
        assertFalse(retryableHandshakeFailure("车辆蓝牙配对未完成"))
        assertFalse(retryableHandshakeFailure("钥匙材料解密失败，请重新下载数字钥匙"))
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
