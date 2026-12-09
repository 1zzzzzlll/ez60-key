package net.neet.zoom.widget

import android.content.Context
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.WidgetVehicleState
import net.neet.zoom.core.model.resolvedAirTemp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 小组件不能拿 ViewModel，也不该在每次桌面重绘时去发 `UpCarCondition` 唤醒车端。
 * 所以 App 每次成功拉到车况就往这里写一份，小组件优先读这份缓存渲染。
 *
 * 用普通 SharedPreferences：小组件进程和 App 进程可能不同，
 * EncryptedSharedPreferences 在小组件里初始化很慢，而这里没有敏感信息。
 */
object WidgetSnapshot {
    private const val FILE = "zoom_widget"

    private const val SOC = "soc"
    private const val LEGACY_RANGE = "range"
    private const val EV_RANGE = "ev_range"
    private const val OIL_RANGE = "oil_range"
    private const val LOCKED = "locked"
    private const val CHARGING = "charging"
    private const val AIR = "air"
    private const val AIR_TEMP = "air_temp"
    private const val WINDOWS_OPEN = "windows_open"
    private const val TRUNK_OPEN = "trunk_open"
    private const val SUNROOF_OPEN = "sunroof_open"
    private const val SENTRY_ON = "sentry_on"
    private const val SENTRY_LV = "sentry_lv"
    private const val FRONT_DEFROST_ON = "front_defrost_on"
    private const val REAR_DEFROST_ON = "rear_defrost_on"
    private const val PLATE = "plate"
    private const val AT = "at"
    private const val SIGNED_IN = "signed_in"
    private const val OPTIMISTIC_UNTIL = "optimistic_until"

    private const val OPTIMISTIC_HOLD_MS = 25_000L

