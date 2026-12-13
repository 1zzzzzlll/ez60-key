package net.neet.zoom.service

import net.neet.zoom.core.model.VehicleSnapshot

/** 洗车/维修模式每一轮检查的结论。 */
sealed interface WashAction {
    /** 车没锁，不用管。 */
    data object None : WashAction
    /** 这一轮不动作。 */
    data object Wait : WashAction
    /** 车锁着，该解锁。 */
    data object Unlock : WashAction
    /** 连续几轮没能解锁，进入暂停。 */
    data object Paused : WashAction
}

/**
 * 洗车/维修模式的判定：只看车况和时间，不碰 Android，方便单测。
 * 调用方负责拉车况、下发，并把下发结果告诉 [failed]。
 */
class WashModeRules {
    private var lastAttemptAt: Long? = null
    private var streak = 0

    /** 上一轮下发时就被拒绝、已经计过数：之后车还锁着不再重复计。 */
    private var lastCounted = false
    private var pausedUntil = 0L

    fun check(snapshot: VehicleSnapshot?, now: Long): WashAction {
        if (now < pausedUntil) return WashAction.Wait
        if (snapshot == null || snapshot.stale) return WashAction.Wait
        if (!snapshot.doorsLocked) {
            lastAttemptAt = null
            streak = 0
            return WashAction.None
        }
        if (snapshot.moving || snapshot.poweredOn) return WashAction.Wait
        val last = lastAttemptAt
        if (last != null && now - last < SETTLE_MS) return WashAction.Wait
        if (last != null && !lastCounted) {
            // 上一轮下发被收下了，车却还锁着：那一轮算没成功。
            streak++
            lastCounted = true
        }
        if (streak >= MAX_STREAK) return pause(now)
        lastAttemptAt = now
        lastCounted = false
        return WashAction.Unlock
    }

    /** 下发被拒绝。返回 true 表示因此进入暂停。 */
    fun failed(now: Long): Boolean {
        if (lastCounted) return false
        lastCounted = true
        streak++
        if (streak < MAX_STREAK) return false
        pause(now)
        return true
    }

    private fun pause(now: Long): WashAction {
        streak = 0
        pausedUntil = now + PAUSE_MS
        return WashAction.Paused
    }

    companion object {
        /** 下发后等这么久，车况才会反映解锁结果；期间不重复下发。 */
        private const val SETTLE_MS = 90_000L

        /** 连续这么多轮没能让车变成未锁就暂停，避免对着锁不上的车反复空发。 */
        private const val MAX_STREAK = 3

        private const val PAUSE_MS = 10 * 60_000L

        /** 洗车/维修模式最多保持这么久，到期自动关闭。 */
        private const val LIMIT_MS = 12 * 3_600_000L

        fun expired(enabledAt: Long, now: Long): Boolean = now - enabledAt >= LIMIT_MS
    }
}
