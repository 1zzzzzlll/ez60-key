package net.neet.zoom.core.model

/**
 * 远控回执成功后，车况里的开关量经常还是旧值（哨兵尤其明显）。
 * 先钉住这次下发的目标态，等云端跟上或超时再信车况。
 *
 * 字段为 null 表示这一项没钉。全部是纯函数，时间由调用方传入。
 */
data class ControlHold(
    val until: Long,
    val windowsUntil: Long = 0,
    val airUntil: Long = 0,
    val locks: Int? = null,
    val windowsClosed: Boolean? = null,
    val air: AirHold? = null,
    val sentry: Int? = null,
    val charge: ChargeHold? = null,
    val heat: HeatHold? = null,
    val frontDefrost: Int? = null,
    val rearDefrost: Int? = null,
    val purifier: Int? = null,
) {
    /** 一项都没钉了：整条 hold 可以丢。时间窗不算。 */
    val empty: Boolean
        get() = locks == null &&
            windowsClosed == null &&
            air == null &&
            sentry == null &&
            charge == null &&
            heat == null &&
            frontDefrost == null &&
            rearDefrost == null &&
            purifier == null

    companion object {
        /** 开关量钉住的时间。 */
        const val HOLD_MS = 120_000L

        /** 锁/窗钉住的时间：够 TBox 把车况传上来，窗若真没关也能尽快改回「已开」。 */
        const val WINDOW_HOLD_MS = 30_000L

        /** 空调开关与温度钉住的时间：避免云端刚开未更新温度时回闪 32° 占位值。 */
        const val AIR_HOLD_MS = 30_000L
    }
}

data class AirHold(
    val on: Boolean,
    val temp: String = "",
)

data class ChargeHold(
    val on: Boolean,
    val startHm: String,
    val stopHm: String,
    val untilFull: Boolean,
)

data class HeatHold(
    val on: Boolean,
    val hm: String,
)

/** 下发成功后钉住 [applied] 里这条指令改到的那几项，其余沿用旧 hold。 */
fun ControlHold?.pin(request: ControlRequest, applied: VehicleSnapshot, now: Long): ControlHold {
    val cur = this
    val windowCmd = request.cmd == ControlCmd.LockDoor ||
        request.cmd == ControlCmd.CloseWindow ||
        request.cmd == ControlCmd.OpenWindow
    val isFrontDefrost = request.cmd == ControlCmd.OpenAir && !request.args["frontDefrostStatus"].isNullOrBlank()
    val isAirSwitch = (request.cmd == ControlCmd.OpenAir && !isFrontDefrost) || request.cmd == ControlCmd.CloseAir
    return ControlHold(
        until = now + ControlHold.HOLD_MS,
        windowsUntil = when {
            request.cmd == ControlCmd.UnLockDoor -> 0L
            windowCmd -> now + ControlHold.WINDOW_HOLD_MS
            else -> cur?.windowsUntil ?: 0L
        },
        airUntil = if (isAirSwitch) now + ControlHold.AIR_HOLD_MS else cur?.airUntil ?: 0L,
        locks = when (request.cmd) {
            ControlCmd.LockDoor, ControlCmd.UnLockDoor -> applied.driverDoorLock
            else -> cur?.locks
        },
        windowsClosed = when (request.cmd) {
            ControlCmd.LockDoor, ControlCmd.CloseWindow -> true
            ControlCmd.OpenWindow -> false
            ControlCmd.UnLockDoor -> null
            else -> cur?.windowsClosed
        },
        air = when {
            request.cmd == ControlCmd.OpenAir && !isFrontDefrost ->
                AirHold(on = true, temp = applied.airConditioningSetTemperature)
            request.cmd == ControlCmd.CloseAir -> AirHold(on = false)
            else -> cur?.air
        },
        sentry = if (request.cmd == ControlCmd.SetSentryMode) applied.sentry else cur?.sentry,
        charge = if (request.cmd == ControlCmd.ReserveCharge || request.cmd == ControlCmd.CancelReserve) {
            ChargeHold(
                on = applied.chargeReserveOn,
                startHm = applied.chargeStartHm,
                stopHm = applied.chargeStopHm,
                untilFull = applied.chargeUntilFull,
            )
        } else {
            cur?.charge
        },
        heat = if (
            request.cmd == ControlCmd.ReservationBatteryHeating ||
            request.cmd == ControlCmd.CancelReserveBatteryHeating
        ) {
            HeatHold(on = applied.batteryHeatOn, hm = applied.batteryHeatHm)
        } else {
            cur?.heat
        },
        frontDefrost = if (isFrontDefrost) {
            applied.frontDefrosterSwitch
        } else {
            cur?.frontDefrost
        },
        rearDefrost = if (request.cmd == ControlCmd.RearDefrostCtl) applied.rearDefrosterSwitch else cur?.rearDefrost,
        purifier = if (request.cmd == ControlCmd.OpenClosePurifier) applied.airPurifierStatus else cur?.purifier,
    )
}

