package net.neet.zoom.ui.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 唤起外部地图导航：
 * - 高德 `amapuri://route/plan/`，坐标直接用车况的 lat/lng
 * - 腾讯 `qqmap://map/routeplan`，同样直接用
 * - 百度 `baidumap://map/direction`，先 GCJ-02 → BD-09
 *
 * 车况返回的坐标已经是 GCJ-02，高德/腾讯可直接使用，仅百度需要做坐标转换。
 */
object MapNav {
    private const val AMAP = "com.autonavi.minimap"
    private const val TENCENT = "com.tencent.map"
    private const val BAIDU = "com.baidu.BaiduMap"

    /** 返回给用户看的结果文案。 */
    fun navigate(context: Context, lat: Double, lng: Double, address: String): String {
        if (lat == 0.0 || lng == 0.0) return "车辆位置未同步，先下拉刷新"
        val name = Uri.encode(address.ifBlank { "车辆位置" })
        if (installed(context, AMAP)) {
            val uri = "amapuri://route/plan/?sourceApplication=zoom&dlat=$lat&dlon=$lng&dname=$name&dev=0&t=0&style=0"
            if (open(context, uri, AMAP)) return "已唤起高德地图"
        }
        if (installed(context, TENCENT)) {
            val uri = "qqmap://map/routeplan?type=drive&tocoord=$lat,$lng&to=$name"
            if (open(context, uri, TENCENT)) return "已唤起腾讯地图"
        }
        if (installed(context, BAIDU)) {
            val (bLat, bLng) = gcj02ToBd09(lat, lng)
            val uri = "baidumap://map/direction?destination=latlng:$bLat,$bLng|name:$name&mode=driving&src=${context.packageName}"
            if (open(context, uri, BAIDU)) return "已唤起百度地图"
        }
        // 没装国内地图，交给系统里任意能处理 geo 的应用。
        if (open(context, "geo:$lat,$lng?q=$lat,$lng($name)", null)) return "已唤起地图"
        return "没找到可用的地图应用"
    }

    private fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrElse { it !is PackageManager.NameNotFoundException }

    private fun open(context: Context, uri: String, pkg: String?): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
            pkg?.let(::setPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** GCJ-02 转 BD-09 坐标。 */
    private fun gcj02ToBd09(lat: Double, lng: Double): Pair<Double, Double> {
        val z = sqrt(lng * lng + lat * lat) + 2.0E-5 * sin(lat * Math.PI)
        val theta = atan2(lat, lng) + 3.0E-6 * cos(lng * Math.PI)
        return (z * sin(theta) + 0.006) to (z * cos(theta) + 0.0065)
    }
}
