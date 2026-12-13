package net.neet.zoom.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.Toast
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.blekey.nearCar
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AutoKeyStore

private const val TAG = "autokey"

/**
 * 数字钥匙的进程级引擎：探测循环 + 无感开闭锁状态机。
 *
 * 从 AppViewModel 搬出来是为了让它在界面销毁后继续工作：
 * DigitalKeyService 把进程保活，这里不依赖任何 ViewModel/Compose 生命周期。
 */
@Singleton
class DigitalKeyEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val controller: VehicleController,
    private val vehicleRepo: VehicleRepository,
    private val autoKey: AutoKeyStore,
    private val appearance: AppearanceStore,
    private val locationGate: LocationGate,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val rules = AutoKeyRules()
    private val rssiWindow = ArrayDeque<Int>()

    @Volatile
    private var unlockJob: Job? = null

    @Volatile
    private var walkAwayJob: Job? = null

    @Volatile
    private var uiForeground = false

    init {
        scope.launch { probeLoop() }
        scope.launch { autoWatch() }
        scope.launch {
            // 蓝牙常驻扫描只在「开关开着 且 离车不远 且 已登录」时运行；定位不可用时 LocationGate 回退为近车。
            combine(
                autoKey.enabled,
                locationGate.nearCar,
                auth.session,
            ) { on, near, session -> on && near && session != null }
                .collect { controller.setBlePresenceWatch(it) }
        }
        scope.launch {
            controller.bleRssi.collect { rssi ->
                synchronized(rssiWindow) {
                    if (rssi == null) {
                        rssiWindow.clear()
                    } else {
                        rssiWindow.addLast(rssi)
                        while (rssiWindow.size > RSSI_SAMPLES) rssiWindow.removeFirst()
                    }
                }
                onProximity(rules.observeRssi(rssi), rssi)
            }
        }
    }

    /** 最近一次得知的锁车状态；null 表示还没拿到过车况。通知栏用它显示车辆是否锁好。 */
    private val _carLocked = MutableStateFlow<Boolean?>(null)
    val carLocked: StateFlow<Boolean?> = _carLocked.asStateFlow()

    fun reportSnapshot(snapshot: VehicleSnapshot) {
        _carLocked.value = snapshot.doorsLocked
    }

    private var seenProximity = Proximity.UNKNOWN

    /**
     * 蓝牙连接要到人走出很远才断，所以远近在连着时就按信号判断：
     * 进入近车尝试解锁，连续偏弱判定走远去锁车。
     */
    private fun onProximity(prox: Proximity, rssi: Int?) {
        if (prox == seenProximity) return
        Diag.i(TAG, "proximity $seenProximity->$prox rssi=$rssi")
        seenProximity = prox
        if (controller.bleState.value != BleLinkState.Connected || !autoKey.enabled.value) return
        when (prox) {
            Proximity.NEAR -> {
                walkAwayJob?.cancel()
                unlockJob?.cancel()
                unlockJob = scope.launch { attemptUnlock() }
            }
            // 判定走远时连接还在，人可能只是停在稍远处，留几秒看信号会不会回来。
            Proximity.FAR -> {
                walkAwayJob?.cancel()
                walkAwayJob = scope.launch { walkAwayThenLock(FAR_GRACE_MS) }
            }
            Proximity.UNKNOWN -> Unit
        }
    }

    /** 立即唤醒一轮探测（回前台、权限授予、开关变化时调用）。 */
    fun poke() {
        wake.trySend(Unit)
    }

    fun setUiForeground(on: Boolean) {
        uiForeground = on
        controller.setBleForeground(on)
        if (on) locationGate.poke()
    }

    private suspend fun probeLoop() {
        var forceNext = true
        while (true) {
            val carId = auth.session.value?.carId.orEmpty()
            if (carId.isBlank()) {
                locationGate.setActive(false)
                withTimeoutOrNull(1_000L) { wake.receive() }
                continue
            }
            val force = forceNext
            forceNext = false
            val watch = autoKey.enabled.value && locationGate.nearCar.value
            locationGate.setActive(autoKey.enabled.value)
            val connected = controller.bleState.value == BleLinkState.Connected
            when (controller.downloadBleKey()) {
                is Outcome.Ok -> {
                    // 常驻监视负责发现；force（回前台/手动）与已连接核对仍走现探测。
                    if (!watch || force || connected) {
                        controller.probeBle(urgent = uiForeground, force = force)
                    }
                }
                is Outcome.Err -> Unit
            }
            val waitMs = when {
                uiForeground && controller.bleState.value == BleLinkState.Connected -> FG_VERIFY_MS
                uiForeground && !watch -> FG_SCAN_GAP_MS
                uiForeground -> FG_WATCH_GAP_MS
                watch -> WATCH_IDLE_MS
                else -> BG_GAP_MS
            }
            if (withTimeoutOrNull(waitMs) { wake.receive() } != null) forceNext = true
        }
    }

    private suspend fun autoWatch() {
        coroutineScope {
            var prev = controller.bleState.value
            controller.bleState.collect { state ->
                val wasConnected = prev == BleLinkState.Connected
                val auto = autoKey.enabled.value
                if (state == BleLinkState.Connected && !wasConnected) {
                    walkAwayJob?.cancel()
                    if (auto) {
                        unlockJob?.cancel()
                        unlockJob = launch { attemptUnlock() }
                    }
                } else if (wasConnected && state != BleLinkState.Connected) {
                    unlockJob?.cancel()
                    if (auto) {
                        walkAwayJob?.cancel()
                        walkAwayJob = launch { walkAwayThenLock() }
                    }
                }
                prev = state
            }
        }
    }

    private suspend fun attemptUnlock() {
        if (!autoKey.enabled.value) return
        // 熄屏时 CPU 随时可能休眠；解锁这几秒必须亮着，否则握手/刷新会半途停住。
        val cpu = acquireCpu(UNLOCK_WAKELOCK_MS)
        try {
            // 刚鉴权时第一帧 RSSI 还没读回来，等它一会；等不到按未知处理（规则里会跳过）。
            val deadline = System.currentTimeMillis() + RSSI_WAIT_MS
            while (controller.bleRssi.value == null && System.currentTimeMillis() < deadline) {
                if (controller.bleState.value != BleLinkState.Connected) return
                delay(100L)
            }
            val snapshot = pullSnapshot(UNLOCK_PULL_TIMEOUT_MS)
            val samples = synchronized(rssiWindow) { rssiWindow.toList() }
            when (rules.approachAction(samples, snapshot, controller.bleOfflineLeft.value)) {
                AutoKeyAction.Unlock -> {
                    val r = controller.sendBleRke(ControlCmd.UnLockDoor)
                    if (r.isSuccess) {
                        rules.decidedUnlock()
                        _carLocked.value = false
                        Diag.i(TAG, "auto unlock ok rssi=${samples.lastOrNull()}")
                        toast("已自动解锁")
                    } else {
                        Diag.w(TAG, "auto unlock fail ${r.exceptionOrNull()?.message}")
                        // 一次靠近只会走到这里一次（下次要重新连接才会再触发），说清楚比静默好。
                        toast("自动解锁失败：${r.exceptionOrNull()?.message.orEmpty()}", fail = true)
                    }
                }
                else -> Unit
            }
        } finally {
            cpu?.let { if (it.isHeld) it.release() }
        }
    }

    private suspend fun walkAwayThenLock(graceMs: Long = WALK_AWAY_MS) {
        // 走远判定等几秒 + 拉车况，期间 CPU 不能睡，否则计时和下发会被拖到下一次唤醒。
        val cpu = acquireCpu(WALK_AWAY_WAKELOCK_MS)
        try {
            delay(graceMs)
            // 计时期间用户关了开关就什么都不做。
            if (!autoKey.enabled.value) return
            // 期间又连上（或扫描到车）、或信号回到近车，就当作没走远。
            if (controller.bleState.value.nearCar && rules.proximity != Proximity.FAR) return
            val snapshot = pullSnapshot(LOCK_PULL_TIMEOUT_MS)
            when (rules.walkAwayAction(snapshot)) {
                AutoKeyAction.Lock -> {
                    when (val r = controller.submit(ControlRequest(ControlCmd.LockDoor))) {
                        is Outcome.Ok -> {
                            Diag.i(TAG, "auto lock ok")
                            _carLocked.value = true
                            toast("车辆已自动落锁")
                            followUpSentry()
                        }
                        is Outcome.Err -> {
                            Diag.w(TAG, "auto lock fail ${r.message}")
                            toast("自动闭锁失败：${r.message}", fail = true)
                        }
                    }
                    rules.decidedWalkAway()
                }
                AutoKeyAction.SkipLocked -> {
                    Diag.i(TAG, "auto lock skip: already locked")
                    rules.decidedWalkAway()
                }
                AutoKeyAction.SkipDoorOpen -> {
                    Diag.i(TAG, "auto lock skip: door open")
                    toast("车门未关，未自动闭锁")
                    rules.decidedWalkAway()
                }
                else -> Unit
            }
        } finally {
            cpu?.let { if (it.isHeld) it.release() }
        }
    }

    /** 后台没有 UI 轮询，必须自己拉一次车况；拉到就等于联网核对，顺手回满离线额度。 */
    private suspend fun pullSnapshot(timeoutMs: Long): VehicleSnapshot? {
        val r = withTimeoutOrNull(timeoutMs) { vehicleRepo.refresh() } ?: return null
        return if (r is Outcome.Ok) {
            controller.markBleOnline()
            reportSnapshot(r.value)
            if (r.value.hasFix) {
                // 停车点会随车况更新；位置门控用它判断手机离车多远。
                autoKey.saveCarLocation(r.value.lat, r.value.lng)
                locationGate.poke()
            }
            r.value
        } else {
            null
        }
    }

    /** 与 UI 手动锁车的自动哨兵保持一致：锁车成功后补一条，重复开启无害。 */
    private suspend fun followUpSentry() {
        if (!appearance.sentryAuto()) return
        controller.awaitGatewayIdle()
        delay(SENTRY_GAP_MS)
        val req = ControlRequest(
            ControlCmd.SetSentryMode,
            mapOf("sts" to "1", "lv" to appearance.sentryLv().toString()),
        )
        when (val r = controller.submit(req)) {
            is Outcome.Ok -> Diag.i(TAG, "auto sentry ok")
            is Outcome.Err -> Diag.w(TAG, "auto sentry fail ${r.message}")
        }
    }

    private fun acquireCpu(ms: Long): PowerManager.WakeLock? = runCatching {
        val pm = context.getSystemService(PowerManager::class.java) ?: return null
        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "net.neet.zoom:autokey").apply {
            setReferenceCounted(false)
            acquire(ms)
        }
    }.getOrNull()

    private fun toast(message: String, fail: Boolean = false) {
        // 引擎在后台也跑，Toast 必须切到主线程；没有界面时它挂在应用层的 Toast 队列上。
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
        if (fail) Diag.w(TAG, "toast(fail): $message")
    }

    private companion object {
        const val FG_VERIFY_MS = 3_000L
        const val FG_SCAN_GAP_MS = 4_500L
        const val FG_WATCH_GAP_MS = 5_000L
        const val WATCH_IDLE_MS = 15_000L
        const val BG_GAP_MS = 25_000L
        const val WALK_AWAY_MS = 10_000L
        const val FAR_GRACE_MS = 3_000L
        const val RSSI_WAIT_MS = 2_500L
        const val UNLOCK_PULL_TIMEOUT_MS = 5_000L
        const val LOCK_PULL_TIMEOUT_MS = 6_000L
        const val SENTRY_GAP_MS = 760L
        const val UNLOCK_WAKELOCK_MS = 25_000L
        const val WALK_AWAY_WAKELOCK_MS = 20_000L
        const val RSSI_SAMPLES = 3
    }
}