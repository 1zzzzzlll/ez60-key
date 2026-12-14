package net.neet.zoom.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlHold
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.applyControl
import net.neet.zoom.core.model.mergeHeld
import net.neet.zoom.core.model.pin
import net.neet.zoom.core.model.walkAwayLocked
import net.neet.zoom.data.AlertStore
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.TripStore
import net.neet.zoom.widget.WidgetSnapshot
import net.neet.zoom.widget.pushWidgetSnapshot
import net.neet.zoom.widget.toWidgetData

/**
 * 车况这一路：拉 `car/data`、和乐观保持对账、落行程和小组件、控车后补读。
 *
 * 和 [AppViewModel] 共用同一份 [AppUiState]，只写其中的 `vehicle` 和 `refreshing`。
 */
internal class VehicleSync(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<AppUiState>,
    private val vehicleRepo: VehicleRepository,
    private val controller: VehicleController,
    private val appearanceStore: AppearanceStore,
    private val alertStore: AlertStore,
    private val tripStore: TripStore,
    private val appContext: Context,
    private val onToast: (String, ToastKind) -> Unit,
) {
    private var hold: ControlHold? = null
    private var lastPullErr: String? = null
    private var settleJob: Job? = null

    /** 最近一次拉到车况的时刻。后台轮询常被系统掐网，界面上的车况可能是几十分钟前的。 */
    private var lastOkAt = 0L
    private var lastTripNudgeAt = 0L
    private var foregroundAt = 0L
    private var shared: Deferred<Boolean>? = null

    private var foreground = true
    private var bgFails = 0
    private var pulling = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private fun toast(message: String, kind: ToastKind = ToastKind.Info) = onToast(message, kind)

    /** 退出登录时调用。上一个账号钉住的目标态和报过的错都不该带给下一个。 */
    fun reset() {
        hold = null
        lastPullErr = null
        lastOkAt = 0L
        settleJob?.cancel()
        alertStore.withdrawAll()
    }

    /**
     * 回到前台立刻读一次。原来只靠 30 秒一轮的轮询，下车关门再打开 App，
     * 首页还是开车路上那份「已锁」，用户一点就成了解锁。
     */
    fun onForeground() {
        val now = System.currentTimeMillis()
        foregroundAt = now
        foreground = true
        bgFails = 0
        // 轮询那次正好在路上就不另发：它落地晚于 foregroundAt，照样算回前台后拉到的。
        if (now - lastOkAt > FOREGROUND_FRESH_MS && pulling == 0) sharedPull()
        // 后台可能正睡在十分钟的退避里，叫醒它按前台节拍重新计时。
        wake.trySend(Unit)
    }

    fun onBackground() {
        foreground = false
    }

    /**
     * 车况轮询。前台 30 秒一次；后台放慢到一分钟，失败就翻倍退避到十分钟封顶。
     *
     * 后台读车况只为本地提醒和回前台时那份不太旧的底子，用不着前台的节奏。
     * 而且系统常在后台把 App 的网掐掉（10-09 那次连续 40 分钟 UnknownHost），
     * 照 30 秒一次硬发只是白耗电、把诊断日志刷满。
     */
    suspend fun pollLoop() {
        while (true) {
            val woke = withTimeoutOrNull(pollDelayMs()) { wake.receive() } != null
            // 被叫醒说明刚回前台，onForeground 已经读过了，这里只是重新计时。
            if (woke) continue
            pollOnce()
        }
    }

    private fun pollDelayMs(): Long = when {
        foreground -> FG_POLL_MS
        else -> (BG_POLL_MS shl bgFails.coerceAtMost(4)).coerceAtMost(BG_POLL_MAX_MS)
    }

    private suspend fun pollOnce() {
        if (foreground) {
            pull()
            return
        }
        // 后台被系统断网时 activeNetwork 直接是 null，连 DNS 都不用试。
        val ok = networkUsable() && pull(quiet = true)
        if (ok) {
            if (bgFails > 0) Diag.i("car", "bg poll back after $bgFails fails")
            bgFails = 0
        } else {
            bgFails++
            Diag.w("car", "bg poll fail#$bgFails net=${networkUsable()} next=${pollDelayMs() / 1000}s")
        }
    }

    private fun networkUsable(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * 首页显示的锁状态能不能直接拿来取反。
     * 刚下发过锁/解锁（钉住着）算数；否则要求回前台之后拉到过、且不太旧——
     * 人不看 App 的那段时间，车门最可能被钥匙、门把手、走近解锁改过。
     */
    fun lockTrusted(): Boolean {
        val now = System.currentTimeMillis()
        val h = hold
        if (h?.locks != null && now < h.until) return true
        return lastOkAt > foregroundAt && now - lastOkAt < LOCK_TRUST_MS
    }

    /**
     * 现拉一份车况再返回，最多等 [timeoutMs]。等不到返回 null，调用方按原样处理。
     * 回前台那次读还在路上就跟着它，不另发一份。
     */
    suspend fun fresh(timeoutMs: Long): VehicleSnapshot? {
        val ok = withTimeoutOrNull(timeoutMs) { sharedPull().await() } ?: false
        return if (ok) state.value.vehicle else null
    }

    private fun sharedPull(): Deferred<Boolean> {
        shared?.takeIf { it.isActive }?.let { return it }
        // 挂在 scope 上而不是调用方：调用方超时放弃了，这次读也照样落盘。
        return scope.async { pull(ignoreHud = true, quiet = true) }.also { shared = it }
    }

    /** 下发成功：界面先按目标态显示，并钉住到云端跟上，同时推送给桌面小组件。 */
    fun applied(request: ControlRequest) {
        val applied = state.value.vehicle.applyControl(request)
        hold = hold.pin(request, applied, System.currentTimeMillis())
        state.update { it.copy(vehicle = applied) }
        val widget = widgetSnapshot()
        scope.launch(Dispatchers.IO) { pushWidgetSnapshot(appContext, widget) }
    }

    /**
     * 下拉刷新：触发 `UpCarCondition` 让 TBox 主动上传，同时拉 `car/data`。
     *
     * 关键是**不等车端上传完**。车端从收到指令到真把车况传上来要十几秒，
     * 拿这个当刷新的前提，转圈就得转十几秒，而且车休眠时永远等不到，
     * 只能报"车辆未及时响应"——听着像坏了，其实车况已经读到了。
     *
     * 所以立刻读一次给出结果，再在 [UPLOAD_SETTLE_MS] 之后补读一次收新值。
     * 补读不转圈，谁也不用等。
     */
    fun refreshNow() {
        if (state.value.refreshing) return
        scope.launch {
            state.update { it.copy(refreshing = true) }
            // 手动下拉一定要有回音。不清掉去重记录的话，后台轮询早先报过的那条错
            // 会让这次下拉转完圈什么都不说，像是刷新被吞了。
            lastPullErr = null
            val nudged = try {
                nudgeUpload().also { if (pull()) toast("车况已更新", ToastKind.Ok) }
            } finally {
                state.update { it.copy(refreshing = false) }
            }
            if (nudged) {
                delay(UPLOAD_SETTLE_MS)
                pull()
            }
        }
    }

    /**
     * 进入行程相关页面时用：车况可能还停在上一轮上传，主动捅一次再读，
     * 刚停下的里程才能马上体现在行程里。两分钟内只捅一次，来回切页不折腾车机。
     * MQTT 车型每次读就是实时请求，不需要捅。
     */
    fun freshenTrips() {
        val session = state.value.session ?: return
        if (session.token.isBlank() || session.carId.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - lastTripNudgeAt < TRIP_NUDGE_COOLDOWN_MS) return
        lastTripNudgeAt = now
        scope.launch {
            if (session.useMqttCondition) {
                pull(ignoreHud = true, quiet = true)
                return@launch
            }
            nudgeUpload()
            delay(UPLOAD_SETTLE_MS)
            pull(ignoreHud = true, quiet = true)
        }
    }

    /** 只把上传指令送到就返回，不等回执。 */
    private suspend fun nudgeUpload(): Boolean {
        val session = state.value.session ?: return false
        if (!session.iovReady) return false
        return controller.submitSilent(ControlRequest(ControlCmd.UpCarCondition)) is Outcome.Ok
    }

    /**
     * 蓝牙锁车/关窗回执已经到了，TBox 把车况传上云还要十几秒。
     * 立刻读一次往往是旧值；HUD 还在时原来的 [pull] 还会直接跳过。
     * 捅一下主动上传，错开 HUD 后再补读几次，用户就不用连着下拉。
     */
    fun settle() {
        settleJob?.cancel()
        settleJob = scope.launch {
            nudgeUpload()
            delay(1_200)
            pull(ignoreHud = true)
            delay(UPLOAD_SETTLE_MS)
            pull(ignoreHud = true)
            delay(12_000)
            pull(ignoreHud = true)
        }
    }

    suspend fun pull(ignoreHud: Boolean = false, quiet: Boolean = false): Boolean {
        if (!ignoreHud && state.value.hud.visible) return false
        val session = state.value.session
        if (session == null || session.token.isBlank() || session.carId.isBlank()) return false
        pulling++
        val r = try {
            vehicleRepo.refresh()
        } finally {
            pulling--
        }
        return when (r) {
            is Outcome.Ok -> {
                if (state.value.session?.carId != session.carId) return false
                lastPullErr = null
                val now = System.currentTimeMillis()
                val gap = if (lastOkAt == 0L) Long.MAX_VALUE else now - lastOkAt
                lastOkAt = now
                val oilNote = if (r.value.hasFuel) " oil=${r.value.remainedOilMile} fuel=${r.value.remainingFuel}" else ""
                Diag.i(
                    "car",
                    "pull ok lock=${if (r.value.doorsLocked) "L" else "U"} " +
                        "soc=${r.value.socDsp} ev=${r.value.remainedPowerMile}$oilNote sentry=${r.value.sentry} gap=${gap.coerceAtMost(MAX_GAP_LOG) / 1000}s",
                )
                // 拉到车况就等于确认了联网，数字钥匙的离线额度该归零。
                controller.markBleOnline()
                val before = state.value.vehicle
                state.update { prev -> prev.copy(vehicle = mergeRemote(prev.vehicle, r.value)) }
                alertStore.ingest(before, state.value.vehicle, gap).firstOrNull()?.let { toast(it.title) }
                // 行程与小组件都要落盘。scope 跑在主线程，
                // 每 30 秒在主线程写两次 SharedPreferences 会让界面偶发一顿。
                val v = r.value
                val widget = widgetSnapshot()
                withContext(Dispatchers.IO) {
                    tripStore.ingest(
                        carId = session.carId,
                        odometerRaw = v.totalOdometer,
                        soc = v.reportedSoc,
                        speed = v.vehicleSpeed,
                        powered = v.reportedPoweredOn,
                        pluggedIn = v.gunConnected || v.charging,
                        now = now,
                    )
                    pushWidgetSnapshot(appContext, widget)
                }
                true
            }
            is Outcome.Err -> {
                if (!quiet) Diag.w("car", "pull fail ${r.message}")
                // 静默这次也不记 lastPullErr：记了就会把之后该说的那一次一起吃掉。
                if (!quiet && r.message != lastPullErr) {
                    lastPullErr = r.message
                    toast(r.message, ToastKind.Fail)
                }
                false
            }
        }
    }

    /** 桌面小组件只读缓存，所以每次拿到新车况都要顺手推一份过去。 */
    private fun widgetSnapshot(): WidgetSnapshot.Data {
        val s = state.value
        return s.vehicle.toWidgetData(
            plate = s.session?.plate.orEmpty(),
            signedIn = s.session != null,
        )
    }

    private fun mergeRemote(prev: VehicleSnapshot, remote: VehicleSnapshot): VehicleSnapshot {
        val merged = mergeHeld(prev, remote, hold, System.currentTimeMillis())
        hold = merged.hold
        if (merged.windowsLeftOpen) toast("车窗还开着")
        return merged.vehicle.copy(
            bleConnected = state.value.ble == BleLinkState.Connected,
            sentryAuto = if (appearanceStore.sentryAuto()) 1 else 0,
            sentryLv = appearanceStore.sentryLv(),
        )
    }

    /**
     * 本车走开会自动锁。GATT 掉线一阵还没回来，就把钉住的「未锁」改成已锁——
     * 否则乐观更新和 2 分钟 hold 会让首页继续写「未锁车」，按钮变成锁车。
     */
    fun markWalkAwayLocked() {
        hold = hold.walkAwayLocked(System.currentTimeMillis())
        state.update { s ->
            val v = s.vehicle
            if (v.doorsLocked) s
            else {
                Diag.i("ui", "walk-away mark locked")
                s.copy(
                    vehicle = v.copy(
                        driverDoorLock = IovSignals.DoorLock.LOCKED,
                        passengerDoorLock = IovSignals.DoorLock.LOCKED,
                        leftRearDoorLock = IovSignals.DoorLock.LOCKED,
                        rightRearDoorLock = IovSignals.DoorLock.LOCKED,
                    ),
                )
            }
        }
        val widget = widgetSnapshot()
        scope.launch(Dispatchers.IO) { pushWidgetSnapshot(appContext, widget) }
    }

    companion object {
        /** 车端收到指令到真把车况传上来的大致时间，用来决定补读一次的时机。 */
        const val UPLOAD_SETTLE_MS = 8_000L

        /** 进行程页触发主动上传的最小间隔。 */
        private const val TRIP_NUDGE_COOLDOWN_MS = 120_000L

        private const val FG_POLL_MS = 30_000L
        private const val BG_POLL_MS = 60_000L
        private const val BG_POLL_MAX_MS = 10 * 60_000L

        /** 回前台时车况比这旧就立刻读一次。 */
        private const val FOREGROUND_FRESH_MS = 5_000L

        /** 前台轮询 30 秒一次，再留一轮失败的余量。 */
        private const val LOCK_TRUST_MS = 65_000L

        /** 日志里 gap 封顶，首帧的 Long.MAX_VALUE 打出来没意义。 */
        private const val MAX_GAP_LOG = 24 * 60 * 60 * 1000L
    }
}
