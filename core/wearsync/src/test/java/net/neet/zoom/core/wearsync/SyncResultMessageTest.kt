package net.neet.zoom.core.wearsync

import kotlin.test.Test
import kotlin.test.assertEquals

class SyncResultMessageTest {

    @Test
    fun `每种结果对应一句提示`() {
        assertEquals("已同步到 Galaxy Watch", syncResultMessage(WatchSessionSync.Result.Success("Galaxy Watch")))
        assertEquals(
            "本机不支持与手表同步，请在手表上直接登录",
            syncResultMessage(WatchSessionSync.Result.NoGoogleServices),
        )
        assertEquals(
            "未找到手表，请确认手表在身边并已连接、已安装手表端应用和 Google 服务；也可以在手表上直接登录",
            syncResultMessage(WatchSessionSync.Result.NoWatch),
        )
        assertEquals(
            "未收到 Galaxy Watch 的回执，请确认手表在身边并已连接、已安装手表端应用和 Google 服务；也可以在手表上直接登录",
            syncResultMessage(WatchSessionSync.Result.NoReply("Galaxy Watch")),
        )
        assertEquals(
            "同步到 Galaxy Watch 失败：同步数据版本不符",
            syncResultMessage(WatchSessionSync.Result.Failed("Galaxy Watch", "同步数据版本不符")),
        )
    }
}
