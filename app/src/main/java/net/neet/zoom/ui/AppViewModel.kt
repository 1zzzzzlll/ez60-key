package net.neet.zoom.ui

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.graphics.toArgb
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.neet.zoom.BuildConfig
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.MemberDayRepository
import net.neet.zoom.core.auth.PointsRepository
import net.neet.zoom.core.auth.SignInRepository
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.bt.ConnectorState
import net.neet.zoom.core.bt.PileAuth
import net.neet.zoom.core.bt.PileState
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.designsystem.theme.zoomColors
import net.neet.zoom.core.model.AlertItem
import net.neet.zoom.core.model.AlertRule
import net.neet.zoom.core.model.AppUpdateUiState
import net.neet.zoom.core.model.Appearance
import net.neet.zoom.core.model.CarFeatures
import net.neet.zoom.core.model.ChargePlan
import net.neet.zoom.core.model.ConfirmLevel
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.CornerStyle
import net.neet.zoom.core.model.CustomScene
import net.neet.zoom.core.model.HomeModule
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.LauncherIcon
import net.neet.zoom.core.model.MemberDayWatch
import net.neet.zoom.core.model.MemberVehicle
import net.neet.zoom.core.model.PaintId
import net.neet.zoom.core.model.Scene
import net.neet.zoom.core.model.SceneRun
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.SignUiState
import net.neet.zoom.core.model.TechTheme
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.Trip
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.WidgetButton
import net.neet.zoom.core.model.batteryHeatArgs
import net.neet.zoom.core.model.isNewerAppVersion
import net.neet.zoom.core.model.openAirArgs
import net.neet.zoom.core.model.reserveChargeArgs
import net.neet.zoom.core.wearsync.SyncedAccent
import net.neet.zoom.core.wearsync.WatchSessionSync
import net.neet.zoom.core.wearsync.syncResultMessage
import net.neet.zoom.data.AlertStore
import net.neet.zoom.data.AppShortcuts
import net.neet.zoom.data.AppUpdater
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.data.InstallResult
import net.neet.zoom.data.MemberDayNotifier
import net.neet.zoom.data.SceneStore
import net.neet.zoom.data.SettingsMirror
import net.neet.zoom.data.TripStore
import net.neet.zoom.data.WashModeStore
import net.neet.zoom.service.DigitalKeyEngine
import net.neet.zoom.service.DigitalKeyService
import net.neet.zoom.service.KeepAlive
import net.neet.zoom.ui.manual.ManualWebHolder
import net.neet.zoom.widget.WidgetSnapshot
import net.neet.zoom.widget.pushWidgetSnapshot
import javax.inject.Inject

enum class ToastKind { Info, Ok, Fail }

data class ToastItem(val id: Long, val message: String, val kind: ToastKind = ToastKind.Info)

data class AppUiState(
    val session: Session? = null,
    /** 本车功能开关。界面显隐都看它，本车没有的能力不要露出来。 */
    val features: CarFeatures = CarFeatures.Empty,
    val appearance: Appearance = Appearance(),
    val vehicle: VehicleSnapshot = VehicleSnapshot(),
    val ble: BleLinkState = BleLinkState.Idle,
    val bleKeyReady: Boolean = false,
    val bleKeyMac: String = "",
    /** 数字钥匙还剩几次离线控车。0 表示只能走云端，控车会要 PIN。 */
    val bleOfflineLeft: Int = 0,
    /** 蓝牙通道可用。为真时高风险指令的长按降级成单击，见 `ControlCmd.confirmVia`。 */
    val bleRke: Boolean = false,
    /** 数字钥匙实时信号强度（dBm）；未连接为 null。 */
    val bleRssi: Int? = null,
    /** 无感开闭锁总开关。 */
    val autoKeyEnabled: Boolean = false,
    /** 洗车/维修模式：开启期间车辆保持解锁。 */
    val washMode: Boolean = false,
    val pile: PileState = PileState(),
    val hud: HudState = HudState(),
    val toasts: List<ToastItem> = emptyList(),
    val pinPending: ControlRequest? = null,
    val pinTitle: String = "",
    val pinSub: String = "",
    val authIsSms: Boolean = false,
    val smsType: String = "0",
    val pinVerifying: Boolean = false,
    val pinError: String = "",
    val pinResetSeq: Int = 0,
    val smsCooldownSec: Int = 0,
    val sheet: SheetContent? = null,
    val refreshing: Boolean = false,
    val sceneRun: SceneRun? = null,
    val alerts: List<AlertItem> = emptyList(),
    val alertRules: Set<AlertRule> = emptySet(),
    val chargePlan: ChargePlan = ChargePlan(),
    val customScenes: List<CustomScene> = emptyList(),
    val trips: List<Trip> = emptyList(),
    /** 正在开的这一段；停车满静止阈值前会先挂在这里。 */
    val liveTrip: Trip? = null,
    val reportNoteSeen: Boolean = false,
    val sign: SignUiState = SignUiState(),
    /** 品牌积分余额，没拉到过就是 null，界面不显示。 */
    val points: Long? = null,
    val memberDay: MemberDayWatch = MemberDayWatch(),
    val memberDayNotify: Boolean = true,
    val vehicles: List<MemberVehicle> = emptyList(),
    val vehiclesLoading: Boolean = false,
    val switchingVin: String = "",
    /** 当前车辆的本地自定义昵称（按 VIN 独立保存）；为空时退回「我的爱车」。 */
    val carNickname: String = "",
    val appUpdate: AppUpdateUiState = AppUpdateUiState(),
    /** 正在把登录态同步到手表。 */
    val watchSyncing: Boolean = false,
)

sealed interface SheetContent {
    data object Health : SheetContent
    data class Paint(val initialTab: Int = 0) : SheetContent
    data object QuickEditor : SheetContent
}

