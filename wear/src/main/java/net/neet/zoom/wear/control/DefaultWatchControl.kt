package net.neet.zoom.wear.control

import android.bluetooth.BluetoothManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.auth.SessionStore
import net.neet.zoom.core.auth.VehicleRepository
import net.neet.zoom.core.blekey.BleKeyStore
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.control.VehicleController
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot

@Singleton
class DefaultWatchControl @Inject constructor(
    private val controller: VehicleController,
    private val vehicles: VehicleRepository,
    private val auth: AuthRepository,
    private val sessions: SessionStore,
    private val keys: BleKeyStore,
    @ApplicationContext private val context: Context,
) : WatchControl {
    override val session: StateFlow<Session?> = sessions.session
    override val hud: StateFlow<HudState> = controller.hud
    override val bleState: StateFlow<BleLinkState> = controller.bleState
    override val bleKeyReady: StateFlow<Boolean> = controller.bleKeyReady
    override val bleRkeReady: StateFlow<Boolean> = controller.bleRkeReady

    override fun onForeground(foreground: Boolean) = controller.setBleForeground(foreground)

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

    override suspend fun submit(request: ControlRequest): Outcome<Unit> = controller.submit(request)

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
        controller.disconnectBle()
        vehicles.disconnectMqtt()
        auth.logout()
        if (carId.isNotBlank()) keys.clearDownload(carId)
    }
}
