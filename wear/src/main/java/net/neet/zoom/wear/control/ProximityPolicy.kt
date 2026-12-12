package net.neet.zoom.wear.control

import net.neet.zoom.core.model.ControlCmd

/** Require sustained signal and use different thresholds so one weak sample cannot lock the car. */
internal class ProximityPolicy {
    private var near = false
    private var count = 0

    fun observe(rssi: Int?): ControlCmd? {
        val candidate = if (near) rssi != null && rssi <= -78 else rssi != null && rssi >= -62
        if (!candidate) {
            count = 0
            return null
        }
        if (++count < 3) return null
        // A failed command can retry after another complete run of samples.
        count = 0
        return if (near) ControlCmd.LockDoor else ControlCmd.UnLockDoor
    }

    fun applied(cmd: ControlCmd) {
        count = 0
        near = cmd == ControlCmd.UnLockDoor
    }

    // 手动锁车时仍视为人在旁边，直到有真实的离车信号再允许下一次靠近解锁。
    fun manualLock() {
        count = 0
        near = true
    }
}
