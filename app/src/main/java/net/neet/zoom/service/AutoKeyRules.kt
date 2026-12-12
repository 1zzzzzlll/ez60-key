package net.neet.zoom.service

import net.neet.zoom.core.model.VehicleSnapshot

/** 自动开闭锁的决策结果。 */
sealed interface AutoKeyAction {
    data object None : AutoKeyAction
    data object Unlock : AutoKeyAction
    data object Lock : AutoKeyAction
    data object SkipLocked : AutoKeyAction
    data object SkipDoorOpen : AutoKeyAction
}

/**
 * 无感开闭锁的纯判定逻辑：不碰 Android、不看时钟，方便单测。
 * 调用方负责「进入 Connected 边沿」「走远 10 秒」等时序。
 */
class AutoKeyRules(private val unlockRssi: Int = -70) {

    /**
     * 靠近解锁待命。解锁成功后置 false，走远处理完恢复。
     * 否则站在车边手动锁车后，下一次状态抖动会被反复自动解锁。
     */
    var armedUnlock: Boolean = true
        private set

    fun approachAction(
        rssis: List<Int>,
        snapshot: VehicleSnapshot?,
        offlineLeft: Int,
    ): AutoKeyAction {
        if (!armedUnlock) return AutoKeyAction.None
        val strongest = rssis.maxOrNull() ?: return AutoKeyAction.None
        if (strongest < unlockRssi) return AutoKeyAction.None
        if (offlineLeft <= 0) return AutoKeyAction.None
        // 车况拉不到或已过期就按未知处理：宁可不解锁，也不在行驶中开车门。
        if (snapshot == null || snapshot.stale) return AutoKeyAction.None
        if (snapshot.moving || snapshot.poweredOn) return AutoKeyAction.None
        return AutoKeyAction.Unlock
    }

    fun decidedUnlock() {
        armedUnlock = false
    }

    fun walkAwayAction(snapshot: VehicleSnapshot?): AutoKeyAction {
        // 车况拉不到按未锁保守处理：重复上锁无副作用，漏锁有后果。
        if (snapshot == null) return AutoKeyAction.Lock
        if (snapshot.doorsLocked) return AutoKeyAction.SkipLocked
        if (snapshot.anyDoorOpen) return AutoKeyAction.SkipDoorOpen
        return AutoKeyAction.Lock
    }

    fun decidedWalkAway() {
        armedUnlock = true
    }
}