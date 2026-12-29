package net.neet.zoom.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForegroundPackageRulesTest {

    @Test
    fun `无任何事件时没有前台应用`() {
        assertNull(currentForegroundPackage(emptyList()))
    }

    @Test
    fun `最近一次切到前台的应用是当前前台应用`() {
        val events = listOf(
            FgEvent(at = 100L, pkg = "com.android.launcher", foreground = true),
            FgEvent(at = 200L, pkg = "com.cma.yuemaxk", foreground = true),
            FgEvent(at = 300L, pkg = "com.android.launcher", foreground = false),
        )
        assertEquals("com.cma.yuemaxk", currentForegroundPackage(events))
    }

    @Test
    fun `应用退到后台后不再算前台 直到另一个应用切到前台`() {
        val events = listOf(
            FgEvent(at = 100L, pkg = "com.cma.yuemaxk", foreground = true),
            FgEvent(at = 200L, pkg = "com.cma.yuemaxk", foreground = false),
        )
        assertNull(currentForegroundPackage(events))

        val relaunch = events + FgEvent(at = 300L, pkg = "net.neet.zoom", foreground = true)
        assertEquals("net.neet.zoom", currentForegroundPackage(relaunch))
    }

    @Test
    fun `乱序到达的事件按时间戳排序后判定`() {
        val events = listOf(
            FgEvent(at = 300L, pkg = "net.neet.zoom", foreground = true),
            FgEvent(at = 100L, pkg = "com.cma.yuemaxk", foreground = true),
        )
        assertEquals("net.neet.zoom", currentForegroundPackage(events))
    }

    @Test
    fun `目标应用切到前台时进入让路 并只在状态变化时返回 true`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        assertTrue(rules.update("com.cma.yuemaxk"))
        assertTrue(rules.yielded)
        assertFalse(rules.update("com.cma.yuemaxk"))
        assertTrue(rules.yielded)
    }

    @Test
    fun `其他应用切到前台时退出让路`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        rules.update("com.cma.yuemaxk")
        assertTrue(rules.update("com.android.launcher"))
        assertFalse(rules.yielded)
        assertFalse(rules.update("com.android.launcher"))
    }

    @Test
    fun `没有前台应用时退出让路`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        rules.update("com.cma.yuemaxk")
        assertTrue(rules.update(null))
        assertFalse(rules.yielded)
    }

    @Test
    fun `未授权时永远不进入让路`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        assertFalse(rules.update("com.cma.yuemaxk", granted = false))
        assertFalse(rules.yielded)
    }

    @Test
    fun `授权被收回时如果正在让路则退出让路`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        rules.update("com.cma.yuemaxk")
        assertTrue(rules.update("com.cma.yuemaxk", granted = false))
        assertFalse(rules.yielded)
    }

    @Test
    fun `让路期间目标应用退出再进入时再次进入让路`() {
        val rules = YieldRules(target = "com.cma.yuemaxk")
        rules.update("com.cma.yuemaxk")
        rules.update("net.neet.zoom")
        assertFalse(rules.yielded)
        assertTrue(rules.update("com.cma.yuemaxk"))
        assertTrue(rules.yielded)
    }
}
