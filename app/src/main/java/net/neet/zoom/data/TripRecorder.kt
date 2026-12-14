package net.neet.zoom.data

import net.neet.zoom.core.model.Trip

/** 停车锚点和已起步的行程是两个状态，不能靠行程距离区分。 */
internal data class TripProgress(
    val trip: Trip,
    val started: Boolean,
    val stoppedAt: Long? = null,
) {
    fun serialize(): String = "${trip.serialize()},$started,${stoppedAt ?: ""}"

    companion object {
        fun parse(raw: String): TripProgress? {
            val trip = Trip.parse(raw) ?: return null
            val fields = raw.split(',')
            return TripProgress(
                trip = trip,
                started = fields.getOrNull(6)?.toBooleanStrictOrNull() ?: (trip.km > 0.0),
                stoppedAt = fields.getOrNull(7)?.toLongOrNull(),
            )
        }
    }
}

internal class TripRecorder(initial: TripProgress? = null) {
    var progress = initial
        private set

    /** 返回刚结束的有效行程，当前状态另外保留，下次采样继续。 */
    fun ingest(odo: Double, soc: Int, speed: Double, powered: Boolean?, pluggedIn: Boolean, now: Long): Trip? {
        val previous = progress
        if (previous == null) {
            progress = anchor(odo, soc, now).copy(started = !pluggedIn && speed >= MOVING_KMH)
            return null
        }
        if (odo < previous.trip.endOdo - ODO_EPSILON_KM || now < previous.trip.endAt) return null

        val driving = speed >= MOVING_KMH
        if (pluggedIn) {
            // 插枪后的 SOC 可能已经回升，只能用插枪前最后一份电量。
            progress = anchor(odo, soc, now)
            return previous.completed()
        }

        val stationary = powered != true && !driving
        val stoppedFor = previous.stoppedAt?.let { now - it }
        val settled = stoppedFor != null && (!stationary || stoppedFor >= STOP_SETTLE_MS)
        val finished = if (settled) {
            // 确认帧可能略晚于窗口；只接受紧随其后的同里程电量，避免把停车掉电计进去。
            val confirmsStop = stationary && stoppedFor <= STOP_CONFIRM_MS &&
                odo <= previous.trip.endOdo + ODO_EPSILON_KM
            if (confirmsStop) previous.copy(trip = previous.trip.copy(endSoc = soc)).completed()
            else previous.completed()
        } else null
        val cur = if (settled) anchor(previous.trip.endOdo, previous.trip.endSoc, previous.trip.endAt)
            else previous
        val odoUp = odo > cur.trip.endOdo + ODO_EPSILON_KM
        val moving = driving || odoUp
        if (!cur.started && !moving) {
            progress = anchor(odo, soc, now)
        } else if (powered != false && !moving && now - cur.trip.endAt >= IDLE_MS) {
            progress = anchor(odo, soc, now)
            return cur.completed()
        } else {
            // 下电第一次收到的总里程和 SOC 不一定同一轮更新，留几个轮询周期补齐。
            val stoppedAt = if (stationary) cur.stoppedAt ?: now.takeIf { powered == false }
                else null
            progress = TripProgress(
                trip = cur.trip.copy(
                    endAt = stoppedAt ?: if (moving) now else cur.trip.endAt,
                    endOdo = if (odoUp) odo else cur.trip.endOdo,
                    endSoc = soc,
                ),
                started = true,
                stoppedAt = stoppedAt,
            )
        }
        return finished
    }

    private fun TripProgress.completed(): Trip? = trip.takeIf { started && it.km + 1e-6 >= MIN_KM }

    private fun anchor(odo: Double, soc: Int, now: Long) =
        TripProgress(Trip(now, now, odo, odo, soc, soc), started = false)

    companion object {
        const val MIN_KM = 0.5
        const val IDLE_MS = 10 * 60_000L
        private const val STOP_SETTLE_MS = 90_000L
        private const val STOP_CONFIRM_MS = 120_000L
        private const val MOVING_KMH = 1.0
        private const val ODO_EPSILON_KM = 0.05
    }
}
