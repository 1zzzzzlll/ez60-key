package net.neet.zoom.core.control

import net.neet.zoom.core.common.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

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
}
