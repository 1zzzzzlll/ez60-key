package net.neet.zoom.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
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

private const val TAG = "autokey"

/**
 * 走动检测：手机正在走动或亮屏时 [moving] 为 true，蓝牙搜索据此在快速与省电之间切换。
 *
 * 用加速度计判断走动：系统按批上报采样，静止时 CPU 很少被唤醒；
 * 亮屏时系统本来就醒着，直接算在移动。
 */
@Singleton
class MotionGate @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _moving = MutableStateFlow(false)
    val moving: StateFlow<Boolean> = _moving.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private var active = false
    private var screenOn = false
    private var lastMotionAt = 0L
    private var episodeStart = 0L
    private var releaseJob: Job? = null

    private var screenReceiver: BroadcastReceiver? = null
    private var accelListener: SensorEventListener? = null

    private val window = FloatArray(WINDOW)
    private var head = 0
    private var count = 0
    private var sum = 0.0
    private var sumSq = 0.0

    fun setActive(on: Boolean) {
        val start = synchronized(lock) {
            if (on == active) return
            active = on
            on
        }
        if (start) start() else stop()
    }

    private fun start() {
        screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> screenOn = true
                    Intent.ACTION_SCREEN_OFF -> screenOn = false
                    else -> return
                }
                evaluate()
            }
        }
        screenReceiver = receiver
        runCatching {
            context.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            })
        }.onFailure { Diag.w(TAG, "screen receiver unavailable ${it.javaClass.simpleName}") }

        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        // 不支持批量上报的机器会连续唤醒 CPU，得不偿失，只靠亮屏判断。
        if (manager == null || sensor == null || sensor.fifoMaxEventCount <= 0) {
            Diag.i(TAG, "motion: no batched accelerometer, screen only")
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val x = event.values[0].toDouble()
                    val y = event.values[1].toDouble()
                    val z = event.values[2].toDouble()
                    val walking = synchronized(lock) {
                        push(sqrt(x * x + y * y + z * z).toFloat())
                        MotionRules.walking(count, sum, sumSq)
                    }
                    if (walking) onMotion()
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            accelListener = listener
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US)
            Diag.i(TAG, "motion: accelerometer on")
        }
        evaluate()
    }

    private fun stop() {
        screenReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        screenReceiver = null
        accelListener?.let {
            runCatching { context.getSystemService(SensorManager::class.java)?.unregisterListener(it) }
        }
        accelListener = null
        releaseJob?.cancel()
        releaseJob = null
        _moving.value = false
    }

    private fun onMotion() {
        val now = System.currentTimeMillis()
        episodeStart = MotionRules.episodeStart(now, lastMotionAt, episodeStart)
        lastMotionAt = now
        evaluate()
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(MotionRules.HOLD_MS + 1_000L)
            evaluate()
        }
    }

    private fun evaluate() {
        val moving = MotionRules.moving(screenOn, System.currentTimeMillis(), lastMotionAt, episodeStart)
        if (moving == _moving.value) return
        Diag.i(TAG, "motion moving=$moving screen=$screenOn")
        _moving.value = moving
    }

    /** 最近一小段采样的滑动窗口，只维护平方和。 */
    private fun push(value: Float) {
        if (count == WINDOW) {
            val old = window[head].toDouble()
            sum -= old
            sumSq -= old * old
        } else {
            count++
        }
        window[head] = value
        head = (head + 1) % WINDOW
        sum += value
        sumSq += value.toDouble() * value
    }

    private companion object {
        const val WINDOW = 32
        /** 静止时约每 30 秒才被唤醒一次看一眼采样。 */
        const val BATCH_US = 30_000_000
    }
}