@HiltViewModel
class AppViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val vehicleRepo: VehicleRepository,
    private val signIn: SignInRepository,
    private val points: PointsRepository,
    private val memberDay: MemberDayRepository,
    private val memberDayNotifier: MemberDayNotifier,
    private val controller: VehicleController,
    private val appearanceStore: AppearanceStore,
    private val shortcuts: AppShortcuts,
    private val pileAuth: PileAuth,
    private val alertStore: AlertStore,
    private val sceneStore: SceneStore,
    private val tripStore: TripStore,
    private val toaster: Toaster,
    private val appUpdater: AppUpdater,
    private val watchSync: WatchSessionSync,
    // 只为了让它在启动时被构造：卸载重装后会自动把用户设置补回来。
    @Suppress("unused") private val settingsMirror: SettingsMirror,
    private val autoKey: AutoKeyStore,
    private val wash: WashModeStore,
    private val engine: DigitalKeyEngine,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(
        AppUiState(
            appearance = appearanceStore.state.value,
            session = auth.session.value,
            vehicle = VehicleSnapshot(
                sentryAuto = if (appearanceStore.sentryAuto()) 1 else 0,
                sentryLv = appearanceStore.sentryLv(),
            ),
            chargePlan = appearanceStore.chargePlan(),
            memberDayNotify = appearanceStore.memberDayNotify(),
            carNickname = appearanceStore.carNickname(auth.session.value?.vin),
        ),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var poll: Job? = null
    private var memberDayJob: Job? = null
    private var updateCheckJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var lastAutoUpdateAttemptAt = 0L
    private var activeSessionKey = ""
    private var lastRiskSmsSentAt = 0L
    private var smsCooldownJob: Job? = null
    private var toastSeq = 0L
    private var sampledApis = false
    private val sync = VehicleSync(
        viewModelScope, _state, vehicleRepo, controller, appearanceStore, alertStore, tripStore, appContext, ::toast,
    )
    private val scenes = SceneRunner(viewModelScope, _state, controller, vehicleRepo, sync, ::enrich, ::toast)

    init {
        viewModelScope.launch {
            auth.session.collectLatest { session ->
                val switching = _state.value.switchingVin.isNotBlank()
                _state.update {
                    it.copy(
                        session = session,
                        features = session?.features ?: CarFeatures.Empty,
                        carNickname = appearanceStore.carNickname(session?.vin),
                    )
                }
                noteSunroofSupport(session?.features ?: CarFeatures.Empty)
                controller.syncBleKey()
                if (session != null) {
                    val key = "${session.token}|${session.carId}|${session.vin}"
                    // 切换车辆时由 switchVehicle 清理旧连接和状态后统一重启轮询，避免竞态把新拉到的数据冲掉；
                    // 资料补齐（昵称/头像）写入不改 token/carId/vin，避免重进 startPoll 并发打断进行中的请求。
                    if (!switching && (key != activeSessionKey || poll?.isActive != true)) {
                        activeSessionKey = key
                        startPoll()
                    }
                } else {
                    activeSessionKey = ""
                    poll?.cancel()
                    // 没有登录态就控不了车：洗车/维修模式跟着关掉，免得下次登录时还在保持解锁。
                    if (wash.enabled.value) wash.setEnabled(false)
                    stopDigitalKey()
                    sync.reset()
                    _state.update {
                        it.copy(
                            vehicle = VehicleSnapshot(
                                sentryAuto = if (appearanceStore.sentryAuto()) 1 else 0,
                                sentryLv = appearanceStore.sentryLv(),
                            ),
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            appearanceStore.state.collectLatest { app ->
                _state.update { it.copy(appearance = app) }
                shortcuts.sync(app.paint, app.techTheme, app.techIntensity)
            }
        }
        viewModelScope.launch {
            appearanceStore.state
                .map { Triple(it.paint, it.techTheme, it.techIntensity) }
                .distinctUntilChanged()
                .drop(1)
                .collect { sendThemeToWatch() }
        }
        viewModelScope.launch {
            sceneStore.scenes.collectLatest { list ->
                _state.update { it.copy(customScenes = list) }
            }
        }
        viewModelScope.launch {
            tripStore.trips.collectLatest { list ->
                _state.update { it.copy(trips = list) }
            }
        }
        viewModelScope.launch {
            tripStore.live.collectLatest { trip ->
                _state.update { it.copy(liveTrip = trip) }
            }
        }
        viewModelScope.launch {
            tripStore.reportNoteSeen.collectLatest { seen ->
                _state.update { it.copy(reportNoteSeen = seen) }
            }
        }
        viewModelScope.launch {
            toaster.events.collect { (msg, kind) -> toast(msg, kind) }
        }
        viewModelScope.launch {
            controller.hud.collectLatest { hud -> _state.update { it.copy(hud = hud) } }
        }
        viewModelScope.launch {
            var connected = false
            controller.bleState.collect { ble ->
                val dropped = connected && ble != BleLinkState.Connected
                connected = ble == BleLinkState.Connected
                _state.update { it.copy(ble = ble, vehicle = it.vehicle.copy(bleConnected = connected)) }
                if (dropped) {
                    // 中距离偶发掉线别拍板；走远自动锁是几秒之后的事。
                    viewModelScope.launch {
                        delay(WALK_AWAY_LOCK_MS)
                        if (_state.value.ble != BleLinkState.Connected) sync.markWalkAwayLocked()
                    }
                }
            }
        }
        viewModelScope.launch {
            controller.bleKeyReady.collectLatest { ready -> _state.update { it.copy(bleKeyReady = ready) } }
        }
        viewModelScope.launch {
            controller.bleKeyMac.collectLatest { mac -> _state.update { it.copy(bleKeyMac = mac) } }
        }
        viewModelScope.launch {
            controller.bleOfflineLeft.collectLatest { n -> _state.update { it.copy(bleOfflineLeft = n) } }
        }
        viewModelScope.launch {
            controller.bleRkeReady.collectLatest { on -> _state.update { it.copy(bleRke = on) } }
        }
        viewModelScope.launch {
            controller.bleRssi.collectLatest { r -> _state.update { it.copy(bleRssi = r) } }
        }
        viewModelScope.launch {
            autoKey.enabled.collectLatest { on -> _state.update { it.copy(autoKeyEnabled = on) } }
        }
        viewModelScope.launch {
            wash.enabled.collectLatest { on -> _state.update { it.copy(washMode = on) } }
        }
        viewModelScope.launch {
            // 洗车/维修模式的自动解锁缺控车码：App 在前台就直接弹输码框，和手动点「解锁」一样。
            engine.washPinRequest.collect {
                if (_state.value.pinPending == null && _state.value.session != null) {
                    _state.update {
                        it.copy(
                            pinPending = ControlRequest(ControlCmd.UnLockDoor),
                            pinTitle = "输入 6 位控车码",
                            pinSub = "解锁 · 洗车/维修模式",
                            authIsSms = false,
                            pinVerifying = false,
                            pinError = "",
                            pinResetSeq = it.pinResetSeq + 1,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            // 车况里的停车位置落盘，位置门控靠它判断手机离车多远。
            _state.map { it.vehicle }.distinctUntilChanged().collect { vehicle ->
                if (vehicle.hasFix) autoKey.saveCarLocation(vehicle.lat, vehicle.lng)
                // 界面轮询拿到的是最新锁车状态，常驻通知跟着更新。
                engine.reportSnapshot(vehicle)
            }
        }
        viewModelScope.launch {
            pileAuth.state.collect { pile ->
                val wasCharging = _state.value.pile.connector == ConnectorState.CHARGING
                _state.update { it.copy(pile = pile) }
                // 桩刚启停成功：让车端立即上传一次车况再补读，页面上的充电数据不用等下一轮轮询。
                if (wasCharging != (pile.connector == ConnectorState.CHARGING)) sync.settle()
            }
        }
        viewModelScope.launch {
            pileAuth.notices.collect { toast(it) }
        }
        viewModelScope.launch {
            _state.map { it.vehicle.gunConnected to it.vehicle.charging }
                .distinctUntilChanged()
                .collect { (gun, charging) -> pileAuth.onGun(gun, charging) }
        }
        viewModelScope.launch {
            alertStore.items.collectLatest { items -> _state.update { it.copy(alerts = items) } }
        }
        viewModelScope.launch {
            alertStore.enabled.collectLatest { rules -> _state.update { it.copy(alertRules = rules) } }
        }
        viewModelScope.launch {
            signIn.state.collectLatest { sign -> _state.update { it.copy(sign = sign) } }
        }
        viewModelScope.launch {
            points.points.collectLatest { p -> _state.update { it.copy(points = p) } }
        }
        viewModelScope.launch {
            memberDay.watch.collectLatest { watch -> _state.update { it.copy(memberDay = watch) } }
        }
    }

    fun setAlertRule(rule: AlertRule, on: Boolean) = alertStore.setRule(rule, on)

    fun clearAlerts() {
        alertStore.clear()
        toast("提醒记录已清空")
    }

    fun retryDigitalKey() {
        viewModelScope.launch {
            when (val r = controller.connectBle()) {
                is Outcome.Ok -> toast("数字钥匙已就绪", ToastKind.Ok)
                is Outcome.Err -> toast(r.message, ToastKind.Fail)
            }
        }
    }

    /** 拉取账号名下的所有车辆（车主车 + 钥匙分享授权车），供设置页手动切换。 */
    fun loadVehicles(force: Boolean = false) {
        if (_state.value.vehiclesLoading) return
        if (!force && _state.value.vehicles.isNotEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(vehiclesLoading = true) }
            when (val r = auth.fetchMemberVehicles()) {
                is Outcome.Ok -> _state.update { it.copy(vehicles = r.value, vehiclesLoading = false) }
                is Outcome.Err -> {
                    _state.update { it.copy(vehiclesLoading = false) }
                    if (force) toast(r.message, ToastKind.Fail)
                }
            }
        }
    }

    /** 切换到目标车辆：先校验该车能否拿到车控详情，通过后再切会话并重置旧车状态。 */
    fun switchVehicle(vehicle: MemberVehicle, onDone: () -> Unit = {}) {
        if (_state.value.switchingVin.isNotBlank()) return
        val cur = _state.value.session
        if (cur != null && vehicle.vin.equals(cur.vin, ignoreCase = true) && cur.carId.isNotBlank()) {
            toast("已经是当前车辆")
            onDone()
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(switchingVin = vehicle.vin) }
            when (val r = auth.switchVehicle(vehicle)) {
                is Outcome.Ok -> {
                    poll?.cancel()
                    controller.disconnectBle()
                    // 洗车/维修模式只针对当时那一辆车，换车就关掉。
                    if (wash.enabled.value) wash.setEnabled(false)
                    vehicleRepo.disconnectMqtt()
                    sync.reset()
                    _state.update {
                        it.copy(
                            session = r.value,
                            features = r.value.features,
                            carNickname = appearanceStore.carNickname(r.value.vin),
                            switchingVin = "",
                            vehicle = VehicleSnapshot(
                                sentryAuto = if (appearanceStore.sentryAuto()) 1 else 0,
                                sentryLv = appearanceStore.sentryLv(),
                            ),
                        )
                    }
                    noteSunroofSupport(r.value.features)
                    activeSessionKey = "${r.value.token}|${r.value.carId}|${r.value.vin}"
                    startPoll()
                    toast("已切换到 ${r.value.displaySeries.ifBlank { vehicle.displayTitle }}", ToastKind.Ok)
                    onDone()
                }
                is Outcome.Err -> {
                    _state.update { it.copy(switchingVin = "") }
                    toast(r.message, ToastKind.Fail)
                }
            }
        }
    }

    private var loggedSunroofFlags: List<Boolean?>? = null

    /**
     * 把天窗相关的两个能力位记进诊断日志。遮阳帘指令没反应时先看这里：
     * 服务端按车型下发，为 0 说明这辆车不支持远程开合。
     */
    private fun noteSunroofSupport(features: CarFeatures) {
        val now = listOf(features.flags["#dormerBtn"], features.flags["#SkylightWarpingBtn"])
        if (now == loggedSunroofFlags) return
        loggedSunroofFlags = now
        Diag.i("car", "features #dormerBtn=${now[0]} #SkylightWarpingBtn=${now[1]}")
    }
    /** 保存当前车辆的本地自定义昵称；留空恢复默认「我的爱车」。 */
    fun setCarNickname(nickname: String) {
        val vin = _state.value.session?.vin
        val trimmed = nickname.trim()
        appearanceStore.setCarNickname(vin, trimmed)
        _state.update { it.copy(carNickname = trimmed) }
        toast(if (trimmed.isBlank()) "已恢复默认名称" else "已保存车辆昵称", ToastKind.Ok)
    }

    fun startDigitalKey() {
        engine.poke()
        // 登录/授权回调都会走到这里：两个开关有任意一个开着就把保活服务补上。
        if (autoKey.enabled.value || wash.enabled.value) {
            runCatching {
                ContextCompat.startForegroundService(appContext, DigitalKeyService.intent(appContext))
            }
        }
    }

    fun onForeground() {
        engine.setUiForeground(true)
        // 程序没跑的那段时间也要能把上一趟收掉，别等下一次轮询。
        tripStore.closeIfIdle()
        sync.onForeground()
    }

    fun onBackground() {
        engine.setUiForeground(false)
        sync.onBackground()
    }

    /** 无感开闭锁总开关：开启即拉起保活服务，关闭即停止。 */
    fun setAutoKeyEnabled(on: Boolean) {
        autoKey.setEnabled(on)
        if (on) {
            runCatching {
                ContextCompat.startForegroundService(appContext, DigitalKeyService.intent(appContext))
            }.onFailure { Diag.w("autokey", "start service fail: ${it.javaClass.simpleName}") }
            engine.poke()
            toast("无感开闭锁已开启", ToastKind.Ok)
        } else {
            // 洗车/维修模式还开着的话，保活服务要留给它用。
            if (!wash.enabled.value) {
                appContext.stopService(DigitalKeyService.intent(appContext))
                // 服务没在跑时 stopService 不会触发 onDestroy，心跳得在这里撤掉。
                KeepAlive.stop(appContext)
            }
            engine.poke()
            toast("已关闭无感开闭锁")
        }
    }

    /** 洗车/维修模式：开启后车辆保持解锁，直到手动关闭或满 12 小时。 */
    fun setWashMode(on: Boolean) {
        wash.setEnabled(on)
        if (on) {
            runCatching {
                ContextCompat.startForegroundService(appContext, DigitalKeyService.intent(appContext))
            }.onFailure { Diag.w("autokey", "start service fail: ${it.javaClass.simpleName}") }
            toast("洗车/维修模式已开启，车辆将保持解锁", ToastKind.Ok)
        } else {
            if (!autoKey.enabled.value) appContext.stopService(DigitalKeyService.intent(appContext))
            toast("已关闭洗车/维修模式")
        }
    }

    /**
     * 首页锁钮按「显示态」取反。显示态不可信时（刚回前台、车况还是开车路上那份）
     * 先现读一次：车门其实已经是目标态，就只更新界面、不发指令——
     * 显示「已锁」实际没锁时，原来会照着旧状态发出解锁。
     * 读不到就照原样发，不能让按钮因为网络慢变成没反应。
     */
    fun toggleLock(cmd: ControlCmd) {
        // 洗车/维修模式开启时锁了也会被自动解锁，直接说清楚，不发这条注定被撤回的指令。
        if (cmd == ControlCmd.LockDoor && wash.enabled.value) {
            toast("洗车/维修模式开启中，车辆会保持解锁")
            return
        }
        if (sync.lockTrusted()) {
            requestControl(cmd)
            return
        }
        viewModelScope.launch {
            val fresh = sync.fresh(LOCK_CONFIRM_MS)
            val wantLocked = cmd == ControlCmd.LockDoor
            if (fresh != null && fresh.doorsLocked == wantLocked) {
                Diag.i("ui", "lock toggle skip ${cmd.cloud}: car already ${if (wantLocked) "L" else "U"}")
                toast(if (wantLocked) "车门已经锁好了" else "车门其实没锁，已刷新状态", ToastKind.Info)
                return@launch
            }
            Diag.i("ui", "lock toggle confirmed ${cmd.cloud} fresh=${fresh != null}")
            requestControl(cmd)
        }
    }

    /** 回到前台立刻扫一轮或核对连接。走远再回来打开 App 时，别干等定时轮询。 */
    fun pokeDigitalKey() {
        engine.setUiForeground(true)
        engine.poke()
    }

    /** 回前台补打一次签到，顺手刷新积分（签到会加分）。已签过会立刻返回。 */
    fun pokeSign() {
        if (_state.value.session?.loggedIn != true) return
        viewModelScope.launch {
            signIn.ensureToday()
            runCatching { points.refresh() }
        }
    }

    /** 回前台看一眼有没有新的会员日，有新的就发通知栏提醒。 */
    fun pokeMemberDay() {
        val notify = _state.value.memberDayNotify
        if (_state.value.session?.loggedIn != true) return
        if (memberDayJob?.isActive == true) return
        // 关了提醒也照常探一次：「我的」页那行「第 N 期可报名」靠它更新。
        memberDayJob = viewModelScope.launch {
            val r = memberDay.probe()
            if (r !is Outcome.Ok) return@launch
            val watch = r.value.watch
            if (watch.entered || watch.enrollEnded) memberDayNotifier.withdraw()
            if (notify && r.value.alert) memberDayNotifier.send(watch)
        }
    }

    fun setMemberDayNotify(on: Boolean) {
        appearanceStore.setMemberDayNotify(on)
        if (!on) memberDayNotifier.withdraw()
        _state.update { it.copy(memberDayNotify = on) }
        toast(if (on) "有新一期会员日时会提醒你" else "已关闭会员日提醒")
    }

    /** 启动或回到前台时检查是否有新版本；返回授予未知应用权限后也会自动拉起安装器。 */
    fun pokeAppUpdate() {
        val cur = _state.value.appUpdate
        if (cur.awaitingInstallPermission && appUpdater.canInstallPackages()) {
            _state.update {
                it.copy(appUpdate = it.appUpdate.copy(awaitingInstallPermission = false))
            }
            installReadyAppUpdate()
            return
        }
        if (cur.downloading || updateCheckJob?.isActive == true || !appUpdater.shouldAutoCheck()) return
        val now = System.currentTimeMillis()
        if (now - lastAutoUpdateAttemptAt < AUTO_UPDATE_RETRY_GAP_MS) return
        lastAutoUpdateAttemptAt = now

        updateCheckJob = viewModelScope.launch {
            when (val r = appUpdater.fetchLatestRelease()) {
                is Outcome.Ok -> {
                    appUpdater.markAutoChecked()
                    val remote = r.value
                    if (isNewerAppVersion(BuildConfig.VERSION_NAME, remote.tagName)) {
                        val cached = appUpdater.cachedReadyApk(remote)
                        val shouldOpen = !appUpdater.isTagIgnored(remote.tagName) && _state.value.pinPending == null
                        _state.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    available = remote,
                                    readyApkPath = cached?.absolutePath.orEmpty(),
                                    dialogOpen = shouldOpen || it.appUpdate.dialogOpen,
                                ),
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    available = null,
                                    readyApkPath = "",
                                    dialogOpen = false,
                                ),
                            )
                        }
                    }
                }
                is Outcome.Err -> Unit
            }
        }
    }

    fun checkAppUpdateManual() {
        val cur = _state.value.appUpdate
        if (cur.downloading) {
            _state.update { it.copy(appUpdate = it.appUpdate.copy(dialogOpen = true)) }
            return
        }
        if (updateCheckJob?.isActive == true) return
        _state.update {
            it.copy(appUpdate = it.appUpdate.copy(checking = true, error = ""))
        }
        updateCheckJob = viewModelScope.launch {
            when (val r = appUpdater.fetchLatestRelease()) {
                is Outcome.Ok -> {
                    appUpdater.markAutoChecked()
                    val remote = r.value
                    if (isNewerAppVersion(BuildConfig.VERSION_NAME, remote.tagName)) {
                        val cached = appUpdater.cachedReadyApk(remote)
                        _state.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    checking = false,
                                    available = remote,
                                    readyApkPath = cached?.absolutePath.orEmpty(),
                                    dialogOpen = true,
                                    error = "",
                                ),
                            )
                        }
                    } else {
                        _state.update {
                            it.copy(
                                appUpdate = it.appUpdate.copy(
                                    checking = false,
                                    available = null,
                                    readyApkPath = "",
                                    dialogOpen = false,
                                    error = "",
                                ),
                            )
                        }
                        toast("当前已是最新版本 v${BuildConfig.VERSION_NAME}", ToastKind.Ok)
                    }
                }
                is Outcome.Err -> {
                    _state.update { it.copy(appUpdate = it.appUpdate.copy(checking = false)) }
                    toast(r.message, ToastKind.Fail)
                }
            }
        }
    }

    fun openAppUpdateDialog() {
        if (_state.value.appUpdate.available != null) {
            _state.update {
                it.copy(appUpdate = it.appUpdate.copy(dialogOpen = true, error = ""))
            }
        } else {
            checkAppUpdateManual()
        }
    }

    fun dismissAppUpdateDialog() {
        val downloading = _state.value.appUpdate.downloading
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    dialogOpen = false,
                    awaitingInstallPermission = false,
                ),
            )
        }
        if (downloading) {
            toast("正在后台下载更新，可在设置页查看进度")
        }
    }

    fun ignoreCurrentAppUpdate() {
        val tag = _state.value.appUpdate.available?.tagName ?: return
        appUpdater.ignoreTag(tag)
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    dialogOpen = false,
                    awaitingInstallPermission = false,
                ),
            )
        }
        toast("已忽略 $tag 自动提醒，仍可在设置页手动更新")
    }

    fun startOrInstallAppUpdate() {
        val cur = _state.value.appUpdate
        val info = cur.available ?: return
        val readyPath = cur.readyApkPath
        if (readyPath.isNotBlank() && java.io.File(readyPath).exists()) {
            installReadyAppUpdate()
            return
        }
        if (updateDownloadJob?.isActive == true) return
        updateDownloadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    appUpdate = it.appUpdate.copy(
                        downloading = true,
                        progressPercent = 0,
                        downloadedBytes = 0L,
                        totalBytes = info.sizeBytes,
                        readyApkPath = "",
                        awaitingInstallPermission = false,
                        error = "",
                    ),
                )
            }
            when (
                val r = appUpdater.downloadApk(info) { dl, total, pct ->
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                downloadedBytes = dl,
                                totalBytes = total,
                                progressPercent = pct,
                            ),
                        )
                    }
                }
            ) {
                is Outcome.Ok -> {
                    val file = r.value
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                downloading = false,
                                progressPercent = 100,
                                downloadedBytes = file.length(),
                                totalBytes = file.length(),
                                readyApkPath = file.absolutePath,
                                error = "",
                            ),
                        )
                    }
                    launchApkInstaller(file)
                }
                is Outcome.Err -> {
                    _state.update {
                        it.copy(
                            appUpdate = it.appUpdate.copy(
                                downloading = false,
                                error = r.message,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun cancelAppUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _state.update {
            it.copy(
                appUpdate = it.appUpdate.copy(
                    downloading = false,
                    progressPercent = 0,
                    downloadedBytes = 0L,
                ),
            )
        }
        toast("已取消下载")
    }

    private fun installReadyAppUpdate() {
        val path = _state.value.appUpdate.readyApkPath
        if (path.isBlank()) return
        launchApkInstaller(java.io.File(path))
    }

    private fun launchApkInstaller(file: java.io.File) {
        when (appUpdater.installApk(file)) {
            InstallResult.Launched -> Unit
            InstallResult.NeedsPermission -> {
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            awaitingInstallPermission = true,
                            dialogOpen = true,
                        ),
                    )
                }
                toast("请开启「允许安装未知应用」权限后返回继续安装", ToastKind.Info)
                appUpdater.openInstallPermissionSettings()
            }
            InstallResult.MissingFile -> {
                _state.update { it.copy(appUpdate = it.appUpdate.copy(readyApkPath = "")) }
                startOrInstallAppUpdate()
            }
            InstallResult.Failed -> {
                _state.update {
                    it.copy(
                        appUpdate = it.appUpdate.copy(
                            error = "无法拉起系统安装器，请点击「浏览器下载」手动安装",
                        ),
                    )
                }
            }
        }
    }

    fun stopDigitalKey() {
        controller.disconnectBle()
        appContext.stopService(DigitalKeyService.intent(appContext))
    }

    fun setPilePin(pin: String) = pileAuth.setPin(pin)

    fun setPileRemember() = pileAuth.setRemember(!_state.value.pile.rememberPin)

    fun setPilePhone(phone: String) = pileAuth.setPhone(phone)

    fun togglePileAutoStart() = pileAuth.setAutoStart(!_state.value.pile.autoStart)

    fun scanPile() = pileAuth.startScan()

    fun bindPile(address: String) = pileAuth.bind(address)

    fun togglePileCharge() = pileAuth.toggleCharge()

    fun toast(message: String, kind: ToastKind = ToastKind.Info) {
        val shown = friendlyMessage(message)
        val id = ++toastSeq
        _state.update { it.copy(toasts = it.toasts + ToastItem(id, shown, kind)) }
        viewModelScope.launch {
            delay(2400)
            _state.update { s -> s.copy(toasts = s.toasts.filterNot { it.id == id }) }
        }
    }

    fun setTheme(mode: ThemeMode) = appearanceStore.setTheme(mode)
    fun setTechTheme(theme: TechTheme) = appearanceStore.setTechTheme(theme)
    fun setTechIntensity(level: Int) = appearanceStore.setTechIntensity(level)
    fun setUiScale(scale: Float) = appearanceStore.setUiScale(scale)
    fun setFontScale(scale: Float) = appearanceStore.setFontScale(scale)
    fun setIconScale(scale: Float) = appearanceStore.setIconScale(scale)
    fun setCornerStyle(corner: CornerStyle) = appearanceStore.setCornerStyle(corner)
    fun setPaint(id: PaintId) = appearanceStore.setPaint(id)
    fun setLauncherIcon(icon: LauncherIcon) = appearanceStore.setLauncherIcon(icon)
    fun setHomeModules(modules: List<HomeModule>) = appearanceStore.setHomeModules(modules)
    fun setQuickButtons(buttons: List<WidgetButton>) = appearanceStore.setQuickButtons(buttons)
    fun setWidgetButtons(buttons: List<WidgetButton>) = appearanceStore.setWidgetButtons(buttons)
    fun resetAppearanceDefaults() {
        appearanceStore.resetDefaults()
        toast("已恢复默认外观与尺寸")
    }

    private fun currentAccent(): SyncedAccent {
        val appearance = appearanceStore.state.value
        fun accent(dark: Boolean): Long =
            zoomColors(dark = dark, paint = appearance.paint, techTheme = appearance.techTheme, techIntensity = appearance.techIntensity)
                .ink.toArgb().toLong() and 0xFFFFFFFFL
        return SyncedAccent(dark = accent(true), light = accent(false))
    }

    private fun sendThemeToWatch() {
        viewModelScope.launch {
            try {
                watchSync.sendTheme(currentAccent())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diag.w("sync", "主题色同步失败 ${e.javaClass.simpleName}")
            }
        }
    }

    /** 把登录态发给已连接的 Wear OS 手表，结果逐块提示。 */
    fun syncSessionToWatch() {
        if (_state.value.watchSyncing) return
        if (_state.value.session?.loggedIn != true) {
            toast("请先登录", ToastKind.Fail)
            return
        }
        _state.update { it.copy(watchSyncing = true) }
        viewModelScope.launch {
            val results = try {
                watchSync.send()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                listOf(WatchSessionSync.Result.Failed("", "同步时出现异常"))
            }
            _state.update { it.copy(watchSyncing = false) }
            results.forEach { result ->
                val ok = result is WatchSessionSync.Result.Success
                toast(syncResultMessage(result), if (ok) ToastKind.Ok else ToastKind.Fail)
            }
            sendThemeToWatch()
        }
    }

    fun logout() {
        stopDigitalKey()
        activeSessionKey = ""
        lastRiskSmsSentAt = 0L
        smsCooldownJob?.cancel()
        smsCooldownJob = null
        signIn.reset()
        points.clear()
        _state.update {
            it.copy(
                vehicles = emptyList(),
                vehiclesLoading = false,
                switchingVin = "",
                smsCooldownSec = 0,
            )
        }
        auth.logout()
        // 桌面小组件读的是本地缓存，不清就会一直显示上一个账号的电量。
        viewModelScope.launch(Dispatchers.IO) {
            vehicleRepo.disconnectMqtt()
            pushWidgetSnapshot(appContext, WidgetSnapshot.Data())
        }
        ManualWebHolder.release()
        toast("已退出登录")
    }

    fun requestControl(cmd: ControlCmd, args: Map<String, String> = emptyMap()) {
        val v = _state.value
        Diag.i(
            "ui",
            "tap ${cmd.cloud} uiLock=${if (v.vehicle.doorsLocked) "L" else "U"} " +
                "ble=${v.ble} rke=${v.bleRke} stale=${v.vehicle.stale}",
        )
        val filled = ControlRequest(cmd, enrich(cmd, args))
        when (cmd.level) {
            ConfirmLevel.Tap -> dispatch(filled)
            ConfirmLevel.Hold -> dispatch(filled)
            ConfirmLevel.Pin -> _state.update {
                it.copy(
                    pinPending = filled,
                    pinTitle = "输入控车 PIN",
                    pinSub = cmd.label,
                )
            }
        }
    }

    fun toggleChargeReserve() {
        val v = _state.value.vehicle
        if (v.chargeReserveOn) {
            requestControl(ControlCmd.CancelReserve, v.reserveChargeArgs(enable = false))
        } else {
            requestControl(ControlCmd.ReserveCharge, v.reserveChargeArgs(enable = true))
        }
    }

    fun saveChargeWindow(startHm: String, stopHm: String, untilFull: Boolean) {
        val v = _state.value.vehicle
        requestControl(
            ControlCmd.ReserveCharge,
            v.reserveChargeArgs(enable = true, startHm = startHm, stopHm = stopHm, untilFull = untilFull),
        )
    }

    fun toggleBatteryHeat() {
        val v = _state.value.vehicle
        if (v.batteryHeatOn) {
            requestControl(ControlCmd.CancelReserveBatteryHeating, v.batteryHeatArgs(enable = false))
        } else {
            requestControl(ControlCmd.ReservationBatteryHeating, v.batteryHeatArgs(enable = true))
        }
    }

    fun saveHeatTime(hm: String) {
        val v = _state.value.vehicle
        requestControl(ControlCmd.ReservationBatteryHeating, v.batteryHeatArgs(enable = true, hm = hm))
    }

    fun saveChargePlan(plan: ChargePlan) {
        appearanceStore.setChargePlan(plan)
        _state.update { it.copy(chargePlan = plan) }
        toast(if (plan.ready) "已保存，电费按估算显示" else "已保存")
    }

    /** 成功提示为「交流充电枪已解锁」。 */
    fun unlockChargingGun() {
        if (!_state.value.features.chargeGunUnlock) return
        dispatch(ControlRequest(ControlCmd.UnlockChargingGun), successToast = "交流充电枪已解锁")
    }

    fun confirmPin(pin: String) {
        val cur = _state.value
        if (cur.pinVerifying) return
        val pending = cur.pinPending ?: return
        val sms = cur.authIsSms
        val type = cur.smsType
        if (sms) {
            _state.update { it.copy(pinVerifying = true, pinError = "") }
            viewModelScope.launch {
                when (val r = controller.verifyRiskSms(pin, type)) {
                    is Outcome.Ok -> {
                        _state.update {
                            it.copy(
                                pinPending = null,
                                authIsSms = false,
                                pinVerifying = false,
                                pinError = "",
                            )
                        }
                        toast("短信验证通过，正在下发", ToastKind.Ok)
                        dispatch(pending)
                    }
                    is Outcome.Err -> {
                        val hint = if (r.code == "100511" || r.message.contains("验证码")) {
                            "短信验证码错误或已过期（请填手机短信验证码，非 6 位控车 PIN 码）"
                        } else {
                            friendlyMessage(r.message)
                        }
                        _state.update {
                            it.copy(
                                pinVerifying = false,
                                pinError = hint,
                                pinResetSeq = it.pinResetSeq + 1,
                            )
                        }
                    }
                }
            }
        } else {
            _state.update { it.copy(pinPending = null, pinVerifying = false, pinError = "") }
            // 洗车/维修模式期间输过的控车码，后台自动解锁接着用。
            engine.rememberWashPin(pin)
            dispatch(pending.copy(pin = pin))
        }
    }

    fun dismissPin() = _state.update {
        it.copy(pinPending = null, authIsSms = false, pinVerifying = false, pinError = "")
    }

    fun resendSms() = requestRiskSms(manual = true)

    private fun requestRiskSms(manual: Boolean) {
        val now = System.currentTimeMillis()
        val remainSec = ((SMS_COOLDOWN_MS - (now - lastRiskSmsSentAt)) / 1000L).toInt()
        if (lastRiskSmsSentAt > 0L && remainSec > 0) {
            startSmsCooldown(remainSec)
            if (manual) toast("验证码已发送，请 ${remainSec} 秒后再试")
            return
        }
        viewModelScope.launch {
            when (val r = controller.sendRiskSms()) {
                is Outcome.Ok -> {
                    lastRiskSmsSentAt = System.currentTimeMillis()
                    startSmsCooldown((SMS_COOLDOWN_MS / 1000L).toInt())
                    _state.update { it.copy(pinError = "") }
                    toast("短信验证码已发送", ToastKind.Ok)
                }
                is Outcome.Err -> {
                    if (r.code == "40003") {
                        startSmsCooldown(SMS_RATE_LIMIT_COOLDOWN_SEC)
                        toast("验证码刚发送过，请直接查收短信", ToastKind.Info)
                    } else {
                        _state.update { it.copy(pinError = friendlyMessage(r.message)) }
                        toast(r.message, ToastKind.Fail)
                    }
                }
            }
        }
    }

    private fun startSmsCooldown(seconds: Int) {
        val target = seconds.coerceAtLeast(1)
        if (_state.value.smsCooldownSec >= target && smsCooldownJob?.isActive == true) return
        smsCooldownJob?.cancel()
        smsCooldownJob = viewModelScope.launch {
            for (s in target downTo 1) {
                _state.update { it.copy(smsCooldownSec = s) }
                delay(1_000L)
            }
            _state.update { it.copy(smsCooldownSec = 0) }
        }
    }

    fun openSheet(sheet: SheetContent) = _state.update { it.copy(sheet = sheet) }
    fun closeSheet() = _state.update { it.copy(sheet = null) }

    fun setSentryAuto(on: Boolean) {
        appearanceStore.setSentryAuto(on)
        _state.update { it.copy(vehicle = it.vehicle.copy(sentryAuto = if (on) 1 else 0)) }
        toast(if (on) "锁车后将自动开启哨兵" else "已关闭自动哨兵")
    }

    fun setSentryLv(lv: Int) {
        appearanceStore.setSentryLv(lv)
        _state.update { it.copy(vehicle = it.vehicle.copy(sentryLv = lv)) }
        if (_state.value.vehicle.sentry == 1) {
            dispatch(
                ControlRequest(
                    ControlCmd.SetSentryMode,
                    enrich(
                        ControlCmd.SetSentryMode,
                        mapOf("sts" to "1", "lv" to lv.toString()),
                    ),
                ),
                successToast = "灵敏度${listOf("低", "中", "高")[lv.coerceIn(0, 2)]}",
            )
        }
    }

    fun runScene(scene: Scene) = scenes.run(scene)

    fun dismissReportNote() = tripStore.markReportNoteSeen()

    fun clearTrips() {
        tripStore.clear()
        toast("行程记录已清空")
    }

    fun customScene(id: String): CustomScene? = _state.value.customScenes.firstOrNull { it.id == id }

    fun saveCustomScene(scene: CustomScene) {
        val withId = if (scene.id.isBlank()) scene.copy(id = sceneStore.newId()) else scene
        sceneStore.save(withId)
        toast("已保存「${withId.name}」", ToastKind.Ok)
    }

    fun deleteCustomScene(id: String) {
        sceneStore.delete(id)
        toast("场景已删除")
    }

    fun cancelScene() = scenes.cancel()

    fun refreshNow() = sync.refreshNow()

    /** 打开行程/月报/能量页时补一次新鲜车况，停下的那一趟才能及时收段。 */
    fun freshenTrips() = sync.freshenTrips()

    /**
     * 仅在进入 App 时发一次预唤醒，不放在单条控车前，避免每次操作多两次 RSA 往返。
     */
    private suspend fun preWake() {
        val session = _state.value.session ?: return
        if (!session.iovReady || !session.features.remoteWakeUp) return
        // 进 App 就发这一条，用户不知道它存在。所以更不能让它把控车锁占住——
        // 曾经它在车休眠时攥着锁等满 32 秒回执，表现出来就是"刚打开 App 点什么都没反应"。
        controller.submitSilent(ControlRequest(ControlCmd.RemotePreWake))
    }

    private fun dispatch(request: ControlRequest, successToast: String? = "${request.cmd.label} 已下发") {
        viewModelScope.launch {
            when (
                val r = controller.submit(request, onWaiting = {
                    toast("上一条指令未完成，「${request.cmd.label}」已转为等待执行，完成后自动发出")
                })
            ) {
                is Outcome.Ok -> {
                    sync.applied(request)
                    if (!successToast.isNullOrBlank()) toast(successToast, ToastKind.Ok)
                    // 必须排在 sync.settle() 前面：它一上来就发 UpCarCondition，
                    // 那条要占着 TBox 十几秒，补发的哨兵会被网关顶回「上一个指令还没完成」。
                    followUpLockSentry(request)
                    sync.settle()
                }
                is Outcome.Err -> escalate(request, r)
            }
        }
    }

    /**
     * 控车失败的收口。PIN 和短信不算失败，是服务端要求补一次验证：
     * 得把这条指令挂起来弹框，只 toast 一句「需要控车 PIN」用户没有任何出路。
     */
    private fun escalate(request: ControlRequest, err: Outcome.Err, prefix: String = "") {
        when {
            err.message == CloudControlImpl.PIN_REQUIRED -> {
                Diag.w("ui", "pin required ${request.cmd.cloud} code=${err.code}")
                val wrongPinMsg = if (err.code == CloudControlImpl.PIN_WRONG_CODE) {
                    friendlyMessage(err.cause?.message.orEmpty(), fallback = "控车 PIN 码错误，请重新输入")
                } else {
                    ""
                }
                _state.update {
                    it.copy(
                        pinPending = request.copy(pin = null),
                        pinTitle = "输入 6 位控车 PIN 码",
                        pinSub = "${request.cmd.label} · 请输入官方 App 设置的控车码",
                        authIsSms = false,
                        pinVerifying = false,
                        pinError = wrongPinMsg,
                        pinResetSeq = it.pinResetSeq + 1,
                    )
                }
            }
            err.message == CloudControlImpl.SMS_REQUIRED -> {
                Diag.w("ui", "sms required ${request.cmd.cloud} code=${err.code}")
                val type = if (err.code == "1005") "1" else "0"
                val mobile = _state.value.session?.mobile.orEmpty()
                val phonePart = if (mobile.length == 11) {
                    "已向 ${mobile.take(3)}****${mobile.takeLast(4)} 发送短信，"
                } else {
                    ""
                }
                _state.update {
                    it.copy(
                        pinPending = request,
                        pinTitle = if (type == "1") "新设备短信验证" else "安全短信验证",
                        pinSub = "${phonePart}请输入手机收到的 6 位短信验证码（非控车 PIN 码）",
                        authIsSms = true,
                        smsType = type,
                        pinVerifying = false,
                        pinError = "",
                        pinResetSeq = it.pinResetSeq + 1,
                    )
                }
                requestRiskSms(manual = false)
            }
            else -> toast(prefix + err.message, ToastKind.Fail)
        }
    }

    /**
     * 锁车回执成功后补一条哨兵。**调用点必须在 [VehicleSync.settle] 之前**——
     * 网关一次只认一条在途指令，被 `UpCarCondition` 挡在前面就会回
     * 「上一个指令还没完成」，表现出来就是锁车成功、哨兵自己失败。
     *
     * 光排在 [VehicleSync.settle] 前面还不够：进 App 发的预唤醒、之前一次下拉刷新捅的主动上传
     * 都是「送到就返回」，用户按锁车时车端可能还在跑那一条。所以先等
     * [VehicleController.awaitGatewayIdle]；再被顶回来的话，`submit` 会自己等待重发。
     *
     * 判断「哨兵已经开着」不能看界面上那份：本车上电开走时自己会退出哨兵，
     * App 在后台常拉不到车况，开完车回来界面上还是出发前的「哨兵开」，
     * 于是锁完车这里直接跳过，随后车况一刷新哨兵显示关——看上去像 App 把哨兵关了。
     * 所以先现读一次；读不到就照发，重复开哨兵是无害的。
     */
    private suspend fun followUpLockSentry(request: ControlRequest) {
        if (request.cmd != ControlCmd.LockDoor) return
        if (_state.value.vehicle.sentryAuto != 1) return
        val fresh = sync.fresh(SENTRY_CONFIRM_MS)
        if (fresh?.sentry == 1) {
            Diag.i("ui", "auto sentry skip: already on")
            return
        }
        Diag.i("ui", "auto sentry send fresh=${fresh != null}")
        val v = _state.value.vehicle
        val sentry = ControlRequest(
            ControlCmd.SetSentryMode,
            enrich(
                ControlCmd.SetSentryMode,
                mapOf("sts" to "1", "lv" to v.sentryLv.toString()),
            ),
        )
        controller.awaitGatewayIdle()
        // 留给车端的喘息：锁车走蓝牙时云端根本不知道发生过什么，
        // 走云端时回执已经是 Completed，所以不用等满一条指令的执行时间。
        delay(SENTRY_GAP_MS)
        // 被网关以「上一条未完成」顶回时 submit 自己会等待重发，这里不用再转圈。
        when (val r = controller.submit(sentry)) {
            is Outcome.Ok -> {
                sync.applied(sentry)
                toast("锁车回执成功，哨兵已自动开启", ToastKind.Ok)
            }
            is Outcome.Err -> {
                // 报错要说清是哪一步挂了：锁车明明成功了，
                // 光一句「车辆拒绝」会以为车没锁上。
                escalate(sentry, r, prefix = "自动开哨兵失败：")
            }
        }
    }

    private fun enrich(cmd: ControlCmd, args: Map<String, String>): Map<String, String> {
        val v = _state.value.vehicle
        val out = args.toMutableMap()
        when (cmd) {
            ControlCmd.OpenAir -> return v.openAirArgs(out)
            ControlCmd.SteeringWheelHeating -> {
                if (out["steeringWheelHeating"].isNullOrBlank()) {
                    out["steeringWheelHeating"] = if (v.wheelHeat == 1) "1" else "0"
                }
            }
            // 座椅控制每次只下发被修改的那一侧，避免连带覆盖另一侧档位。
            ControlCmd.SeatHeating, ControlCmd.SeatVentilation -> {
                if (out["lfSeatStatus"].isNullOrBlank() && out["lf"] != null) out["lfSeatStatus"] = out["lf"].orEmpty()
                if (out["rfSeatStatus"].isNullOrBlank() && out["rf"] != null) out["rfSeatStatus"] = out["rf"].orEmpty()
                out.remove("lf")
                out.remove("rf")
            }
            ControlCmd.SetSentryMode -> {
                val sts = out["sts"] ?: out["sendSentryModeSwitchSts"] ?: if (v.sentry == 1) "0" else "1"
                val lv = out["lv"] ?: out["sendSentryModeSensitivity"] ?: v.sentryLv.toString()
                out["sendSentryModeSwitchSts"] = sts
                out["sendSentryModeSensitivity"] = lv
                out.remove("sts")
                out.remove("lv")
            }
            else -> Unit
        }
        return out
    }

    private fun startPoll() {
        poll?.cancel()
        poll = viewModelScope.launch {
            if (!sampledApis) {
                sampledApis = true
                runCatching { auth.recordReferenceApis() }
            }
            // 积分要等资料补齐 memberId、签到加完分再拉。
            launch {
                runCatching { auth.syncProfile() }
                runCatching { signIn.ensureToday() }
                runCatching { points.refresh() }
            }
            warmUp()
            launch { ensureDigitalKeySilent() }
            launch { preWake() }
            sync.pollLoop()
        }
    }

    /**
     * 冷启动第一次连云端十有八九是撞上网络还没就绪：刚亮屏、Wi-Fi 正在切、飞行模式刚关。
     * 这种失败过几秒自己就好了，弹一句「请稍后重试」纯属白吓用户一跳，
     * 所以这几轮退避重试一声不吭。真断网也不用兜底喊话——
     * 后面 30 秒一次的轮询照常报，那时候才是"确实连不上"。
     */
    private suspend fun warmUp() {
        var wait = WARMUP_BACKOFF_MS
        repeat(WARMUP_TRIES) { i ->
            val last = i == WARMUP_TRIES - 1
            // 绑定失败不一定是网络问题，最后一次得说一声：carId 为空时 [pull] 直接跳过，
            // 不出声用户就只能对着一张空首页猜。
            ensureBound(quiet = !last)
            if (sync.pull(quiet = true)) return
            if (!last) {
                delay(wait)
                wait *= 2
            }
        }
    }

    private suspend fun ensureDigitalKeySilent() {
        if (_state.value.session?.carId.isNullOrBlank()) return
        when (controller.downloadBleKey()) {
            is Outcome.Ok -> Unit
            is Outcome.Err -> Unit
        }
    }

    private suspend fun ensureBound(quiet: Boolean = false) {
        val session = _state.value.session ?: return
        // 只看 IOV 身份齐不齐。之前用「userId 里有没有 `-`」猜，本车 IOV id 恰好没横杠，判断永远为假。
        if (session.carId.isNotBlank() && session.iovUserId.isNotBlank()) return
        when (val r = auth.completeBinding()) {
            is Outcome.Ok -> Unit
            is Outcome.Err -> if (!quiet) toast(r.message, ToastKind.Fail)
        }
    }

    companion object {
        /** 锁车与补发哨兵之间的间隔，见 [followUpLockSentry]。 */
        private const val SENTRY_GAP_MS = 760L

        /** 锁车后确认哨兵现状最多等多久。后面本来就要等网关空闲，可以宽一点。 */
        private const val SENTRY_CONFIRM_MS = 4_000L

        /** 锁钮现读车况最多等多久。按钮在转圈，太久就照原样发。 */
        private const val LOCK_CONFIRM_MS = 2_500L

        /** 冷启动静默重试几次，见 [warmUp]。够覆盖开屏那阵子网络还没上来。 */
        private const val WARMUP_TRIES = 4

        /** 首次重试的间隔，之后翻倍：2s、4s、8s。 */
        private const val WARMUP_BACKOFF_MS = 2_000L

        /** GATT 掉线后等多久还没连上，就按走远自动锁来显示。短于监督超时，避开中距离假掉线。 */
        private const val WALK_AWAY_LOCK_MS = 5_000L

        /** 风控短信发送冷却时间（60 秒）。 */
        private const val SMS_COOLDOWN_MS = 60_000L

        /** 服务端返回 40003 限频时的回退冷却秒数。 */
        private const val SMS_RATE_LIMIT_COOLDOWN_SEC = 30

        /** 自动检查失败后的最小重试间隔，避免刚失败就重复请求。 */
        private const val AUTO_UPDATE_RETRY_GAP_MS = 60_000L
    }
}
