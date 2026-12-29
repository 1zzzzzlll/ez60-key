package net.neet.zoom.service

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.MainActivity
import net.neet.zoom.R
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.blekey.nearCar
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.data.UsageAccess
import net.neet.zoom.data.WashModeStore

private const val TAG = "autokey"

/** 悦马星空的包名，与数字钥匙服务的 appId 一致。 */
private const val YUEMA_PKG = "com.cma.yuemaxk"

/**
 * 数字钥匙的进程级引擎：探测循环、无感开闭锁状态机，以及洗车/维修模式的保持解锁。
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
    private val motionGate: MotionGate,
    private val wash: WashModeStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val rules = AutoKeyRules()
    private val rssiWindow = ArrayDeque<Int>()

    /** 洗车/维修模式的检查一次只跑一轮：打开开关时的立即检查和定时唤醒可能撞在一起。 */
    private val washMutex = Mutex()

    @Volatile
    private var washRules = WashModeRules()

    /** 远程解锁被要求输控车码后置位：用户没输之前不再反复下发。 */
    @Volatile
    private var washPinWanted = false

    /** 模式开启期间用户输过的控车码，只放内存；关闭模式或退出登录即清除。 */
    @Volatile
    private var washPin: String? = null

    private var lastWashPullAt = 0L

    private val _washPinRequest = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** App 在前台时远程解锁缺控车码：通知界面直接弹输码框。 */
    val washPinRequest: SharedFlow<Unit> = _washPinRequest

    @Volatile
    private var unlockJob: Job? = null

    @Volatile
    private var walkAwayJob: Job? = null

    @Volatile
    private var uiForeground = false

    /** 正在为悦马星空让出蓝牙；此时链路是我们主动断的，不能当成走远。 */
    @Volatile
    private var yielding = false

    private val yieldRules = YieldRules(YUEMA_PKG)

    init {
        scope.launch { probeLoop() }
        scope.launch { autoWatch() }
        scope.launch { yieldWatch() }
        scope.launch {
            // 蓝牙常驻扫描只在「开关开着 且 离车不远 且 已登录」时运行；定位不可用时 LocationGate 回退为近车。
            // 走动或亮屏时用快速搜索，站在车边才收得到信号的车也能及时被发现；静止时回到省电搜索。
            combine(
                autoKey.enabled,
                locationGate.nearCar,
                auth.session,
                motionGate.moving,
            ) { on, near, session, moving -> WatchWish(on && near && session != null, moving) }
                .distinctUntilChanged()
                .collect { controller.setBlePresenceWatch(it.on, it.fast) }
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
        scope.launch {
            wash.enabled.collect { on ->
                if (on) {
                    washRules = WashModeRules()
                    washPinWanted = false
                    scheduleWashAlarm()
                    onWashTick()
                } else {
                    washPin = null
                    cancelWashAlarm()
                }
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
                motionGate.setActive(false)
                withTimeoutOrNull(1_000L) { wake.receive() }
                continue
            }
            val force = forceNext
            forceNext = false
            val watch = autoKey.enabled.value && locationGate.nearCar.value
            locationGate.setActive(autoKey.enabled.value)
            motionGate.setActive(autoKey.enabled.value)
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
            controller.bleState.collect { state ->
                when (rules.onLinkState(state == BleLinkState.Connected, autoKey.enabled.value, yielding)) {
                    LinkEdgeAction.Approach -> {
                        walkAwayJob?.cancel()
                        unlockJob?.cancel()
                        unlockJob = launch { attemptUnlock() }
                    }
                    // 让路是我们自己断的链，人还在车边；这时按走远去锁车，用户在悦马星空里就看到车门被锁上。
                    LinkEdgeAction.WalkAway -> {
                        unlockJob?.cancel()
                        walkAwayJob?.cancel()
                        walkAwayJob = launch { walkAwayThenLock() }
                    }
                    LinkEdgeAction.CancelUnlock -> unlockJob?.cancel()
                    LinkEdgeAction.CancelWalkAway -> walkAwayJob?.cancel()
                    LinkEdgeAction.None -> Unit
                }
            }
        }
    }

    /**
     * 悦马星空切到前台就把蓝牙让出来，它退到后台再恢复。
     *
     * 只有 Zoom 自己在后台时才需要查：Zoom 在前台时另一个应用不可能同时在前台。
     * 没有使用情况访问权限时事件列表永远是空的，等于功能关闭。
     */
    private suspend fun yieldWatch() {
        while (true) {
            val session = auth.session.value
            if (session == null || uiForeground) {
                // Zoom 自己在前台时悦马星空必然不在；规则和实际状态一起归零，避免两边不同步。
                if (yieldRules.update(null) || yielding) applyYield(false)
                delay(1_000L)
                continue
            }
            val granted = UsageAccess.granted(context)
            val pkg = if (granted) currentForegroundPackage(UsageAccess.recentEvents(context, FG_EVENT_WINDOW_MS)) else null
            if (yieldRules.update(pkg, granted) && yieldRules.yielded != yielding) {
                applyYield(yieldRules.yielded)
            }
            delay(YIELD_POLL_MS)
        }
    }

    private fun applyYield(on: Boolean) {
        yielding = on
        Diag.i(TAG, "yield -> $on")
        controller.setBleYield(on)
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
            // 计时期间用户关了开关就什么都不做。洗车/维修模式要保持解锁，也不能在这里锁车，
            // 否则人一走开 App 自己把车锁上，那个模式又去解锁，两个功能来回拉扯。
            if (!autoKey.enabled.value || wash.enabled.value) return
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

    // ---------------------------------------------------------------- 洗车/维修模式

    /**
     * 定时唤醒到了。熄屏后协程的定时器会停，查车况全靠它把进程叫醒。
     * 返回这一轮检查的任务，调用方等它结束再放行唤醒。
     */
    fun onWashTick(): Job? {
        if (!wash.enabled.value) return null
        scheduleWashAlarm()
        return scope.launch { washMutex.withLock { washCheck() } }
    }

    /** 用户在界面里输过一次控车码：后续自动解锁直接带上。 */
    fun rememberWashPin(pin: String) {
        if (!wash.enabled.value) return
        washPin = pin
        washPinWanted = false
        context.getSystemService(NotificationManager::class.java)?.cancel(WASH_NOTIF_ID)
    }

    private suspend fun washCheck() {
        if (!wash.enabled.value) return
        val now = System.currentTimeMillis()
        if (now - lastWashPullAt < WASH_PULL_GAP_MS) return
        lastWashPullAt = now
        if (WashModeRules.expired(wash.enabledAt(), now)) {
            Diag.i(TAG, "wash mode expired")
            wash.setEnabled(false)
            notifyWash("已开启 12 小时，为安全起见已自动关闭")
            return
        }
        if (auth.session.value == null) return
        val cpu = acquireCpu(WASH_WAKELOCK_MS)
        try {
            val snapshot = pullSnapshot(UNLOCK_PULL_TIMEOUT_MS)
            if (washPinWanted) {
                // 没拿到控车码之前再发也是同样的结果，等用户处理；车被别的办法打开就作罢。
                if (snapshot?.doorsLocked == false) washPinWanted = false
                return
            }
            when (washRules.check(snapshot, now)) {
                WashAction.Unlock -> {
                    val r = controller.submit(ControlRequest(ControlCmd.UnLockDoor, pin = washPin))
                    val at = System.currentTimeMillis()
                    when (r) {
                        is Outcome.Ok -> {
                            Diag.i(TAG, "wash unlock ok")
                            _carLocked.value = false
                            toast("洗车/维修模式：车辆已重新解锁")
                        }
                        is Outcome.Err -> {
                            Diag.w(TAG, "wash unlock fail ${r.message}")
                            when {
                                r.message == CloudControlImpl.PIN_REQUIRED -> {
                                    washPinWanted = true
                                    requestWashPin()
                                }
                                washRules.failed(at) -> notifyWash("多次解锁都没成功，已暂停 10 分钟")
                            }
                        }
                    }
                }
                WashAction.Paused -> notifyWash("多次解锁都没成功，已暂停 10 分钟")
                WashAction.None, WashAction.Wait -> Unit
            }
        } finally {
            cpu?.let { if (it.isHeld) it.release() }
        }
    }

    private fun requestWashPin() {
        Diag.i(TAG, "wash unlock needs pin fg=$uiForeground")
        // 通知始终发：输码框可能被随手关掉，通知栏里要留着一个入口。
        notifyWash("车辆已上锁，远程解锁需要控车码，点这里输入", openUnlock = true)
        if (uiForeground) _washPinRequest.tryEmit(Unit)
    }

    private fun washAlarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        WASH_ALARM_REQ,
        Intent(context, WashModeReceiver::class.java).setAction(WashModeReceiver.ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun scheduleWashAlarm() {
        runCatching {
            context.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + WASH_TICK_MS,
                washAlarmIntent(),
            )
        }.onFailure { Diag.w(TAG, "wash alarm fail ${it.javaClass.simpleName}") }
    }

    private fun cancelWashAlarm() {
        runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(washAlarmIntent()) }
    }

    /** 洗车/维修模式的事件通知。[openUnlock] 为真时点开直接发起解锁，缺控车码会弹输码框。 */
    private fun notifyWash(text: String, openUnlock: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)?.let { mgr ->
                if (mgr.getNotificationChannel(WASH_CHANNEL) == null) {
                    mgr.createNotificationChannel(
                        NotificationChannel(WASH_CHANNEL, "洗车/维修模式", NotificationManager.IMPORTANCE_DEFAULT).apply {
                            description = "洗车或维修期间保持车辆解锁的提醒"
                        },
                    )
                }
            }
        }
        val open = if (openUnlock) {
            MainActivity.widgetCommandIntent(context, ControlRequest(ControlCmd.UnLockDoor))
        } else {
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val tap = PendingIntent.getActivity(
            context,
            WASH_NOTIF_ID,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, WASH_CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_lock)
            .setContentTitle("洗车/维修模式")
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setTimeoutAfter(WASH_NOTIF_TIMEOUT_MS)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(WASH_NOTIF_ID, n) }
            .onFailure { Diag.w(TAG, "wash notify fail ${it.javaClass.simpleName}") }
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
        const val WASH_TICK_MS = 60_000L
        /** 拉车况加上等云端回执，留足一整轮的时间。 */
        const val WASH_WAKELOCK_MS = 60_000L
        /** 开启开关和定时唤醒撞在一起时，别连着拉两次车况。 */
        const val WASH_PULL_GAP_MS = 20_000L
        const val WASH_ALARM_REQ = 2301
        const val WASH_NOTIF_ID = 2300
        const val WASH_NOTIF_TIMEOUT_MS = 30 * 60_000L
        const val WASH_CHANNEL = "wash_mode"
        /** 前台包名查询间隔；只在没有界面时跑。 */
        const val YIELD_POLL_MS = 2_000L
        /** 回看这么久内的前后台事件，足够覆盖两次查询之间的所有切换。 */
        const val FG_EVENT_WINDOW_MS = 10_000L
    }
}

private data class WatchWish(val on: Boolean, val fast: Boolean)
