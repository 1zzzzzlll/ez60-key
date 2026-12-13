package net.neet.zoom.service

/** 判断手机是不是正在走动，决定蓝牙搜索用快速还是省电。 */
internal object MotionRules {
    /** 最后一次走动之后，快速搜索还保持多久。 */
    const val HOLD_MS = 45_000L

    /** 连续走动超过这么久就先让位给省电，停下歇一会儿后重新计时。 */
    const val EPISODE_MAX_MS = 600_000L

    /** 加速度（去掉重力后的波动）方差超过它算在走动。 */
    private const val WALK_VARIANCE = 0.5

    fun moving(screenOn: Boolean, nowMs: Long, lastMotionAtMs: Long, episodeStartMs: Long): Boolean {
        if (screenOn) return true
        if (nowMs - lastMotionAtMs >= HOLD_MS) return false
        return nowMs - episodeStartMs < EPISODE_MAX_MS
    }

    /** 歇够了再走算新的一段；一直没停就沿用原来的起点。 */
    fun episodeStart(nowMs: Long, lastMotionAtMs: Long, episodeStartMs: Long): Long =
        if (nowMs - lastMotionAtMs >= HOLD_MS) nowMs else episodeStartMs

    fun walking(count: Int, sum: Double, sumSq: Double): Boolean {
        if (count == 0) return false
        val mean = sum / count
        return sumSq / count - mean * mean > WALK_VARIANCE
    }
}
