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

/** 手机相对车辆的远近，由已连接链路的 RSSI 推出。 */
enum class Proximity { UNKNOWN, NEAR, FAR }

/** 链路通断边沿到来时该做什么：启动一个动作、只取消进行中的动作，或什么都不做。 */
enum class LinkEdgeAction { None, Approach, WalkAway, CancelUnlock, CancelWalkAway }

/**
 * 无感开闭锁的纯判定逻辑：不碰 Android、不看时钟，方便单测。
 * 调用方负责「进入 Connected 边沿」「走远 10 秒」等时序。
 */
class AutoKeyRules(private val unlockRssi: Int = -70, private val walkAwayRssi: Int = -86) {

    private var linkConnected = false

    /**
     * 靠近解锁待命。解锁成功后置 false，走远处理完恢复。
     * 否则站在车边手动锁车后，下一次状态抖动会被反复自动解锁。
     */
    var armedUnlock: Boolean = true
        private set

    var proximity: Proximity = Proximity.UNKNOWN
        private set

    private var farStreak = 0

    /**
     * 喂入一次链路 RSSI 并更新远近。蓝牙连接要到信号很弱时才断，只靠断链判断「离开」
     * 会等到人走出很远；这里在连着时就按信号强弱判断。
     */
    fun observeRssi(rssi: Int?): Proximity {
        if (rssi == null) {
            farStreak = 0
            proximity = Proximity.UNKNOWN
        } else if (rssi >= unlockRssi) {
            farStreak = 0
            proximity = Proximity.NEAR
        } else if (rssi < walkAwayRssi) {
            farStreak++
            if (farStreak >= FAR_SAMPLES) proximity = Proximity.FAR
        } else {
            farStreak = 0
        }
        return proximity
    }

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

    /**
     * 链路通断的边沿决策。[yielding] 为真表示这次断开是为悦马星空主动让路——
     * 人还在车边，绝不能当成走远去锁车。
     */
    fun onLinkState(connected: Boolean, autoEnabled: Boolean, yielding: Boolean): LinkEdgeAction {
        val was = linkConnected
        linkConnected = connected
        if (connected == was) return LinkEdgeAction.None
        if (connected) {
            return if (autoEnabled && !yielding) LinkEdgeAction.Approach else LinkEdgeAction.CancelWalkAway
        }
        if (autoEnabled && !yielding) return LinkEdgeAction.WalkAway
        return LinkEdgeAction.CancelUnlock
    }

    private companion object {
        /** 每 3 秒一个读数，连续三次偏弱才算走远，避免一次抖动就锁车。 */
        const val FAR_SAMPLES = 3
    }
}