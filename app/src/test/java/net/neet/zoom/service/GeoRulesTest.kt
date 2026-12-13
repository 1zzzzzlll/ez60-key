package net.neet.zoom.service

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeoRulesTest {

    @Test
    fun `同一点距离为零 纬度差一度约一百一十一公里`() {
        assertEquals(0.0, GeoRules.distanceMeters(31.0, 121.0, 31.0, 121.0), 0.001)
        val oneDegree = GeoRules.distanceMeters(31.0, 121.0, 32.0, 121.0)
        assertTrue(abs(oneDegree - 111_195.0) < 1_000.0, "oneDegree=$oneDegree")
    }

    @Test
    fun `赤道附近经度零点零零四五度约五百米`() {
        val d = GeoRules.distanceMeters(0.0, 0.0, 0.0, 0.0045)
        assertTrue(abs(d - 500.9) < 15.0, "d=$d")
    }

    @Test
    fun `五百米内判定近车 八百米外判定远车`() {
        assertEquals(true, GeoRules.evaluate(100.0, 20f, prevNear = false))
        assertEquals(false, GeoRules.evaluate(900.0, 20f, prevNear = true))
    }

    @Test
    fun `滞回区保持上一次判定 没有历史按近车`() {
        assertEquals(true, GeoRules.evaluate(650.0, 20f, prevNear = true))
        assertEquals(false, GeoRules.evaluate(650.0, 20f, prevNear = false))
        assertEquals(true, GeoRules.evaluate(650.0, 20f, prevNear = null))
    }

    @Test
    fun `精度过差或没有距离返回未知由调用方回退`() {
        assertNull(GeoRules.evaluate(100.0, 2_000f, prevNear = false))
        assertNull(GeoRules.evaluate(null, 20f, prevNear = false))
    }
}