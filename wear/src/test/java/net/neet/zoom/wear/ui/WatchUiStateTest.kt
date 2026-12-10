package net.neet.zoom.wear.ui

import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchUiStateTest {

    @Test
    fun `通道状态按钥匙 连接 寻找 蓝牙 云端的顺序判定`() {
        assertEquals(
            ChannelStatus.KeyNotReady,
            channelOf(keyReady = false, ble = BleLinkState.Connected, rkeReady = true, bluetoothEnabled = true),
        )
        assertEquals(
            ChannelStatus.Ble,
            channelOf(keyReady = true, ble = BleLinkState.Connected, rkeReady = true, bluetoothEnabled = true),
        )
        assertEquals(
            ChannelStatus.Searching,
            channelOf(keyReady = true, ble = BleLinkState.Nearby, rkeReady = false, bluetoothEnabled = true),
        )
        assertEquals(
            ChannelStatus.BluetoothOff,
            channelOf(keyReady = true, ble = BleLinkState.Idle, rkeReady = false, bluetoothEnabled = false),
        )
        assertEquals(
            ChannelStatus.Cloud,
            channelOf(keyReady = true, ble = BleLinkState.Idle, rkeReady = false, bluetoothEnabled = true),
        )
    }

    @Test
    fun `尾门在保持期内不被云端数据改回 到期后改用云端数据`() {
        val prev = VehicleSnapshot(trunk = IovSignals.Door.OPEN, energyTrunk = 1)
        val stale = VehicleSnapshot()
        val hold = TrunkHold(open = true, until = 1_000L)

        assertTrue(stale.keepTrunk(prev, hold, now = 999L).trunkOpen)
        assertFalse(stale.keepTrunk(prev, hold, now = 1_000L).trunkOpen)
        assertFalse(stale.keepTrunk(prev, null, now = 0L).trunkOpen)
    }

    @Test
    fun `车况文案`() {
        val vehicle = VehicleSnapshot(
            driverDoorLock = IovSignals.DoorLock.UNLOCKED,
            airStatus = 1,
            airConditioningSetTemperature = "26",
        )

        assertEquals("未锁门", lockText(vehicle))
        assertEquals("尾门已关", trunkText(vehicle))
        assertEquals("空调开 · 26°C", airText(vehicle))
        assertEquals("空调关", airText(VehicleSnapshot()))
        assertEquals("尚未获取车况", updatedText(statusAt = 0L, now = 5L))
        assertEquals("刚刚更新", updatedText(statusAt = 1_000L, now = 30_000L))
        assertEquals("2 分钟前更新", updatedText(statusAt = 1_000L, now = 121_000L))
    }

    @Test
    fun `车况过期时通道一行带上更新时间 不过期时保持原样`() {
        val fresh = WatchUiState(channel = ChannelStatus.Cloud, statusAt = 1_000L)

        assertEquals("云端控车", channelText(fresh, now = 30_000L))
        // 刚刷新失败时数据还新，也要标出它是什么时候取到的。
        assertEquals("云端控车 · 刚刚更新", channelText(fresh.copy(statusStale = true), now = 30_000L))
        assertEquals("云端控车 · 6 分钟前更新", channelText(fresh.copy(statusStale = true), now = 400_000L))
        assertEquals(
            "蓝牙已连接 · 6 分钟前更新",
            channelText(fresh.copy(statusStale = true, channel = ChannelStatus.Ble), now = 400_000L),
        )
        // 没有刷新的这段时间里数据自己变旧了，同样要标出时间。
        assertEquals("云端控车 · 6 分钟前更新", channelText(fresh, now = 400_000L))
    }

    @Test
    fun `车况超过五分钟才算旧数据`() {
        assertFalse(isStatusOld(statusAt = 1_000L, now = 1_000L + 5 * 60_000L))
        assertTrue(isStatusOld(statusAt = 1_000L, now = 1_000L + 5 * 60_000L + 1L))
        assertFalse(isStatusOld(statusAt = 0L, now = 100_000L))
    }
}
