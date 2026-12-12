package net.neet.zoom.wear.control

import android.bluetooth.BluetoothManager
import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleKeyStore
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.wear.data.WatchControlPrefs
import net.neet.zoom.wear.data.controlProfile
import net.neet.zoom.wear.ui.hasWatchBluetoothPermissions

@Singleton
class DefaultWatchControl @Inject constructor(
    private val controller: VehicleController,
    private val vehicles: VehicleRepository,
    private val auth: AuthRepository,
    private val sessions: SessionStore,
    private val keys: BleKeyStore,
    private val prefs: WatchControlPrefs,
    @ApplicationContext private val context: Context,
) : WatchControl {
    override val session: StateFlow<Session?> = sessions.session
    override val hud: StateFlow<HudState> = controller.hud
    override val bleState: StateFlow<BleLinkState> = controller.bleState
    override val bleKeyReady: StateFlow<Boolean> = controller.bleKeyReady
    override val bleRkeReady: StateFlow<Boolean> = controller.bleRkeReady
    override val automation = prefs.automation
    override val automationEvents = MutableSharedFlow<AutomationEvent>(extraBufferCapacity = 8)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manual = Mutex()
    private var foreground = false
    @Volatile private var lastManualLockAt = 0L
    private var doorChanged = 0L

    init {
        controller.setBleForeground(false)
        scope.launch {
            session.collect {
                prefs.select(it?.controlProfile())
                controller.syncBleKey()
                updateProximityService()
            }
        }
    }

    override fun onForeground(foreground: Boolean) {
        this.foreground = foreground
        controller.setBleForeground(foreground)
        if (foreground) updateProximityService()
    }

    override fun onBluetoothPermissionsChanged() = updateProximityService()

    override fun setProximity(enabled: Boolean) {
        val profile = session.value?.controlProfile() ?: return
        prefs.saveProximity(profile, enabled)
        updateProximityService()
    }

    override fun setSentryOnLock(enabled: Boolean) {
        val profile = session.value?.controlProfile() ?: return
        prefs.saveSentryOnLock(profile, enabled)
    }

    private fun updateProximityService() {
        val intent = ProximityService.intent(context)
        if (!automation.value.proximity || !hasWatchBluetoothPermissions(context)) {
            context.stopService(intent)
        } else if (foreground) {
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { Diag.w("wear-proximity", "start failed ${it.javaClass.simpleName}") }
        }
    }

    override fun syncKey() = controller.syncBleKey()

    override suspend fun ensureKey(): Outcome<String> = controller.downloadBleKey()

    override suspend fun probe() {
        controller.probeBle(urgent = true, force = true)
    }

    override fun isBluetoothEnabled(): Boolean = try {
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)
            ?.adapter?.isEnabled == true
    } catch (_: SecurityException) {
        false
    }

    override suspend fun submit(request: ControlRequest, bleOnly: Boolean): Outcome<Unit> {
        val profile = session.value?.controlProfile()
        return manual.withLock {
            if (profile != session.value?.controlProfile()) return@withLock Outcome.Err("控车账号或车辆已切换")
            val result = send(request, profile, bleOnly)
            if (result is Outcome.Ok && request.cmd in doorCommands) {
                doorChanged++
                if (request.cmd == ControlCmd.LockDoor) lastManualLockAt = SystemClock.elapsedRealtime()
            }
            if (result is Outcome.Err && request.isTemperatureRequest() && result.isOffPositionRejection()) {
                recoverClimate(request, result, profile)
            } else result
        }
    }

    private suspend fun send(request: ControlRequest, profile: String?, bleOnly: Boolean = false): Outcome<Unit> {
        if (profile != session.value?.controlProfile()) return Outcome.Err("控车账号或车辆已切换")
        val remembered = if (request.pin == null && !bleOnly && profile != null) prefs.pin(profile) else null
        return submitWithRememberedPin(
            request, remembered,
            save = { if (profile != null && profile == session.value?.controlProfile()) prefs.savePin(profile, it) },
            clear = { if (profile != null) prefs.clearPin(profile, it) },
        ) { sent, onCloudResult, onPinAccepted ->
            controller.submit(
                sent, discoverBle = true, bleOnly = bleOnly, onCloudResult = onCloudResult,
                onPinAccepted = onPinAccepted,
            )
        }
    }

    private suspend fun recoverClimate(
        request: ControlRequest, rejected: Outcome.Err, profile: String?,
    ): Outcome<Unit> {
        // 「OFF 档」来自车端回执。只在新取到的车况也显示停车、下电时恢复一次。
        val fresh = (refreshStatus() as? Outcome.Ok)?.value ?: return rejected
        Diag.i("wear-climate", "OFF rejected; moving=${fresh.moving} power=${fresh.powerStatusFeedBack} " +
            "acc=${fresh.accStatus} engine=${fresh.engineStatus} air=${fresh.airOn} known=${fresh.powerStateKnown}")
        if (!fresh.canRecoverClimate()) return rejected
        if (fresh.airOn) {
            val stopped = send(ControlRequest(ControlCmd.CloseAir, pin = request.pin), profile)
            if (stopped is Outcome.Err) return stopped
            automationEvents.tryEmit(AutomationEvent.Applied(ControlRequest(ControlCmd.CloseAir)))
            delay(1_500)
        }
        return send(request, profile)
    }

    override suspend fun afterLock(sensitivity: Int) = afterLock(sensitivity, doorChanged)

    private suspend fun afterLock(sensitivity: Int, lockSequence: Long) {
        val profile = session.value?.controlProfile() ?: return
        if (!automation.value.sentryOnLock) return
        controller.awaitGatewayIdle()
        delay(1_500)
        manual.withLock {
            if (profile != session.value?.controlProfile() || !automation.value.sentryOnLock || lockSequence != doorChanged) return
            val request = ControlRequest(
                ControlCmd.SetSentryMode,
                mapOf("sendSentryModeSwitchSts" to "1", "sendSentryModeSensitivity" to sensitivity.coerceIn(0, 2).toString()),
            )
            when (val result = send(request, profile)) {
                is Outcome.Ok -> automationEvents.tryEmit(AutomationEvent.Applied(request))
                is Outcome.Err -> automationEvents.tryEmit(AutomationEvent.SentryFailed(result.message))
            }
        }
    }

    internal suspend fun monitorProximity(current: Session): Unit = coroutineScope {
        val profile = current.controlProfile() ?: return@coroutineScope
        val policy = ProximityPolicy()
        var manualLockSeen = 0L
        fun enabled() = session.value?.controlProfile() == profile && automation.value.proximity &&
            hasWatchBluetoothPermissions(context)
        fun canUnlock() = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
        while (enabled()) {
            if (!isBluetoothEnabled()) {
                policy.observe(null)
                delay(4_000)
                continue
            }
            if (!bleKeyReady.value && ensureKey() is Outcome.Err) {
                delay(15_000)
                continue
            }
            if (!bleRkeReady.value) controller.probeBle()
            val rssi = controller.readProximityRssi()
            val sampledAt = SystemClock.elapsedRealtime()
            val manualLock = lastManualLockAt
            if (manualLock > manualLockSeen) {
                if (sampledAt - manualLock < 30_000L) policy.manualLock()
                manualLockSeen = manualLock
            }
            val cmd = policy.observe(rssi)
            if (cmd != null && (cmd != ControlCmd.UnLockDoor || canUnlock())) {
                val result = controller.submitProximity(cmd, current.carId, current.iovUserId) {
                    enabled() && lastManualLockAt == manualLock &&
                        SystemClock.elapsedRealtime() - sampledAt < 3_000L &&
                        (cmd != ControlCmd.UnLockDoor || canUnlock())
                }
                if (result is Outcome.Ok) {
                    val lockSequence = ++doorChanged
                    policy.applied(cmd)
                    automationEvents.tryEmit(AutomationEvent.Applied(ControlRequest(cmd)))
                    Diag.i("wear-proximity", "${cmd.cloud} ok")
                    if (cmd == ControlCmd.LockDoor && automation.value.sentryOnLock) {
                        // 不阻塞后续距离采样；退出服务会同时取消这次跟进。
                        launch {
                            val fresh = (refreshStatus() as? Outcome.Ok)?.value
                            if (enabled()) afterLock(fresh?.sentryLv ?: 1, lockSequence)
                        }
                    }
                } else if (result is Outcome.Err) {
                    Diag.w("wear-proximity", "${cmd.cloud} failed ${result.message}")
                }
            }
            delay(if (rssi == null) 7_000 else 1_200)
        }
    }

    override suspend fun sendRiskSms(): Outcome<Unit> = controller.sendRiskSms()

    override suspend fun verifyRiskSms(code: String, type: String): Outcome<Unit> =
        controller.verifyRiskSms(code, type)

    override suspend fun refreshStatus(): Outcome<VehicleSnapshot> {
        val out = vehicles.refreshCore()
        // 车况取到了，说明手表已经联网，数字钥匙的离线额度这时可以加满。
        if (out is Outcome.Ok) controller.markBleOnline()
        return out
    }

    override suspend fun requestLoginSms(mobile: String): Outcome<Unit> = auth.requestSms(mobile)

    override suspend fun login(mobile: String, code: String): Outcome<Session> = auth.login(mobile, code)

    override suspend fun logout() {
        val carId = sessions.current()?.carId.orEmpty()
        session.value?.controlProfile()?.let { profile ->
            prefs.saveProximity(profile, false)
            prefs.clearPin(profile)
        }
        context.stopService(ProximityService.intent(context))
        controller.disconnectBle()
        vehicles.disconnectMqtt()
        auth.logout()
        if (carId.isNotBlank()) keys.clearDownload(carId)
    }
}

internal fun ControlRequest.isTemperatureRequest() =
    cmd == ControlCmd.OpenAir && args["temperature"] != null && args["frontDefrostStatus"].isNullOrBlank()

internal fun Outcome.Err.isOffPositionRejection(): Boolean {
    val normalized = message.lowercase().replace(Regex("\\s+"), "")
    return (normalized.contains("off档") || normalized.contains("off挡") ||
        normalized.contains("off裆") || normalized.contains("offgear")) &&
        listOf("不为", "非", "不是", "不在", "未处于", "not").any(normalized::contains)
}

internal fun VehicleSnapshot.canRecoverClimate() =
    powerStateKnown && !stale && !moving && !poweredOn && engineStatus != 1

private val doorCommands = setOf(ControlCmd.LockDoor, ControlCmd.UnLockDoor)
