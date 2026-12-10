package net.neet.zoom.wear.control

import kotlinx.coroutines.flow.StateFlow
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot

fun interface WatchClock {
    fun now(): Long
}

interface WatchControl {
    val session: StateFlow<Session?>
    val hud: StateFlow<HudState>
    val bleState: StateFlow<BleLinkState>
    val bleKeyReady: StateFlow<Boolean>
    val bleRkeReady: StateFlow<Boolean>

    fun onForeground(foreground: Boolean)
    fun syncKey()
    suspend fun ensureKey(): Outcome<String>
    suspend fun probe()
    fun isBluetoothEnabled(): Boolean
    suspend fun submit(request: ControlRequest): Outcome<Unit>
    suspend fun sendRiskSms(): Outcome<Unit>
    suspend fun verifyRiskSms(code: String, type: String): Outcome<Unit>
    suspend fun refreshStatus(): Outcome<VehicleSnapshot>
    suspend fun requestLoginSms(mobile: String): Outcome<Unit>
    suspend fun login(mobile: String, code: String): Outcome<Session>
    suspend fun logout()
}
