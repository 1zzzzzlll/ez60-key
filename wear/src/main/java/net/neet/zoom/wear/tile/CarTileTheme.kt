package net.neet.zoom.wear.tile

import android.content.Context
import android.content.res.Configuration
import androidx.wear.tiles.TileService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import net.neet.zoom.core.model.ThemeMode
import net.neet.zoom.core.wearsync.SyncedAccentSource
import net.neet.zoom.wear.data.ThemeStore
import net.neet.zoom.wear.data.resolveWatchAccent
import net.neet.zoom.wear.ui.watchColorScheme

@Singleton
class CarTileTheme @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themes: ThemeStore,
    private val syncedAccent: SyncedAccentSource,
) {
    private var systemDark = context.resources.configuration.isDark
    private fun accent() = resolveWatchAccent(themes.accentChoice.value, syncedAccent.accent.value)

    internal fun colorScheme(configuration: Configuration) =
        watchColorScheme(themes.theme.value, accent(), configuration.isDark)

    internal fun observe(scope: CoroutineScope) {
        var previous = themes.theme.value to accent()
        scope.launch {
            combine(themes.theme, themes.accentChoice, syncedAccent.accent) { mode, choice, synced ->
                mode to resolveWatchAccent(choice, synced)
            }.collect { appearance ->
                if (appearance != previous) {
                    previous = appearance
                    refreshCarTiles(context, includeControls = true)
                }
            }
        }
    }

    internal fun configurationChanged(configuration: Configuration) {
        val dark = configuration.isDark
        if (systemDark == dark) return
        systemDark = dark
        if (themes.theme.value == ThemeMode.System) refreshCarTiles(context, includeControls = true)
    }

    private val Configuration.isDark: Boolean
        get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
}

internal fun refreshCarTiles(context: Context, includeControls: Boolean = false) {
    val updater = TileService.getUpdater(context)
    updater.requestUpdate(UnlockTileService::class.java)
    updater.requestUpdate(ClimateTileService::class.java)
    if (includeControls) updater.requestUpdate(ControlsTileService::class.java)
}
