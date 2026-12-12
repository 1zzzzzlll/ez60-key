package net.neet.zoom.wear.control

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.HudState
import net.neet.zoom.core.model.Session
import net.neet.zoom.core.model.VehicleSnapshot
import net.neet.zoom.wear.data.WatchAutomation

sealed interface AutomationEvent {
    data class Applied(val request: ControlRequest) : AutomationEvent
    data class SentryFailed(val reason: String) : AutomationEvent
}

fun interface WatchClock {
    fun now(): Long
}

interface WatchControl {
    val session: StateFlow<Session?>
    val hud: StateFlow<HudState>
    val bleState: StateFlow<BleLinkState>
    val bleKeyReady: StateFlow<Boolean>
    val bleRkeReady: StateFlow<Boolean>
    val automation: StateFlow<WatchAutomation>
    val automationEvents: Flow<AutomationEvent>

    fun onForeground(foreground: Boolean)
    fun onBluetoothPermissionsChanged()
    fun setProximity(enabled: Boolean)
    fun setSentryOnLock(enabled: Boolean)
    fun syncKey()
    suspend fun ensureKey(): Outcome<String>
    suspend fun probe()
    fun isBluetoothEnabled(): Boolean
    suspend fun submit(request: ControlRequest, bleOnly: Boolean = false): Outcome<Unit>
    suspend fun afterLock(sensitivity: Int)
    suspend fun sendRiskSms(): Outcome<Unit>
    suspend fun verifyRiskSms(code: String, type: String): Outcome<Unit>
    suspend fun refreshStatus(): Outcome<VehicleSnapshot>
    suspend fun requestLoginSms(mobile: String): Outcome<Unit>
    suspend fun login(mobile: String, code: String): Outcome<Session>
    suspend fun logout()
}
