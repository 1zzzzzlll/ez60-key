package net.neet.zoom.core.blekey

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandshakeRetryTest {
    @Test
    fun `链路断开或超时值得立刻重试一次`() {
        assertTrue(retryableHandshakeFailure("蓝牙连接断开（GATT status=19）"))
        assertTrue(retryableHandshakeFailure("蓝牙连接断开（GATT status=22）"))
        assertTrue(retryableHandshakeFailure("蓝牙钥匙握手超时"))
    }

    @Test
    fun `材料与地址类错误不重试`() {
        assertFalse(retryableHandshakeFailure("钥匙材料解密失败，请重新下载数字钥匙"))
        assertFalse(retryableHandshakeFailure("蓝牙地址非法：AA:BB"))
    }
}