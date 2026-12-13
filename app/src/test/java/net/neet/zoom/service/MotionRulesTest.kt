package net.neet.zoom.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MotionRulesTest {
    @Test
    fun `亮屏时视为在移动`() {
        assertTrue(MotionRules.moving(screenOn = true, nowMs = 1_000, lastMotionAtMs = 0, episodeStartMs = 0))
    }

    @Test
    fun `熄屏时最近走动过才算移动 停下超过保持时间就不算`() {
        assertFalse(MotionRules.moving(false, nowMs = 100_000, lastMotionAtMs = 0, episodeStartMs = 0))
        assertTrue(MotionRules.moving(false, nowMs = 100_000, lastMotionAtMs = 60_000, episodeStartMs = 0))
    }

    @Test
    fun `持续移动超过上限后不再加快 停下后重新计时`() {
        assertFalse(MotionRules.moving(false, nowMs = 700_000, lastMotionAtMs = 699_000, episodeStartMs = 0))
        assertEquals(800_000L, MotionRules.episodeStart(800_000, lastMotionAtMs = 699_000, episodeStartMs = 0))
        assertEquals(0L, MotionRules.episodeStart(100_000, lastMotionAtMs = 90_000, episodeStartMs = 0))
    }

    @Test
    fun `晃动明显的采样算走动 安静的不算`() {
        val (n0, s0, q0) = still()
        assertFalse(MotionRules.walking(n0, s0, q0))
        val (n1, s1, q1) = walk()
        assertTrue(MotionRules.walking(n1, s1, q1))
    }

    private fun still() = stats(List(32) { 9.8 })
    private fun walk() = stats(List(32) { if (it % 2 == 0) 7.8 else 11.8 })

    private fun stats(samples: List<Double>) = Triple(samples.size, samples.sum(), samples.sumOf { it * it })
}
