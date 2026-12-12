package net.neet.zoom.core.control

import net.neet.zoom.core.common.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ControlErrorMappingTest {

    @Test
    fun `code 1005 非常用设备映射为短信验证`() {
        val out = mapControlError(Outcome.Err("非用户常用设备！", code = "1005"), hadPin = false)
        val err = assertIs<Outcome.Err>(out)
        assertEquals(CloudControlImpl.SMS_REQUIRED, err.message)
        assertEquals("1005", err.code)
    }

    @Test
    fun `code 1004 映射为普通短信验证`() {
        val out = mapControlError(Outcome.Err("需要短信校验", code = "1004"), hadPin = true)
        val err = assertIs<Outcome.Err>(out)
        assertEquals(CloudControlImpl.SMS_REQUIRED, err.message)
        assertEquals("1004", err.code)
    }

    @Test
    fun `未带PIN时 code 3 映射为需要输入PIN 不带错误码`() {
        val out = mapControlError(Outcome.Err("需要控车PIN", code = "3"), hadPin = false)
        val err = assertIs<Outcome.Err>(out)
        assertEquals(CloudControlImpl.PIN_REQUIRED, err.message)
        assertNotEquals(CloudControlImpl.PIN_WRONG_CODE, err.code)
    }

    @Test
    fun `已带PIN时被拒 映射为 PIN_WRONG_CODE 并保留服务端原始提示`() {
        val serverMsg = "控车码错误，还剩4次机会"
        val out = mapControlError(Outcome.Err(serverMsg, code = "3"), hadPin = true)
        val err = assertIs<Outcome.Err>(out)
        assertEquals(CloudControlImpl.PIN_REQUIRED, err.message)
        assertEquals(CloudControlImpl.PIN_WRONG_CODE, err.code)
        assertEquals(serverMsg, err.cause?.message)
    }

    @Test
    fun `重复挑战和临时鉴权失败不会被当作已保存 PIN 错误`() {
        val challenge = Outcome.Err("需要控车PIN", code = "3")
        val error = assertIs<Outcome.Err>(mapControlError(challenge, hadPin = true))
        assertEquals(CloudControlImpl.PIN_REQUIRED, error.message)
        assertNotEquals(CloudControlImpl.PIN_WRONG_CODE, error.code)

        val transient = Outcome.Err("鉴权服务暂时不可用", code = "500")
        assertEquals(transient, mapControlError(transient, hadPin = true))
    }

    @Test
    fun `网关 code 4000 说上一条没完成 要等它跑完再发`() {
        assertTrue(isPreviousUnfinished(Outcome.Err("上一个指令还没完成", code = "4000")))
    }

    @Test
    fun `code 4000 的长周期限频不是在途指令 不能傻等`() {
        assertFalse(isPreviousUnfinished(Outcome.Err("15分钟内已下发与预备唤醒", code = "4000")))
        assertFalse(isPreviousUnfinished(Outcome.Err("今日下发次数已达上限", code = "4000")))
    }

    @Test
    fun `不走 4000 的通道回原话说到上一条没完成也认`() {
        assertTrue(isPreviousUnfinished(Outcome.Err("上一条指令还没执行完")))
    }

    @Test
    fun `其它失败不当成在途指令`() {
        assertFalse(isPreviousUnfinished(Outcome.Err("车辆拒绝")))
        assertFalse(isPreviousUnfinished(Outcome.Err("车辆可能未联网或休眠", code = "500")))
        assertFalse(isPreviousUnfinished(Outcome.Err("上一条指令执行失败", code = "500")))
    }
}
