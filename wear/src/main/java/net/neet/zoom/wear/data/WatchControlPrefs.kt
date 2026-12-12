package net.neet.zoom.wear.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.Session

data class WatchAutomation(val proximity: Boolean = false, val sentryOnLock: Boolean = false)

internal fun Session.controlProfile(): String? =
    if (iovReady && !preview && iovUserId.isNotBlank()) "$iovUserId:$carId" else null

@Singleton
class WatchControlPrefs @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("watch_control_prefs", Context.MODE_PRIVATE)
    private val pins by lazy {
        runCatching {
            val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                context, "watch_control_pin", master,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrNull()
    }
    private val _automation = MutableStateFlow(WatchAutomation())
    val automation = _automation.asStateFlow()

    fun select(profile: String?) {
        _automation.value = if (profile == null) WatchAutomation() else WatchAutomation(
            proximity = prefs.getBoolean("proximity:$profile", false),
            sentryOnLock = prefs.getBoolean("sentry:$profile", false),
        )
    }

    fun saveProximity(profile: String, enabled: Boolean) {
        prefs.edit().putBoolean("proximity:$profile", enabled).apply()
        select(profile)
    }

    fun saveSentryOnLock(profile: String, enabled: Boolean) {
        prefs.edit().putBoolean("sentry:$profile", enabled).apply()
        select(profile)
    }

    @Synchronized
    fun pin(profile: String): String? = runCatching { pins?.getString(profile, null) }.getOrNull()

    @Synchronized
    fun savePin(profile: String, pin: String) {
        if (pin.length == 6 && pin.all { it in '0'..'9' }) {
            runCatching { pins?.edit()?.putString(profile, pin)?.apply() }
        }
    }

    @Synchronized
    fun clearPin(profile: String, rejected: String? = null) {
        if (rejected == null || pin(profile) == rejected) runCatching { pins?.edit()?.remove(profile)?.apply() }
    }
}
