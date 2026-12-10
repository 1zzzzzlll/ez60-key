package net.neet.zoom.core.wearsync

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The accent colour of the phone app's theme, as ARGB values for the dark and the light appearance. */
@Serializable
data class SyncedAccent(val dark: Long, val light: Long)

object AccentSyncCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(accent: SyncedAccent): ByteArray =
        json.encodeToString(accent).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): SyncedAccent? =
        runCatching { json.decodeFromString<SyncedAccent>(bytes.toString(Charsets.UTF_8)) }.getOrNull()
}

interface SyncedAccentSource {
    val accent: StateFlow<SyncedAccent?>
}

@Singleton
class SyncedAccentStore @Inject constructor(@ApplicationContext context: Context) : SyncedAccentSource {
    private val prefs: SharedPreferences = context.getSharedPreferences("watch_sync", Context.MODE_PRIVATE)
    private val _accent = MutableStateFlow(read())
    override val accent: StateFlow<SyncedAccent?> = _accent.asStateFlow()

    fun save(accent: SyncedAccent) {
        prefs.edit().putLong(KEY_DARK, accent.dark).putLong(KEY_LIGHT, accent.light).apply()
        _accent.value = accent
    }

    private fun read(): SyncedAccent? {
        if (!prefs.contains(KEY_DARK) || !prefs.contains(KEY_LIGHT)) return null
        return SyncedAccent(dark = prefs.getLong(KEY_DARK, 0L), light = prefs.getLong(KEY_LIGHT, 0L))
    }

    private companion object {
        const val KEY_DARK = "accent_dark"
        const val KEY_LIGHT = "accent_light"
    }
}
