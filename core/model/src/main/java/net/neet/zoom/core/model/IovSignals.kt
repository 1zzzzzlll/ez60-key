package net.neet.zoom.core.model

import java.util.Locale

/**
 * 车况接口状态枚举定义，不同字段的 0/1 语义不统一，切勿凭直觉假设。
 */
object IovSignals {
    object DoorLock {
        const val LOCKED = 0
        const val UNLOCKED = 1
    }

    object Window {
        const val CLOSE = 0
        const val OPEN = 1
        const val USELESS = 2
        const val DEGREE_OPEN = 0.02
    }

    object Door {
        const val CLOSE = 0
        const val OPEN = 1
    }

    object Steering {
        const val ON = 0
        const val OFF = 1
    }

    object Gun {
        const val CLOSE = 0
        const val OPEN = 1
    }

    object Charge {
        const val UNCHARGED = 0
        const val CHARGING = 1
        const val FULL = 2
        const val END = 3
        const val CABLE = 4
        const val SCHEDULED = 5
        const val HEATING = 6
        const val ABNORMAL = 7
        const val DISCHARGE_CABLE = 8
        const val DISCHARGING = 9

        fun label(status: Int): String = when (status) {
            CHARGING -> "充电中"
            FULL -> "充电完成"
            END -> "充电结束"
            CABLE -> "充电枪已连接"
            SCHEDULED -> "预约等待中"
            HEATING -> "电池加热中"
            ABNORMAL -> "充电异常"
            DISCHARGE_CABLE -> "放电枪已连接"
            DISCHARGING -> "放电中"
            else -> "未充电"
        }

        /**
         * GB/T 32960 的无效值哨兵。不充电时 `acPowerExternalVal` 是 3276.7、
         * `chargDeltMins` 是 8191，都表示「信号无效」而不是真实读数，
         * 直接展示会变成 3276.7 kW 和 136 小时。
         */
        private const val POWER_INVALID = 3276.7
        private const val MINUTES_INVALID = 8191

        /**
         * 充电功率 kW。交流慢充下 `acPowerExternalVal` 与 `chargeVoltageVal × chargeCurrentVal`
         * 均为充电口侧功率（例如 6.7 kW 与 213V × 31A = 6.60 kW）。
         *
         * 优先用 `acPowerExternalVal`：它是车端自己算的、直接就是 kW 且带一位小数；
         * 而 V 和 I 都被取整成整数，相乘的量化误差能到 0.2kW。V×I 只当兜底——
         * 字段名带 ac，直流快充时大概率是无效值，那时就得靠 V×I。快充没实测过。
         *
         * 不要用 `totalVoltage` × `totalCurrent`：那条算出来只有 6.07kW，
         * 是扣掉车载充电机损耗后真正进电池的功率，比桩的铭牌功率低一截。
         */
        fun powerKw(chargeVoltage: Double, chargeCurrent: Double, acExternal: Double): Double = when {
            acExternal > 0 && acExternal < POWER_INVALID -> acExternal
            chargeVoltage > 0 && chargeCurrent > 0 -> chargeVoltage * chargeCurrent / 1000.0
            else -> 0.0
        }

        /** 一位小数的功率文本，没有有效读数时返回空串，交给 UI 去显示占位。 */
        fun powerLabel(kw: Double): String =
            if (kw <= 0.0) "" else "%.1f".format(Locale.US, kw).removeSuffix(".0")

        /**
         * `chargDeltMins` 是距充满还剩的分钟数。实测 79% 时报 176 分，
         * 按 5.66kW 进电池、21% 约 16.8kWh 折算是 178 分钟，对得上。
         */
        fun remainLabel(minutes: Int): String = when {
            minutes <= 0 || minutes >= MINUTES_INVALID -> ""
            minutes < 60 -> "$minutes 分钟"
            else -> "${minutes / 60} 小时 ${minutes % 60} 分"
        }
    }

    /**
     * 座椅加热与通风状态枚举取值一致：
     * 1/2/3=档，6=关，0=未使用，4/5/7 保留。加热和通风共用这一套。
     *
     * **两套值域别混**：
     * - 车况字段（`driverSeatHeatStatus` / `driverSeatAirStatus`）关是 **6**
     * - 下发参数（`lfSeatStatus` / `rfSeatStatus`）关是 **0**（取值 `0..3`）
     */
    object Seat {
        const val OFF_RAW = 6

        fun isOn(raw: Int): Boolean = raw in 1..3
        fun uiLevel(raw: Int): Int = if (raw in 1..3) raw else 0

        /** UI 档位 → 下发值。关发 `0`。 */
        fun wire(level: Int): Int = if (level in 1..3) level else 0

        /** UI 档位 → 车况值，给乐观回填用。关是 `6`。 */
        fun raw(level: Int): Int = if (level in 1..3) level else OFF_RAW
    }

    /**
     * 空气净化状态：`airPurifierStatus == 0` 为开，`1` 为关。
     */
    object Purifier {
        const val ON = 0
        const val OFF = 1

        fun uiOn(raw: Int): Boolean = raw == ON
    }

    object Defrost {
        const val ON = 1
        const val OFF = 0
    }

    /**
     * 空调风量档位枚举：0=默认，1..7=一至七档。
     * 本车远控只能 AUTO，不要在 UI 暴露风量，也不要下发 `windPower`。
     */
    object AirFan {
        const val DEFAULT = 0

        fun isLevel(raw: Int): Boolean = raw in 1..7

        fun uiLevel(raw: Int): Int = if (isLevel(raw)) raw else 0

        fun label(raw: Int): String = when {
            raw == DEFAULT -> "默认"
            isLevel(raw) -> "${raw}档"
            else -> "—"
        }
    }

    object Sentry {
        const val OFF = 0
        const val ON = 1

        /**
         * 本车实测：关闭时 `switchSts=0, activeSts=0`；
         * 开启守护后 `switchSts=3, activeSts=1`。不要只认 switchSts==1。
         */
        fun uiOn(switchSts: Int, activeSts: Int): Boolean =
            activeSts == ON || switchSts != OFF
    }
}
