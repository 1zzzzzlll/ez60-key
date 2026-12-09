package net.neet.zoom.core.model

/**
 * `GET /app-third/api/v2/car/get-detail-by-vin` 的 `data.json` 是一个**字符串**，
 * 里面才是分组的功能开关，形如：
 *
 * ```
 * {"control/remoteBaseControl":{"#chargeLock":1,"#MusicLightShow":0,...},
 *  "toolkit/newService":{"#carManual":1,"#remoteUpgrade":1,...}}
 * ```
 *
 * 开关值有时是数字 `1`、有时是字符串 `"1"`，所以判定统一按「文本等于 1」。
 *
 * 这个类的意义：**本车没有的能力就不要在界面上出现**。
 * 避免因为其他车型的配置项造成误展示（如充电上限、风量、灯光秀）。
 *
 * 只保留真正被界面用到的开关。以下几项本车不支持或本应用不接入：
 * `#MusicLightShow=0` 灯光秀、`opendvr=0` 行车记录仪、`#Avmlive=0` 全景实时影像、
 * `#remoteVideoControl=1` 远程视频（需要引入较大的音视频 SDK，暂不接入）。
 */
data class CarFeatures(val flags: Map<String, Boolean>) {

    fun on(key: String): Boolean = flags[key] == true

    /** 缺配置时按「有」处理的项：拿不到 json 不该把已验证可用的功能藏起来。 */
    private fun onOrUnknown(key: String): Boolean = flags[key] ?: true

    /** 预唤醒 cmd `remotePreWakeCtl`。 */
    val remoteWakeUp: Boolean get() = on("#RemoteWakeUpCommand")

    /** 慢充枪解锁 `unlockChargingGun`。 */
    val chargeGunUnlock: Boolean get() = on("#chargeLock")

    /** 对外放电。本车 0，不要做 `openChargeStatus`。 */
    val reversePower: Boolean get() = on("#reversePowerSupply")

    /** 充电枪电子自锁开关 `acLockStatus`。本车 0。 */
    val chargeGunSelfLock: Boolean get() = on("#chargingGunSelfLock")

    /** 充电限流 `acChargeVal`。本车 0。 */
    val limitedCurrent: Boolean get() = on("#limitedCurrent")

    /** 驾驶指南 `GET /app-third/api/car/manual`。 */
    val carManual: Boolean get() = onOrUnknown("#carManual") && !on("#noCarManual")

    /** OTA 查询。 */
    val remoteUpgrade: Boolean get() = on("#remoteUpgrade")

    /** 服务端用车月报开关。本车为 0 → 仅使用本地统计。 */
    val usageReport: Boolean get() = on("#vehicleUsageReport")

    /** 座椅加热档数。`carHeatSeatGears` 里 `heat3=1` 表示最高 3 档。 */
    val seatHeatGears: Int get() = gears("heat")

    val seatVentGears: Int get() = gears("ventilate")

    val subSeatHeat: Boolean get() = !on("#noSubSeatHeat")
    val subSeatVent: Boolean get() = !on("#noSubSeatVentilate")

    val steeringWheelHeat: Boolean get() = onOrUnknown("#SteeringWheelHeat")
    val frontDefrost: Boolean get() = onOrUnknown("#frontDefrost")
    val rearDefrost: Boolean get() = onOrUnknown("#rearDefrost")

    /**
     * 天窗 / 遮阳帘的开合。服务端按车型下发 `#dormerBtn`，实测 EZ-60 上是 0：
     * 这时下发开合指令，车端约一分钟后只回「控制器响应超时」。
     * 拿不到配置时按「有」处理。
     */
    val sunroof: Boolean get() = flags["#dormerBtn"] != false

    private fun gears(prefix: String): Int =
        (3 downTo 1).firstOrNull { on("$prefix$it") } ?: 3

    companion object {
        val Empty = CarFeatures(emptyMap())

        /**
         * 只认「标量开关」：`"#key":1`、`"#key":"1"`、`"key":0`。
         * 值是对象的（`carHeatSeatGears`、`newAirItem` 这些分组）不当开关，
         * 但里面的标量子项照样会被扫到——分组名本身没有判定意义，拍平正合适。
         *
         * 这里故意不引 JSON 库：`core:model` 是纯 Kotlin 模块，
         * 而这份配置的形状是固定的单层嵌套字符串，扫一遍就够。
         * 同名 key 后出现的覆盖先出现的。
         */
        fun parse(raw: String): CarFeatures {
            if (raw.isBlank()) return Empty
            val out = LinkedHashMap<String, Boolean>()
            SCALAR.findAll(raw).forEach { m ->
                val key = m.groupValues[1].trim()
                if (key.isNotEmpty()) out[key] = m.groupValues[2] == "1"
            }
            return CarFeatures(out)
        }

        /** `"key" : 1` / `"key" : "1"`，值必须是单个数字，排除对象和多字符字符串。 */
        private val SCALAR = Regex("\"([^\"]+)\"\\s*:\\s*\"?(\\d)\"?\\s*(?=[,}])")
    }
}
