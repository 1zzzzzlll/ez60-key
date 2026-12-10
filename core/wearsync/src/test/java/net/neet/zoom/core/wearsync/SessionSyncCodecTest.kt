package net.neet.zoom.core.wearsync

import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.Session
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionSyncCodecTest {
    private val session = Session(
        token = "t",
        refreshToken = "r",
        mobile = "13800001234",
        communityUserId = "c",
        memberId = "m",
        iovUserId = "i",
        nickname = "n",
        avatarUrl = "a",
        carId = "car",
        vin = "VIN1",
        plate = "苏A12345",
        carName = "我的车",
        seriesName = "EZ-60",
        seriesCode = "J90K",
        netLinkCar = 1,
        isNev = true,
        communityToken = "ct",
        featuresRaw = "{}",
    )

    @Test
    fun `登录态编码后再解码得到同一份内容`() {
        assertEquals(Outcome.Ok(session), SessionSyncCodec.decode(SessionSyncCodec.encode(session)))
    }

    @Test
    fun `版本不符时拒绝保存`() {
        val text = SessionSyncCodec.encode(session).toString(Charsets.UTF_8).replace("\"v\":1", "\"v\":2")

        val out = SessionSyncCodec.decode(text.toByteArray(Charsets.UTF_8)) as Outcome.Err

        assertEquals("同步数据版本不符", out.message)
    }

    @Test
    fun `内容损坏时拒绝保存`() {
        val out = SessionSyncCodec.decode("not json".toByteArray()) as Outcome.Err

        assertEquals("同步数据损坏", out.message)
    }

    @Test
    fun `缺少社区票据时拒绝保存`() {
        val out = SessionSyncCodec.decode(SessionSyncCodec.encode(session.copy(communityToken = ""))) as Outcome.Err

        assertEquals("同步数据缺少登录票据", out.message)
    }

    @Test
    fun `回执可以往返 损坏的回执返回空`() {
        val reply = SessionSyncReply(ok = true, plate = "苏A12345")

        assertEquals(reply, SessionSyncCodec.decodeReply(SessionSyncCodec.encodeReply(reply)))
        assertNull(SessionSyncCodec.decodeReply("x".toByteArray()))
    }
}