/** 本车走开会自动锁：把锁钉成已锁，别的钉住项不动。 */
fun ControlHold?.walkAwayLocked(now: Long): ControlHold =
    (this ?: ControlHold(until = 0)).copy(until = now + ControlHold.HOLD_MS, locks = IovSignals.DoorLock.LOCKED)

data class HoldMerge(
    val vehicle: VehicleSnapshot,
    val hold: ControlHold?,
    /** 关窗的钉住到期了，车况里窗还开着、车又锁着：该提醒一句。 */
    val windowsLeftOpen: Boolean = false,
)

/**
 * 把云端新车况 [remote] 和钉住的目标态合起来。
 * 云端已经跟上的项从 hold 里摘掉；没跟上的、还在时间窗内的，继续显示钉住的值。
 * 另外补上几项云端偶尔不带、要从 [prev] 沿用的字段。
 */
fun mergeHeld(prev: VehicleSnapshot, remote: VehicleSnapshot, held: ControlHold?, now: Long): HoldMerge {
    val h = held
    var hold = held
    val live = h != null && now < h.until
    val windowsLive = h != null && now < h.windowsUntil && h.windowsClosed != null
    val airLive = h != null && now < h.airUntil && h.air != null
    if (h != null && !live && !windowsLive && !airLive) hold = null

    /** 单值开关：云端等于钉住值就摘掉，否则继续显示钉住值。 */
    fun <T : Any> settle(pinned: T?, cloud: T, clear: (ControlHold) -> ControlHold): T {
        if (!live || pinned == null) return cloud
        if (cloud == pinned) {
            hold = clear(hold ?: h!!)
            return cloud
        }
        return pinned
    }

    var locks: Int? = null
    if (live && h?.locks != null) {
        val remoteLocked = remote.driverDoorLock != IovSignals.DoorLock.UNLOCKED
        val heldLocked = h.locks != IovSignals.DoorLock.UNLOCKED
        if (remoteLocked == heldLocked) hold = (hold ?: h).copy(locks = null) else locks = h.locks
    }

    var windows: Boolean? = null
    var windowsLeftOpen = false
    if (h != null && h.windowsClosed != null && now >= h.windowsUntil) {
        // 整条已过期时 hold 已经是 null，别把它复活。
        hold = hold?.copy(windowsClosed = null, windowsUntil = 0)
        windowsLeftOpen = h.windowsClosed == true && remote.windowsOpen && remote.doorsLocked
    } else if (h != null && windowsLive) {
        val wantClosed = h.windowsClosed == true
        if (remote.windowsOpen != wantClosed) {
            hold = (hold ?: h).copy(windowsClosed = null, windowsUntil = 0)
        } else {
            windows = !wantClosed
        }
    }

    val cloudSentry = if (remote.sentryFromCloud) remote.sentry else prev.sentry
    val sentry = if (live && h?.sentry != null && !remote.sentryFromCloud) {
        h.sentry
    } else {
        settle(h?.sentry, cloudSentry) { it.copy(sentry = null) }
    }

    var charge: ChargeHold? = null
    if (live && h?.charge != null) {
        if (remote.chargeReserveOn == h.charge.on) hold = (hold ?: h).copy(charge = null) else charge = h.charge
    }

    var heat: HeatHold? = null
    if (live && h?.heat != null) {
        if (remote.batteryHeatOn == h.heat.on) hold = (hold ?: h).copy(heat = null) else heat = h.heat
    }

    val frontDefrost = settle(h?.frontDefrost, remote.frontDefrosterSwitch) { it.copy(frontDefrost = null) }
    val rearDefrost = settle(h?.rearDefrost, remote.rearDefrosterSwitch) { it.copy(rearDefrost = null) }
    val purifier = settle(h?.purifier, remote.airPurifierStatus) { it.copy(purifier = null) }

    var air: AirHold? = null
    if (h != null && h.air != null && now >= h.airUntil) {
        hold = hold?.copy(air = null, airUntil = 0)
    } else if (h != null && airLive) {
        val pinnedAir = h.air
        val caughtUp = if (pinnedAir.on) {
            val wantTemp = parseValidAirTemperature(pinnedAir.temp)
            val remoteTemp = parseValidAirTemperature(remote.airConditioningSetTemperature)
            remote.airOn && (wantTemp == null || remoteTemp == wantTemp)
        } else {
            !remote.airOn
        }
        if (caughtUp) {
            hold = (hold ?: h).copy(air = null, airUntil = 0)
        } else {
            air = pinnedAir
        }
    }

    if (hold?.empty == true) hold = null

    var out = remote.copy(
        sentry = sentry,
        chargeReserveOn = charge?.on ?: remote.chargeReserveOn,
        chargeStartHm = (charge?.startHm ?: remote.chargeStartHm).let {
            if (remote.chargeTasksSynced) it else it.ifBlank { prev.chargeStartHm }
        },
        chargeStopHm = charge?.stopHm ?: remote.chargeStopHm,
        chargeUntilFull = charge?.untilFull ?: remote.chargeUntilFull,
        chargeTasksSynced = remote.chargeTasksSynced || prev.chargeTasksSynced,
        chargeTaskId = remote.chargeTaskId.ifBlank { prev.chargeTaskId },
        batteryHeatOn = heat?.on ?: remote.batteryHeatOn,
        batteryHeatHm = (heat?.hm ?: remote.batteryHeatHm).let {
            if (remote.batteryHeatSynced) it else it.ifBlank { prev.batteryHeatHm }
        },
        batteryHeatTaskId = remote.batteryHeatTaskId.ifBlank { prev.batteryHeatTaskId },
        batteryHeatSynced = remote.batteryHeatSynced || prev.batteryHeatSynced,
        health = if (remote.health.synced) remote.health else prev.health,
        frontDefrosterSwitch = frontDefrost,
        rearDefrosterSwitch = rearDefrost,
        airPurifierStatus = purifier,
    )
    if (locks != null) {
        out = out.copy(
            driverDoorLock = locks,
            passengerDoorLock = locks,
            leftRearDoorLock = locks,
            rightRearDoorLock = locks,
        )
    }
    if (windows != null) {
        val state = if (windows) IovSignals.Window.OPEN else IovSignals.Window.CLOSE
        val degree = if (windows) 1.0 else 0.0
        out = out.copy(
            diverWindow = state,
            passengerWindow = state,
            leftRearWindow = state,
            rightRearWindow = state,
            leftAnteriorWindowDegree = degree,
            rightAnteriorWindowDegree = degree,
            leftRearWindowDegree = degree,
            rightRearWindowDegree = degree,
        )
    }
    if (air != null) {
        out = if (air.on) {
            out.copy(
                airStatus = 1,
                airNestedStatus = 1,
                airConditioningSetTemperature = air.temp.ifBlank { out.airConditioningSetTemperature },
            )
        } else {
            out.copy(
                airStatus = 0,
                airNestedStatus = 0,
                frontReqWindLevel = 0,
                airConditioningHairRatings = 0,
            )
        }
    }
    return HoldMerge(out, hold, windowsLeftOpen)
}
