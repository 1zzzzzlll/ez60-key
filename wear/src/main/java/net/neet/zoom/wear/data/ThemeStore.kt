package net.neet.zoom.wear.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.neet.zoom.core.model.ThemeMode

interface ThemeStore {
    val theme: StateFlow<ThemeMode>
    fun set(theme: ThemeMode)
    val accentChoice: StateFlow<AccentChoice>
    fun chooseAccent(choice: AccentChoice)
}

@Singleton
class PrefsThemeStore @Inject constructor(@ApplicationContext context: Context) : ThemeStore {
    private val prefs = context.getSharedPreferences("watch_prefs", Context.MODE_PRIVATE)
    private val _theme = MutableStateFlow(read())
    override val theme: StateFlow<ThemeMode> = _theme.asStateFlow()
    private val _accentChoice = MutableStateFlow(readAccentChoice())
    override val accentChoice: StateFlow<AccentChoice> = _accentChoice.asStateFlow()

    override fun set(theme: ThemeMode) {
        prefs.edit().putString("theme", theme.name).apply()
        _theme.value = theme
    }

    override fun chooseAccent(choice: AccentChoice) {
        val stored = when (choice) {
            AccentChoice.FollowPhone -> "phone"
            is AccentChoice.Fixed -> choice.colour.id
        }
        prefs.edit().putString("accent_choice", stored).apply()
        _accentChoice.value = choice
    }

    private fun read(): ThemeMode =
        prefs.getString("theme", null)?.let { stored -> ThemeMode.entries.firstOrNull { it.name == stored } }
            ?: ThemeMode.System

    private fun readAccentChoice(): AccentChoice {
        val stored = prefs.getString("accent_choice", null) ?: return AccentChoice.FollowPhone
        val colour = WatchAccentColour.entries.firstOrNull { it.id == stored } ?: return AccentChoice.FollowPhone
        return AccentChoice.Fixed(colour)
    }
}
