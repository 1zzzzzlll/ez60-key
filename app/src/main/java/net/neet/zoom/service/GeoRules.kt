package net.neet.zoom.service

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 位置门控的纯判定：离车近才开蓝牙常驻扫描，远离就停掉，判断不了时由调用方回退为常开。
 * 进/出半径之间留滞回，避免在边界来回抖。
 */
object GeoRules {
    const val ENTER_RADIUS_M = 500.0
    const val EXIT_RADIUS_M = 800.0
    const val MAX_ACCURACY_M = 1_500f

    /** Haversine 球面距离，单位米。 */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earth = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return 2 * earth * asin(sqrt(a))
    }

    /**
     * @param prevNear 上一次判定；null 表示没有历史
     * @return true=近车（开扫描），false=远车（关扫描），null=无法判断（调用方回退为开扫描）
     */
    fun evaluate(distanceM: Double?, accuracyM: Float?, prevNear: Boolean?): Boolean? {
        if (distanceM == null) return null
        if (accuracyM != null && accuracyM > MAX_ACCURACY_M) return null
        return when {
            distanceM <= ENTER_RADIUS_M -> true
            distanceM >= EXIT_RADIUS_M -> false
            // 滞回区保持上一次判定；没有历史按近车保守处理。
            else -> prevNear ?: true
        }
    }
}