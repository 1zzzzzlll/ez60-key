package net.neet.zoom.core.common

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagTest {
    @Test
    fun `token 和 PIN 会被打码`() {
        val out = Diag.redact("exec UnLockDoor token=abcdef pin=123456")
        assertFalse(out.contains("abcdef"))
        assertFalse(out.contains("123456"))
        assertTrue(out.contains("token=*"))
        assertTrue(out.contains("pin=*"))
    }

    @Test
    fun `长 hex 当密钥打码，MAC 和短码保留`() {
        val mac = "AA:BB:CC:DD:EE:FF"
        val key = "a".repeat(32)
        val out = Diag.redact("scan $mac key=$key code=3")
        assertTrue(out.contains(mac))
        assertTrue(out.contains("code=3"))
        assertFalse(out.contains(key))
    }

    @Test
    fun `长接口路径不被当成 base64 整条吃掉`() {
        val path = "/api-content/appActivity/v2/activitiesEnter/1834567"
        val out = Diag.redact("POST $path → 200 code=401 913ms")
        assertTrue(out.contains(path), out)
        assertTrue(out.contains("code=401"))
    }

    @Test
    fun `路径里的长段和路径外的长 base64 照样打码`() {
        val ticket = "Ab3dEf6hIj9kLm2nOp5qRs8tUv"
        val blob = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVphYmNkZWZnaGlqa2xtbm9w"
        val out = Diag.redact("GET /app-third/api/share/$ticket → 200 blob $blob")
        assertTrue(out.contains("/app-third/api/share/*"), out)
        assertFalse(out.contains(ticket))
        assertFalse(out.contains(blob))
        assertTrue(out.contains("…b64"))
    }

    @Test
    fun `hasPin 这种字段名不被当成 PIN`() {
        val out = Diag.redact("submit UnLockDoor hasPin=false state=Idle")
        assertTrue(out.contains("hasPin=false"))
        assertTrue(out.contains("state=Idle"))
    }
}
