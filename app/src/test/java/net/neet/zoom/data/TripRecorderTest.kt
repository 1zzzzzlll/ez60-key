package net.neet.zoom.data

import net.neet.zoom.core.model.Trip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TripRecorderTest {
    @Test
    fun `车速先于里程更新且起步有多次短距离上报 20公里仍从出发电量算`() {
        val recorder = TripRecorder()
        recorder.sample(0, 1_000.0, 80)
        recorder.sample(10, 1_000.0, 77, speed = 8.0, powered = true)
        recorder.sample(20, 1_000.2, 76, speed = 12.0, powered = true)
        recorder.sample(30, 1_000.4, 75, speed = 20.0, powered = true)
        recorder.sample(60, 1_004.0, 74, speed = 30.0, powered = true)
        assertNull(recorder.sample(1_200, 1_020.0, 72))

        val trip = assertNotNull(recorder.sample(1_290, 1_020.0, 72))
        assertEquals(20.0, trip.km)
        assertEquals(8, trip.socUsed)
        assertEquals(80, trip.startSoc)
    }

    @Test
    fun `停车帧先更新里程而后更新电量 重启后保留补传窗口`() {
        val recorder = TripRecorder()
        recorder.sample(0, 1_000.0, 80)
        recorder.sample(200, 1_016.0, 77, speed = 60.0, powered = true)
        recorder.sample(300, 1_020.0, 77)
        val restarted = TripRecorder(TripProgress.parse(assertNotNull(recorder.progress).serialize()))
        assertNull(restarted.sample(330, 1_020.0, 72, powered = null))

        val trip = assertNotNull(restarted.sample(390, 1_020.0, 72))
        assertEquals(20.0, trip.km)
        assertEquals(8, trip.socUsed)
        assertEquals(300_000L, trip.endAt)
    }

    @Test
    fun `补传窗口末尾的电量计入行程 过久的停车掉电不计入`() {
        val recorder = TripRecorder()
        recorder.sample(0, 1_000.0, 80)
        recorder.sample(300, 1_020.0, 77)
        assertEquals(8, assertNotNull(recorder.sample(400, 1_020.0, 72)).socUsed)

        recorder.sample(600, 1_030.0, 69)
        assertEquals(3, assertNotNull(recorder.sample(900, 1_030.0, 66)).socUsed)
    }

    @Test
    fun `旧版保存的停车锚点在长时间没取到车况后仍能计算掉电`() {
        val legacy = Trip(0, 0, 1_000.0, 1_000.0, 80, 80)
        val recorder = TripRecorder(TripProgress.parse(legacy.serialize()))
        recorder.sample(1_800, 1_020.0, 72)

        val trip = assertNotNull(recorder.sample(1_890, 1_020.0, 72))
        assertEquals(20.0, trip.km)
        assertEquals(8, trip.socUsed)
    }

    @Test
    fun `插枪后的电量不影响上一趟 且成为下一趟的起点`() {
        val recorder = TripRecorder()
        recorder.sample(0, 1_000.0, 80)
        recorder.sample(300, 1_020.0, 72)
        val first = assertNotNull(recorder.sample(330, 1_020.0, 74, pluggedIn = true))
        assertEquals(8, first.socUsed)
        recorder.sample(600, 1_020.0, 92, pluggedIn = true)
        recorder.sample(900, 1_030.0, 89)
        val second = assertNotNull(recorder.sample(990, 1_030.0, 89))
        assertEquals(3, second.socUsed)
    }

    @Test
    fun `仅靠里程观察到的行驶不会因为缺少电源状态而拆段`() {
        val recorder = TripRecorder()
        recorder.sample(0, 1_000.0, 80, powered = null)
        recorder.sample(100, 1_010.0, 76, powered = null)
        assertNull(recorder.sample(200, 1_020.0, 72, powered = null))

        val trip = assertNotNull(recorder.sample(800, 1_020.0, 72, powered = null))
        assertEquals(20.0, trip.km)
        assertEquals(8, trip.socUsed)
    }

    private fun TripRecorder.sample(
        seconds: Long,
        odo: Double,
        soc: Int,
        speed: Double = 0.0,
        powered: Boolean? = false,
        pluggedIn: Boolean = false,
    ): Trip? = ingest(odo, soc, speed, powered, pluggedIn, now = seconds * 1_000)
}
