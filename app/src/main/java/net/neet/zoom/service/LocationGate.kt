package net.neet.zoom.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.neet.zoom.core.common.Diag
import net.neet.zoom.data.AutoKeyStore

private const val TAG = "autokey"

/**
 * 位置门控：用「手机与车辆的距离」决定要不要开蓝牙常驻扫描。
 *
 * 蓝牙扫描很耗电，只有离车近（默认 500 米内）才值得一直扫。
 * 车辆位置来自最近一次车况；手机位置用低频率的网络定位跟踪。
 * 定位不可用（未授权后台定位/无信号/车辆位置未知/精度过差）时一律按「近车」处理，
 * 即回退到常驻扫描，保证解锁功能不因省电策略失效。
 */
@Singleton
class LocationGate @Inject constructor(
    @ApplicationContext private val context: Context,
    private val autoKey: AutoKeyStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _nearCar = MutableStateFlow(true)
    val nearCar: StateFlow<Boolean> = _nearCar.asStateFlow()

    @Volatile
    private var active = false

    private var loopJob: Job? = null
    private var listener: LocationListener? = null

    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (on) {
            Diag.i(TAG, "location gate on")
            ensureUpdates()
            loopJob = scope.launch {
                while (active) {
                    ensureUpdates()
                    evaluate()
                    delay(POLL_MS)
                }
            }
        } else {
            Diag.i(TAG, "location gate off")
            loopJob?.cancel()
            loopJob = null
            stopUpdates()
        }
    }

    /** 回前台、车辆位置更新后立刻重算一次，别等下一个轮询周期。 */
    fun poke() {
        if (active) scope.launch { evaluate() }
    }

    private fun evaluate() {
        val car = autoKey.carLocation()
        if (car == null) {
            setNear(true, "no car location")
            return
        }
        val loc = bestLocation()
        val distance = loc?.let {
            GeoRules.distanceMeters(it.latitude, it.longitude, car.first, car.second)
        }
        val decided = GeoRules.evaluate(distance, loc?.accuracy, _nearCar.value)
        val near = decided ?: true
        setNear(
            near,
            "distance=${distance?.toInt() ?: -1}m acc=${loc?.accuracy?.toInt() ?: -1} " +
                "bgLoc=${hasBackgroundLocation()}",
        )
    }

    private fun setNear(near: Boolean, detail: String) {
        if (near == _nearCar.value) return
        Diag.i(TAG, "location gate ${if (near) "near" else "far"} $detail")
        _nearCar.value = near
    }

    private fun bestLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        ).mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** 低频网络定位：每 2 分钟或移动 50 米更新一次，比持续蓝牙扫描省电得多。 */
    private fun ensureUpdates() {
        if (listener != null || !active) return
        if (!hasLocationPermission()) return
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val enabled = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }
            .getOrDefault(false)
        if (!enabled) return
        val cb = LocationListener { evaluate() }
        val ok = runCatching {
            lm.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                MIN_TIME_MS,
                MIN_DISTANCE_M,
                cb,
                Looper.getMainLooper(),
            )
            true
        }.getOrElse {
            Diag.w(TAG, "location updates unavailable ${it.javaClass.simpleName}")
            false
        }
        if (ok) listener = cb
    }

    private fun stopUpdates() {
        val cb = listener ?: return
        listener = null
        runCatching {
            context.getSystemService(LocationManager::class.java)?.removeUpdates(cb)
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasBackgroundLocation(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val POLL_MS = 60_000L
        const val MIN_TIME_MS = 120_000L
        const val MIN_DISTANCE_M = 50f
    }
}