    data class Data(
        val soc: Int = -1,
        val evRangeKm: Int = -1,
        /** 燃油续航（km），纯电车为 `-1`。 */
        val oilRangeKm: Int = -1,
        val locked: Boolean = true,
        val charging: Boolean = false,
        val airOn: Boolean = false,
        val airTemp: String = "",
        val windowsOpen: Boolean = false,
        val trunkOpen: Boolean = false,
        val sunroofOpen: Boolean = false,
        val sentryOn: Boolean = false,
        val sentryLv: Int = 1,
        val frontDefrostOn: Boolean = false,
        val rearDefrostOn: Boolean = false,
        val plate: String = "",
        val updatedAt: Long = 0L,
        val signedIn: Boolean = false,
        val optimisticUntil: Long = 0L,
    ) {
        val known: Boolean get() = soc >= 0

        val hasFuel: Boolean get() = oilRangeKm >= 0

        /** 综合续航总公里数：增程车为电续航 + 油续航，纯电车为电续航；无有效读数时返回 -1。 */
        val totalRangeKm: Int
            get() = when {
                !known -> -1
                hasFuel -> evRangeKm.coerceAtLeast(0) + oilRangeKm.coerceAtLeast(0)
                evRangeKm >= 0 -> evRangeKm
                else -> -1
            }

        /** 超过 30 分钟就当过期，界面上要标出来，别让用户拿旧电量做决定。 */
        val stale: Boolean
            get() = updatedAt > 0 && System.currentTimeMillis() - updatedAt > 30 * 60_000L

        val timeText: String
            get() = if (updatedAt <= 0) {
                "未同步"
            } else {
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updatedAt))
            }

        fun toVehicleState(): WidgetVehicleState = WidgetVehicleState(
            locked = locked,
            airOn = airOn,
            airTemp = airTemp,
            windowsOpen = windowsOpen,
            trunkOpen = trunkOpen,
            sunroofOpen = sunroofOpen,
            sentryOn = sentryOn,
            sentryLv = sentryLv,
            frontDefrostOn = frontDefrostOn,
            rearDefrostOn = rearDefrostOn,
        )

        /** 控车下发成功后的乐观更新，并钉住开关状态 [holdMs] 避免云端旧缓存回闪。 */
        fun applyOptimistic(
            request: ControlRequest,
            now: Long = System.currentTimeMillis(),
            holdMs: Long = OPTIMISTIC_HOLD_MS,
        ): Data {
            val base = copy(updatedAt = now, signedIn = true)
            return when (request.cmd) {
                ControlCmd.LockDoor -> base.copy(locked = true, windowsOpen = false, optimisticUntil = now + holdMs)
                ControlCmd.UnLockDoor -> base.copy(locked = false, optimisticUntil = now + holdMs)
                ControlCmd.OpenAir -> {
                    val defrost = request.args["frontDefrostStatus"]
                    if (!defrost.isNullOrBlank()) {
                        base.copy(
                            frontDefrostOn = when (defrost) {
                                "2" -> true
                                "1" -> false
                                else -> frontDefrostOn
                            },
                            optimisticUntil = now + holdMs,
                        )
                    } else {
                        val shown = request.args["temperature"]?.takeIf { it.isNotBlank() } ?: airTemp
                        base.copy(airOn = true, airTemp = shown, optimisticUntil = now + holdMs)
                    }
                }
                ControlCmd.CloseAir -> base.copy(airOn = false, optimisticUntil = now + holdMs)
                ControlCmd.OpenWindow, ControlCmd.WindowSlit -> base.copy(windowsOpen = true, optimisticUntil = now + holdMs)
                ControlCmd.CloseWindow -> base.copy(windowsOpen = false, optimisticUntil = now + holdMs)
                ControlCmd.OpenTrunk -> base.copy(trunkOpen = true, optimisticUntil = now + holdMs)
                ControlCmd.CloseTrunk -> base.copy(trunkOpen = false, optimisticUntil = now + holdMs)
                ControlCmd.SkyWindowLiftUp -> base.copy(sunroofOpen = true, optimisticUntil = now + holdMs)
                ControlCmd.CloseDormer -> base.copy(sunroofOpen = false, optimisticUntil = now + holdMs)
                ControlCmd.SetSentryMode -> {
                    val on = when (request.args["sendSentryModeSwitchSts"] ?: request.args["sts"]) {
                        "1" -> true
                        "0" -> false
                        else -> !sentryOn
                    }
                    base.copy(sentryOn = on, optimisticUntil = now + holdMs)
                }
                ControlCmd.RearDefrostCtl -> {
                    val on = when (request.args["openOrClose"]) {
                        "1" -> true
                        "0" -> false
                        else -> !rearDefrostOn
                    }
                    base.copy(rearDefrostOn = on, optimisticUntil = now + holdMs)
                }
                else -> base
            }
        }
    }

    /** 合并云端拉取到的新快照与未过期的乐观保持态，保留最新电量与续航但防止开关量回滚。 */
    fun mergeRemoteWithOptimistic(
        cur: Data,
        remote: Data,
        now: Long = System.currentTimeMillis(),
    ): Data {
        if (now >= cur.optimisticUntil) return remote.copy(optimisticUntil = 0L)
        return remote.copy(
            locked = cur.locked,
            airOn = cur.airOn,
            airTemp = cur.airTemp.ifBlank { remote.airTemp },
            windowsOpen = cur.windowsOpen,
            trunkOpen = cur.trunkOpen,
            sunroofOpen = cur.sunroofOpen,
            sentryOn = cur.sentryOn,
            frontDefrostOn = cur.frontDefrostOn,
            rearDefrostOn = cur.rearDefrostOn,
            optimisticUntil = cur.optimisticUntil,
        )
    }

    fun read(context: Context): Data {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val evRange = if (p.contains(EV_RANGE)) {
            p.getInt(EV_RANGE, -1)
        } else {
            p.getString(LEGACY_RANGE, "").orEmpty().toIntOrNull() ?: -1
        }
        return Data(
            soc = p.getInt(SOC, -1),
            evRangeKm = evRange,
            oilRangeKm = p.getInt(OIL_RANGE, -1),
            locked = p.getBoolean(LOCKED, true),
            charging = p.getBoolean(CHARGING, false),
            airOn = p.getBoolean(AIR, false),
            airTemp = p.getString(AIR_TEMP, "").orEmpty(),
            windowsOpen = p.getBoolean(WINDOWS_OPEN, false),
            trunkOpen = p.getBoolean(TRUNK_OPEN, false),
            sunroofOpen = p.getBoolean(SUNROOF_OPEN, false),
            sentryOn = p.getBoolean(SENTRY_ON, false),
            sentryLv = p.getInt(SENTRY_LV, 1).coerceIn(0, 2),
            frontDefrostOn = p.getBoolean(FRONT_DEFROST_ON, false),
            rearDefrostOn = p.getBoolean(REAR_DEFROST_ON, false),
            plate = p.getString(PLATE, "").orEmpty(),
            updatedAt = p.getLong(AT, 0L),
            signedIn = p.getBoolean(SIGNED_IN, false),
            optimisticUntil = p.getLong(OPTIMISTIC_UNTIL, 0L),
        )
    }

    fun write(context: Context, data: Data) {
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putInt(SOC, data.soc)
            .putInt(EV_RANGE, data.evRangeKm)
            .putInt(OIL_RANGE, data.oilRangeKm)
            .putBoolean(LOCKED, data.locked)
            .putBoolean(CHARGING, data.charging)
            .putBoolean(AIR, data.airOn)
            .putString(AIR_TEMP, data.airTemp)
            .putBoolean(WINDOWS_OPEN, data.windowsOpen)
            .putBoolean(TRUNK_OPEN, data.trunkOpen)
            .putBoolean(SUNROOF_OPEN, data.sunroofOpen)
            .putBoolean(SENTRY_ON, data.sentryOn)
            .putInt(SENTRY_LV, data.sentryLv.coerceIn(0, 2))
            .putBoolean(FRONT_DEFROST_ON, data.frontDefrostOn)
            .putBoolean(REAR_DEFROST_ON, data.rearDefrostOn)
            .putString(PLATE, data.plate)
            .putLong(AT, data.updatedAt)
            .putBoolean(SIGNED_IN, data.signedIn)
            .putLong(OPTIMISTIC_UNTIL, data.optimisticUntil)
            .apply()
    }

    fun clear(context: Context) = write(context, Data())
}

fun VehicleSnapshot.toWidgetData(
    plate: String = "",
    updatedAt: Long = System.currentTimeMillis(),
    signedIn: Boolean = true,
    optimisticUntil: Long = 0L,
): WidgetSnapshot.Data = WidgetSnapshot.Data(
    soc = socDsp,
    evRangeKm = remainedPowerMile,
    oilRangeKm = remainedOilMile,
    locked = doorsLocked,
    charging = charging,
    airOn = airOn,
    airTemp = resolvedAirTemp().toString(),
    windowsOpen = windowsOpen,
    trunkOpen = trunkOpen,
    sunroofOpen = sunroofOpen,
    sentryOn = sentry == 1,
    sentryLv = sentryLv.coerceIn(0, 2),
    frontDefrostOn = frontDefrostOn,
    rearDefrostOn = rearDefrostOn,
    plate = plate,
    updatedAt = updatedAt,
    signedIn = signedIn,
    optimisticUntil = optimisticUntil,
)
