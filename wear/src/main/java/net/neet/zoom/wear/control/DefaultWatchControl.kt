package net.neet.zoom.wear.control

import android.bluetooth.BluetoothManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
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
import net.neet.zoom.wear.BuildConfig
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
    private var doorChanged = 0L

    init {
        controller.setBleAutoConnect(false)
        controller.setBleForeground(false)
        scope.launch {
            session.collect {
                prefs.select(it?.controlProfile())
                controller.syncBleKey()
            }
        }
    }

    override fun onForeground(foreground: Boolean) {
        controller.setBleForeground(foreground)
    }

    override fun setSentryOnLock(enabled: Boolean) {
        val profile = session.value?.controlProfile() ?: return
        prefs.saveSentryOnLock(profile, enabled)
    }

    override fun syncKey() = controller.syncBleKey()

    override suspend fun ensureKey(): Outcome<String> = controller.downloadBleKey().also { out ->
        when (out) {
            is Outcome.Ok -> Diag.i("ble", "ensureKey ok mac=${Diag.mac(out.value)}")
            is Outcome.Err -> Diag.w("ble", "ensureKey err ${out.message}")
        }
    }

    override suspend fun probe() {
        controller.probeBle(urgent = true, force = true)
        // 诊断构建：地址过滤扫空时再不带过滤扫一轮，分辨「车没广播」「广播地址变了」
        // 「本机地址过滤失效」。正式包不跑这一轮。
        if ((BuildConfig.DEBUG || BuildConfig.WEAR_DIAGNOSTICS) &&
            controller.bleState.value == BleLinkState.Idle
        ) {
            controller.probeNeighborhoodForDiag()
        }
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
            if (request.cmd.ble != null && !bleOnly && !bleKeyReady.value &&
                profile != null && hasWatchBluetoothPermissions(context) && isBluetoothEnabled()
            ) {
                // Tile 刚打开或钥匙尚在下载时，先等这一把钥匙就绪，再决定走哪条通道。
                val wait = withTimeoutOrNull(5_000L) { ensureKey() }
                if (wait == null) {
                    // 超时以前是静默的：日志里看不到这一条，只能看到随后走了云端。
                    Diag.w("ble", "manual key wait timeout 5000ms")
                } else if (wait is Outcome.Err) {
                    Diag.w("ble", "watch manual key unavailable: ${wait.message}")
                }
            }
            val result = send(request, profile, bleOnly)
            if (result is Outcome.Ok && request.cmd in doorCommands) {
                doorChanged++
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

    override suspend fun afterLock(sensitivity: Int) {
        val lockSequence = doorChanged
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
        session.value?.controlProfile()?.let(prefs::clearPin)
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
