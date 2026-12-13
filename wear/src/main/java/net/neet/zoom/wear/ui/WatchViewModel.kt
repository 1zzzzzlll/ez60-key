package net.neet.zoom.wear.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.friendlyMessage
import net.neet.zoom.core.control.CloudControlImpl
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlHold
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.core.model.applyControl
import net.neet.zoom.core.model.mergeHeld
import net.neet.zoom.core.model.openAirArgs
import net.neet.zoom.core.model.pin
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.core.wearsync.SyncedAccent
import net.neet.zoom.core.wearsync.SyncedAccentSource
import net.neet.zoom.wear.control.WatchClock
import net.neet.zoom.wear.control.WatchControl
import net.neet.zoom.wear.control.AutomationEvent
import net.neet.zoom.wear.data.AccentChoice
import net.neet.zoom.wear.data.CarTitleStore
import net.neet.zoom.wear.data.StatusStore
import net.neet.zoom.wear.data.ThemeStore
import net.neet.zoom.wear.data.resolveWatchAccent
import net.neet.zoom.wear.tile.CarTileAction
import net.neet.zoom.wear.update.InstallEvent
import net.neet.zoom.wear.update.WatchRelease
import net.neet.zoom.wear.update.WatchUpdater

@HiltViewModel
class WatchViewModel @Inject constructor(
    private val control: WatchControl,
    private val cache: StatusStore,
    private val clock: WatchClock,
    private val themeStore: ThemeStore,
    private val syncedAccent: SyncedAccentSource,
    private val updater: WatchUpdater,
    private val carTitles: CarTitleStore,
) : ViewModel() {
    private val _state = MutableStateFlow(WatchUiState())
    val state: StateFlow<WatchUiState> = _state.asStateFlow()
    val theme: StateFlow<ThemeMode> = themeStore.theme
    val customCarTitle: StateFlow<String> = carTitles.title
    val updateUnavailableMessage: String? get() = updater.unavailableMessage

    val accent: StateFlow<SyncedAccent> = combine(themeStore.accentChoice, syncedAccent.accent, ::resolveWatchAccent)
        .stateIn(viewModelScope, SharingStarted.Eagerly, resolveWatchAccent(themeStore.accentChoice.value, syncedAccent.accent.value))

    private var foreground = false
    private var startJob: Job? = null
    private var probeJob: Job? = null
    private var updateJob: Job? = null
    private var tileActionJob: Job? = null
    private var hold: ControlHold? = null
    private var trunkHold: TrunkHold? = null
    private var tempJob: Job? = null
    private var smsJob: Job? = null
    private var lastSmsSentAt = 0L
    private var lastProbeEndAt = 0L
    private var userLogout = false
    private var tempSending = 0
    private var lastRefreshError = ""
    private var refreshFailed = false

    init {
        // 未登录时启动，上一个账号留下的车况缓存不能显示给下一个账号。
        if (control.session.value == null) cache.clear()
        cache.read()?.let { (vehicle, at) ->
            _state.update {
                it.copy(
                    vehicle = vehicle,
                    statusAt = at,
                    statusStale = isStatusOld(at, clock.now()),
                    airTempDraft = vehicle.resolvedAirTemp(),
                )
            }
        }
        viewModelScope.launch {
            launch { control.session.collect { applySession(it) } }
            launch { control.hud.collect { applyHud(it) } }
            launch { control.automation.collect { mode -> _state.update { it.copy(automation = mode) } } }
            launch {
                control.automationEvents.collect { event ->
                    if (_state.value.session == null) return@collect
                    when (event) {
                        is AutomationEvent.Applied -> applied(event.request)
                        is AutomationEvent.SentryFailed -> _state.update {
                            it.copy(notice = "车辆已锁，自动开哨兵失败：${friendlyMessage(event.reason)}")
                        }
                    }
                }
            }
            launch { themeStore.theme.collect { mode -> _state.update { it.copy(theme = mode) } } }
            launch { themeStore.accentChoice.collect { mode -> _state.update { it.copy(accentChoice = mode) } } }
            launch {
                updater.events.collect { event ->
                    _state.update {
                        it.copy(
                            update = when (event) {
                                // 用户在确认框里点了取消：安装包留着，再点一次安装不必重新下载。
                                InstallEvent.Cancelled -> it.update.copy(installing = false, message = "已取消更新", failed = false)
                                InstallEvent.ConfirmPending -> it.update.copy(installing = false, message = "请点安装更新继续", failed = false)
                                is InstallEvent.Failed -> it.update.copy(
                                    installing = false,
                                    readyApkPath = "",
                                    message = event.message,
                                    failed = true,
                                )
                            },
                        )
                    }
                }
            }
            launch {
                combine(control.bleState, control.bleKeyReady, control.bleRkeReady) { ble, key, rke ->
                    Triple(ble, key, rke)
                }.collect { (ble, key, rke) ->
                    val channel = channelOf(key, ble, rke, control.isBluetoothEnabled())
                    _state.update { it.copy(channel = channel) }
                }
            }
        }
    }

    fun onStart() {
        updater.setForeground(true)
        foreground = true
        control.onForeground(true)
        if (_state.value.session != null) enterForeground()
        // 回到应用时系统的确认框已经不在最前面，还显示着“正在安装”就是用户没有回应它。
        // 安装包留着，再点一次安装会重新弹出确认框。这里不能自动重弹：用户刚确认、安装还在进行时也会走到这里。
        if (_state.value.update.installing) {
            _state.update {
                it.copy(update = it.update.copy(installing = false, message = "安装未完成，请点安装更新", failed = false))
            }
        }
        resumeInstall()
    }

    fun onStop() {
        updater.setForeground(false)
        foreground = false
        control.onForeground(false)
        startJob?.cancel()
        probeJob?.cancel()
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
        if (probeJob?.isActive != true) viewModelScope.launch { startProbe() }
    }

    fun setMobile(input: String) {
        if (input.length <= 11 && input.all(Char::isDigit)) {
            _state.update { it.copy(mobileInput = input, smsSent = false) }
        }
    }

    fun requestLoginSms() {
        val mobile = _state.value.mobileInput
        if (mobile.length != 11) {
            _state.update { it.copy(notice = "请输入 11 位手机号") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = "正在发送验证码…", notice = "") }
            when (val out = control.requestLoginSms(mobile)) {
                is Outcome.Ok -> _state.update { it.copy(busy = "", smsSent = true) }
                is Outcome.Err -> _state.update { it.copy(busy = "", notice = friendlyMessage(out.message)) }
            }
        }
    }

    fun login(code: String) {
        val mobile = _state.value.mobileInput
        if (code.length != 6) return
        viewModelScope.launch {
            _state.update { it.copy(busy = "正在登录…", notice = "") }
            when (val out = control.login(mobile, code)) {
                // 登录态存在 SessionStore 里，applySession 收到后会接着寻找车辆。
                is Outcome.Ok -> _state.update { it.copy(busy = "") }
                is Outcome.Err -> _state.update { it.copy(busy = "", notice = friendlyMessage(out.message)) }
            }
        }
    }

    fun logout() {
        userLogout = true
        cache.clear()
        viewModelScope.launch { control.logout() }
    }

    fun retryKey() {
        viewModelScope.launch {
            _state.update { it.copy(keyError = "") }
            when (val key = control.ensureKey()) {
                is Outcome.Ok -> startProbe()
                is Outcome.Err -> _state.update { it.copy(keyError = key.message) }
            }
        }
    }

    fun onBluetoothPermissionsChanged(granted: Boolean) {
        if (granted && foreground && _state.value.session != null) enterForeground()
    }

    fun setSentryOnLock(enabled: Boolean) = control.setSentryOnLock(enabled)

    fun openSettings() {
        _state.update { it.copy(settingsOpen = true) }
        if (updateUnavailableMessage == null && isAutoCheckDue(clock.now(), updater.lastCheckAt())) {
            runCheck(automatic = true)
        }
    }

    fun now(): Long = clock.now()

    fun saveCarTitle(title: String) = carTitles.save(title.lineSequence().joinToString(" ").trim())

    fun closeSettings() = _state.update { it.copy(settingsOpen = false) }

    fun checkUpdate() = runCheck(automatic = false)

    fun installUpdate() {
        // 已经打开过系统的授权页时不再响应，否则连点会打开两个设置页。
        if (updateUnavailableMessage != null || updateBusy() || _state.value.update.awaitingPermission) return
        // 先标记再弹：确认框弹不出来时更新器会同步发来「请稍后再点」，之后的标记不能盖住它。
        beginInstalling()
        if (updater.launchPendingConfirm()) return
        _state.update { it.copy(update = it.update.copy(installing = false)) }
        if (!updater.canInstall()) {
            _state.update { it.copy(update = it.update.copy(awaitingPermission = true, message = "", failed = false)) }
            if (!updater.openInstallPermissionSettings()) {
                // 页面打不开时「等待授权」的标记不会有人清除，之后每次点击都会被忽略。
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            awaitingPermission = false,
                            message = "无法打开系统设置页，请手动允许安装未知应用",
                            failed = true,
                        ),
                    )
                }
            }
            return
        }
        startInstall()
    }

    private fun updateBusy(): Boolean {
        val update = _state.value.update
        return update.checking || update.downloading || update.installing
    }

    private fun runCheck(automatic: Boolean) {
        if (updateUnavailableMessage != null || updateBusy()) return
        _state.update {
            it.copy(
                update = it.update.copy(
                    checking = true,
                    message = if (automatic) it.update.message else "",
                    failed = if (automatic) it.update.failed else false,
                ),
            )
        }
        updateJob = viewModelScope.launch {
            when (val out = updater.check()) {
                is Outcome.Ok -> {
                    applyRelease(out.value)
                    if (automatic) updater.markChecked(clock.now())
                }
                // 自动检查失败时不打扰用户，也不记时间，下次打开设置页再试。
                is Outcome.Err -> _state.update {
                    it.copy(
                        update = it.update.copy(
                            checking = false,
                            message = if (automatic) it.update.message else "暂时无法检查更新",
                            failed = if (automatic) it.update.failed else true,
                        ),
                    )
                }
            }
            if (!automatic) updater.markChecked(clock.now())
        }
    }

    private fun applyRelease(release: WatchRelease?) {
        // 已经下载好的安装包只属于查到它的那个版本，换了版本就不能再装，旧版本留下的确认框也要作废。
        val sameApk = release != null && release.apkName == _state.value.update.release?.apkName
        if (!sameApk) updater.clearPendingConfirm()
        _state.update {
            it.copy(
                update = it.update.copy(
                    checking = false,
                    release = release,
                    readyApkPath = if (sameApk) it.update.readyApkPath else "",
                    message = if (release == null) "已是最新版本" else "",
                    failed = false,
                ),
            )
        }
    }

    private fun startInstall() {
        val current = _state.value.update
        val release = current.release ?: return
        updateJob = viewModelScope.launch {
            // 缓存目录可能被系统清掉，安装包不在了就重新下载。
            val file = current.readyApkPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                ?: downloadUpdate(release)
                ?: return@launch
            beginInstalling()
            when (val out = updater.install(file)) {
                // 之后由系统弹确认框，结果通过 events 回来。
                is Outcome.Ok -> Unit
                is Outcome.Err -> _state.update {
                    it.copy(update = it.update.copy(installing = false, message = out.message, failed = true))
                }
            }
        }
    }

    private suspend fun downloadUpdate(release: WatchRelease): File? {
        // 重新下载说明原来的安装包已经不能用了，界面上不能同时留着「安装更新」按钮。
        _state.update {
            it.copy(
                update = it.update.copy(downloading = true, progress = 0, readyApkPath = "", message = "", failed = false),
            )
        }
        val out = updater.download(release) { percent ->
            _state.update { if (it.update.progress == percent) it else it.copy(update = it.update.copy(progress = percent)) }
        }
        return when (out) {
            is Outcome.Ok -> {
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            progress = 100,
                            readyApkPath = out.value.absolutePath,
                        ),
                    )
                }
                out.value
            }
            is Outcome.Err -> {
                _state.update {
                    it.copy(
                        update = it.update.copy(downloading = false, progress = 0, message = out.message, failed = true),
                    )
                }
                null
            }
        }
    }

    private fun beginInstalling() {
        _state.update { it.copy(update = it.update.copy(installing = true, message = "", failed = false)) }
    }

    // 用户从系统的“安装未知应用”页面回来后接着安装；没有打开开关就说明原因。
    private fun resumeInstall() {
        if (!_state.value.update.awaitingPermission) return
        _state.update { it.copy(update = it.update.copy(awaitingPermission = false)) }
        if (updater.canInstall()) {
            installUpdate()
        } else {
            _state.update {
                it.copy(update = it.update.copy(message = "需要允许安装未知应用后才能更新", failed = true))
            }
        }
    }

    fun cycleTheme() {
        val next = ThemeMode.entries[(theme.value.ordinal + 1) % ThemeMode.entries.size]
        themeStore.set(next)
    }

    fun chooseAccent(choice: AccentChoice) = themeStore.chooseAccent(choice)

    fun openAccentPicker() = _state.update { it.copy(accentPickerOpen = true) }

    fun closeAccentPicker() = _state.update { it.copy(accentPickerOpen = false) }

    // 主题色选择页从设置页进入，两页同时处于打开状态，返回时先关上面那一页。
    fun onBack() {
        when {
            _state.value.accentPickerOpen -> closeAccentPicker()
            _state.value.settingsOpen -> closeSettings()
        }
    }

    fun onTap(request: ControlRequest, bleOnly: Boolean = false) {
        if (_state.value.auth != null || _state.value.busy.isNotBlank()) return
        // 另一条指令开始时，尚未下发的调温作废，否则它会在关空调之后又把空调打开；已经发出的调温照常执行。
        if (tempSending == 0) tempJob?.cancel()
        viewModelScope.launch { run(request, bleOnly) }
    }

    internal fun onTileAction(action: CarTileAction) {
        val session = control.session.value ?: return
        applySession(session)
        val state = _state.value
        if (state.auth != null || state.busy.isNotBlank() || state.hud.running || tileActionJob?.isActive == true) return
        _state.update {
            it.copy(settingsOpen = false, accentPickerOpen = false, tilePage = action.page, notice = "")
        }
        if (session.carId.isBlank()) {
            _state.update { it.copy(notice = "登录并绑定车辆后即可使用快捷控车") }
            return
        }
        if (tempSending == 0) tempJob?.cancel()
        tileActionJob = viewModelScope.launch {
            if (action.needsStatus && statusNeedsRefresh()) refresh()
            if (control.session.value?.carId != session.carId) return@launch
            if (action.needsStatus && statusNeedsRefresh()) {
                _state.update { it.copy(notice = "暂时无法获取车况，请刷新后再试") }
                return@launch
            }
            val current = _state.value
            val request = when (action) {
                CarTileAction.Door -> lockRequest(current.vehicle.doorsLocked)
                CarTileAction.Unlock -> ControlRequest(ControlCmd.UnLockDoor)
                CarTileAction.Lock -> ControlRequest(ControlCmd.LockDoor)
                CarTileAction.Climate -> if (current.vehicle.airOn) ControlRequest(ControlCmd.CloseAir)
                    else openAirRequest(current.airTempDraft)
                CarTileAction.Cooler, CarTileAction.Warmer -> {
                    val delta = if (action == CarTileAction.Warmer) 1 else -1
                    val temp = (current.airTempDraft + delta).coerceIn(TEMP_MIN, TEMP_MAX)
                    if (temp == current.airTempDraft) null else openAirRequest(temp)
                }
                CarTileAction.Find -> ControlRequest(ControlCmd.RemoteSearchCar)
                CarTileAction.Trunk -> when {
                    current.vehicle.trunkOpen -> ControlRequest(ControlCmd.CloseTrunk)
                    current.channel == ChannelStatus.Ble -> ControlRequest(ControlCmd.OpenTrunk)
                    else -> {
                        trunkHoldHint()
                        null
                    }
                }
                CarTileAction.Sentry -> sentryRequest(current.vehicle)
            }
            if (request != null) run(request, bleOnly = request.cmd == ControlCmd.OpenTrunk)
        }
    }

    internal fun onTilePageShown() = _state.update { it.copy(tilePage = null) }

    private fun statusNeedsRefresh(): Boolean =
        _state.value.let { it.statusAt <= 0L || it.statusStale || isStatusOld(it.statusAt, clock.now()) }

    fun openTrunk() = onTap(ControlRequest(ControlCmd.OpenTrunk))

    fun trunkTap() {
        if (_state.value.channel == ChannelStatus.Ble) {
            onTap(ControlRequest(ControlCmd.OpenTrunk), bleOnly = true)
        } else trunkHoldHint()
    }

    fun trunkHoldHint() = _state.update { it.copy(notice = "开尾门请长按确认") }

    fun toggleLock() = onTap(lockRequest(_state.value.vehicle.doorsLocked))

    private fun lockRequest(locked: Boolean) = ControlRequest(if (locked) ControlCmd.UnLockDoor else ControlCmd.LockDoor)

    fun toggleTrunk() {
        if (_state.value.vehicle.trunkOpen) {
            onTap(ControlRequest(ControlCmd.CloseTrunk))
        } else {
            trunkTap()
        }
    }

    fun openAir() = onTap(openAirRequest(_state.value.airTempDraft))

    fun toggleSentry() = onTap(sentryRequest(_state.value.vehicle))

    private fun sentryRequest(vehicle: VehicleSnapshot): ControlRequest =
        ControlRequest(
            ControlCmd.SetSentryMode,
            mapOf(
                "sendSentryModeSwitchSts" to if (vehicle.sentry != 1) "1" else "0",
                "sendSentryModeSensitivity" to vehicle.sentryLv.coerceIn(0, 2).toString(),
            ),
        )

    fun bumpTemp(delta: Int) {
        val next = (_state.value.airTempDraft + delta).coerceIn(TEMP_MIN, TEMP_MAX)
        if (next == _state.value.airTempDraft) return
        _state.update { it.copy(airTempDraft = next) }
        if (tempSending == 0) tempJob?.cancel()
        tempJob = viewModelScope.launch {
            delay(TEMP_DEBOUNCE_MS)
            tempSending += 1
            try {
                run(openAirRequest(next))
            } finally {
                tempSending -= 1
            }
        }
    }

    fun confirmPin(code: String) {
        val prompt = _state.value.auth as? AuthPrompt.Pin ?: return
        if (code.length != 6 || code.any { it !in '0'..'9' }) return
        viewModelScope.launch {
            _state.update { it.copy(auth = null) }
            val sent = prompt.request.copy(pin = code)
            // 服务端接着要求短信验证时，验证后的重发还要带着 PIN。
            resend(sent)
        }
    }

    fun confirmSms(code: String) {
        val prompt = _state.value.auth as? AuthPrompt.Sms ?: return
        if (code.length != 6 || prompt.verifying) return
        _state.update { it.copy(auth = prompt.copy(verifying = true)) }
        viewModelScope.launch {
            when (val out = control.verifyRiskSms(code, prompt.type)) {
                is Outcome.Ok -> {
                    // 验证期间用户可能已经取消，这时不再下发指令。
                    if ((_state.value.auth as? AuthPrompt.Sms)?.verifying != true) return@launch
                    _state.update { it.copy(auth = null) }
                    resend(prompt.request)
                }
                is Outcome.Err -> {
                    if ((_state.value.auth as? AuthPrompt.Sms)?.verifying != true) return@launch
                    _state.update { it.copy(auth = prompt.copy(error = friendlyMessage(out.message))) }
                }
            }
        }
    }

    fun cancelAuth() = _state.update { it.copy(auth = null) }

    fun resendSms() = sendRiskSms()

    private suspend fun run(request: ControlRequest, bleOnly: Boolean = false) {
        _state.update { it.copy(notice = "") }
        // 正在寻找车辆时先等这一轮结束：人在车边就能走蓝牙，免输 PIN。空调没有蓝牙通道，不用等。
        if (request.cmd.ble != null) {
            val scan = probeJob?.takeIf { it.isActive } ?: scanIfIdle()
            withTimeoutOrNull(PROBE_WAIT_MS) { scan?.join() }
        }
        resend(request, bleOnly)
    }

    /**
     * 应用先打开、人后走到车边时，之前那一轮寻找已经结束，这里再找一次。
     * 离车较远时每次点击都要白等一轮扫描，所以两次寻找之间至少间隔 [RESCAN_GAP_MS]。
     */
    private fun scanIfIdle(): Job? {
        // 没有钥匙时寻找会先去下载钥匙，这一步由进入前台负责，这里不等它。
        if (!control.bleKeyReady.value) return null
        if (control.bleState.value != BleLinkState.Idle) return null
        if (clock.now() - lastProbeEndAt < RESCAN_GAP_MS) return null
        val job = viewModelScope.launch { control.probe() }
        track(job)
        return job
    }

    private suspend fun resend(request: ControlRequest, bleOnly: Boolean = false) {
        when (val out = control.submit(request, bleOnly)) {
            is Outcome.Ok -> {
                applied(request)
                if (request.cmd == ControlCmd.LockDoor) control.afterLock(_state.value.vehicle.sentryLv)
            }
            is Outcome.Err -> if (bleOnly) trunkHoldHint() else escalate(request, out)
        }
    }

    private fun openAirRequest(temp: Int): ControlRequest =
        ControlRequest(ControlCmd.OpenAir, _state.value.vehicle.openAirArgs(mapOf("temperature" to temp.toString())))

    private fun applied(request: ControlRequest) {
        val now = clock.now()
        val next = _state.value.vehicle.applyControl(request)
        hold = hold.pin(request, next, now)
        if (request.cmd == ControlCmd.OpenTrunk) {
            trunkHold = TrunkHold(open = true, until = now + TRUNK_HOLD_MS)
        }
        if (request.cmd == ControlCmd.CloseTrunk) {
            trunkHold = TrunkHold(open = false, until = now + TRUNK_HOLD_MS)
        }
        _state.update {
            it.copy(
                vehicle = next,
                notice = "",
                airTempDraft = if (request.cmd == ControlCmd.OpenAir && tempJob?.isActive != true) next.resolvedAirTemp()
                    else it.airTempDraft,
            )
        }
        // 沿用最后一次车况的时间戳，已确认的操作可以立即更新卡片，又不会让旧车况变“新”。
        val statusAt = _state.value.statusAt
        if (statusAt > 0L && request.cmd in cachedCommands) cache.write(next, statusAt)
    }

    private fun escalate(request: ControlRequest, err: Outcome.Err) {
        when (err.message) {
            CloudControlImpl.PIN_REQUIRED -> {
                val wrong = if (err.code == CloudControlImpl.PIN_WRONG_CODE) {
                    friendlyMessage(err.cause?.message.orEmpty(), fallback = "控车 PIN 码错误，请重新输入")
                } else {
                    ""
                }
                _state.update { it.copy(auth = AuthPrompt.Pin(request.copy(pin = null), wrong)) }
            }
            CloudControlImpl.SMS_REQUIRED -> {
                val type = if (err.code == "1005") "1" else "0"
                _state.update { it.copy(auth = AuthPrompt.Sms(request, type)) }
                sendRiskSms()
            }
            else -> _state.update { it.copy(notice = climateOfflineHint(request.cmd, friendlyMessage(err.message))) }
        }
    }

    private fun sendRiskSms() {
        val remainSec = ((SMS_COOLDOWN_MS - (clock.now() - lastSmsSentAt)) / 1_000L).toInt()
        if (lastSmsSentAt > 0L && remainSec > 0) {
            startSmsCooldown(remainSec)
            return
        }
        viewModelScope.launch {
            when (val out = control.sendRiskSms()) {
                is Outcome.Ok -> {
                    lastSmsSentAt = clock.now()
                    startSmsCooldown((SMS_COOLDOWN_MS / 1_000L).toInt())
                }
                is Outcome.Err -> {
                    val prompt = _state.value.auth as? AuthPrompt.Sms ?: return@launch
                    _state.update { it.copy(auth = prompt.copy(error = friendlyMessage(out.message))) }
                }
            }
        }
    }

    private fun startSmsCooldown(seconds: Int) {
        smsJob?.cancel()
        smsJob = viewModelScope.launch {
            for (left in seconds.coerceAtLeast(1) downTo 1) {
                _state.update { it.copy(smsCooldown = left) }
                delay(1_000L)
            }
            _state.update { it.copy(smsCooldown = 0) }
        }
    }

    private fun applyHud(hud: HudState) {
        if (hud.failed && hud.subtitle.isNotBlank()) {
            _state.update { it.copy(notice = hud.subtitle) }
        }
        _state.update { it.copy(hud = hud) }
    }

    private fun applySession(session: Session?) {
        val before = _state.value.session
        if (session == before) return
        if (session == null) {
            startJob?.cancel()
            probeJob?.cancel()
            tileActionJob?.cancel()
            // 更新状态会整个重建，还在进行的检查或下载要一起停掉，否则它结束后会把结果写进新的状态里。
            updateJob?.cancel()
            hold = null
            trunkHold = null
            // 没有登录态时，缓存不能留给下一个登录的账号。
            cache.clear()
            // 自己退出登录不提示；会话被服务端判定失效时说明原因。
            val notice = if (userLogout || before == null) "" else "登录已失效，请重新登录"
            userLogout = false
            _state.value = WatchUiState(notice = notice, theme = themeStore.theme.value, accentChoice = themeStore.accentChoice.value)
            return
        }
        // 启动时登录态第一次到达之前没有旧会话，这时保留已经读出的缓存车况。
        val carChanged = before != null && session.carId != before.carId
        if (carChanged) {
            tileActionJob?.cancel()
            hold = null
            trunkHold = null
            cache.clear()
        }
        control.syncKey()
        if (carChanged) {
            // 换车后更新状态会整个重建，还在进行的检查或下载要一起停掉。
            updateJob?.cancel()
            _state.value = WatchUiState(
                session = session, theme = themeStore.theme.value, accentChoice = themeStore.accentChoice.value,
                automation = control.automation.value,
            )
        } else {
            _state.update { it.copy(session = session) }
        }
        // 钥匙下载失败时蓝牙的状态流不会变化，通道状态要在这里重算一次。
        _state.update {
            it.copy(
                channel = channelOf(
                    keyReady = control.bleKeyReady.value,
                    ble = control.bleState.value,
                    rkeReady = control.bleRkeReady.value,
                    bluetoothEnabled = control.isBluetoothEnabled(),
                ),
            )
        }
        // 票据刷新也会走到这里。只有刚登录、换了车，或者登录后车辆标识才补齐（这时才能下载钥匙）才重新寻找车辆。
        val keyBecameReady = session.iovReady && before?.iovReady != true && !control.bleKeyReady.value
        if (foreground && (before?.loggedIn != true || carChanged || keyBecameReady)) enterForeground()
    }

    private fun enterForeground() {
        startJob?.cancel()
        startJob = viewModelScope.launch {
            launch { refresh() }
            if (control.bleKeyReady.value) {
                startProbe()
            } else {
                when (val key = control.ensureKey()) {
                    is Outcome.Ok -> {
                        _state.update { it.copy(keyError = "") }
                        startProbe()
                    }
                    is Outcome.Err -> _state.update { it.copy(keyError = key.message) }
                }
            }
        }
    }

    private suspend fun CoroutineScope.startProbe() {
        val job = launch { control.probe() }
        track(job)
        job.join()
    }

    private fun track(job: Job) {
        probeJob = job
        job.invokeOnCompletion {
            lastProbeEndAt = clock.now()
            if (probeJob === job) probeJob = null
        }
    }

    private suspend fun refresh() {
        val out = control.refreshStatus()
        if (out is Outcome.Ok) {
            applyRemote(out.value, clock.now())
            // 之前因刷新失败留下的提示，在刷新成功后撤掉。
            if (lastRefreshError.isNotBlank() && _state.value.notice == lastRefreshError) {
                _state.update { it.copy(notice = "") }
            }
            lastRefreshError = ""
            refreshFailed = false
        } else if (out is Outcome.Err) {
            if (_state.value.statusAt == 0L) {
                lastRefreshError = friendlyMessage(out.message)
                _state.update { it.copy(notice = lastRefreshError) }
            }
            // 屏幕上还是更早取到的车况，这次刷新没有换成新的。
            refreshFailed = _state.value.statusAt > 0L
        }
        _state.update { it.copy(statusStale = refreshFailed || isStatusOld(it.statusAt, clock.now())) }
    }

    private fun applyRemote(remote: VehicleSnapshot, now: Long) {
        // 退出登录之后才返回的车况不能再用，也不能把清掉的缓存写回来。
        if (_state.value.session == null) return
        val prev = _state.value.vehicle
        val merged = mergeHeld(prev, remote, hold, now)
        hold = merged.hold
        val kept = merged.vehicle.keepTrunk(prev, trunkHold, now)
        _state.update {
            it.copy(
                vehicle = kept,
                statusAt = now,
                statusStale = false,
                airTempDraft = if (tempJob?.isActive == true) it.airTempDraft else kept.resolvedAirTemp(),
            )
        }
        cache.write(kept, now)
    }

    private companion object {
        val cachedCommands = setOf(ControlCmd.LockDoor, ControlCmd.UnLockDoor, ControlCmd.OpenAir, ControlCmd.CloseAir)
        const val PROBE_WAIT_MS = 5_000L
        const val RESCAN_GAP_MS = 10_000L
        const val TRUNK_HOLD_MS = 30_000L
        const val TEMP_DEBOUNCE_MS = 700L
        const val TEMP_MIN = 18
        const val TEMP_MAX = 32
        const val SMS_COOLDOWN_MS = 60_000L
    }
}

private val airCommands = setOf(ControlCmd.OpenAir, ControlCmd.CloseAir)

/**
 * 空调只有云端通道。手表联网默认经手机蓝牙转发，手机蓝牙关掉时空调就用不了，
 * 而锁车这类蓝牙指令照常——失败原因要说到这一层，别让人以为是空调坏了。
 */
internal fun climateOfflineHint(cmd: ControlCmd, text: String): String =
    if (cmd in airCommands && text.contains("暂时连不上")) {
        "空调只能走云端，手表当前没有网络：打开手机蓝牙或连上 Wi-Fi 后重试"
    } else {
        text
    }
