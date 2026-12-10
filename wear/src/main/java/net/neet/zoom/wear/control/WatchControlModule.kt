package net.neet.zoom.wear.control

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import net.neet.zoom.core.wearsync.SyncedAccentSource
import net.neet.zoom.core.wearsync.SyncedAccentStore
import net.neet.zoom.wear.BuildConfig
import net.neet.zoom.wear.data.CarTitleStore
import net.neet.zoom.wear.data.FileStatusCache
import net.neet.zoom.wear.data.PrefsCarTitleStore
import net.neet.zoom.wear.data.PrefsThemeStore
import net.neet.zoom.wear.data.StatusStore
import net.neet.zoom.wear.data.ThemeStore
import net.neet.zoom.wear.update.PackageWatchUpdater
import net.neet.zoom.wear.update.UpdateEndpoints
import net.neet.zoom.wear.update.UpdateHttp
import net.neet.zoom.wear.update.WatchUpdater

@Module
@InstallIn(SingletonComponent::class)
object WatchClockModule {
    @Provides
    @Singleton
    fun clock(): WatchClock = WatchClock { System.currentTimeMillis() }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WatchControlModule {
    @Binds
    @Singleton
    abstract fun bindControl(impl: DefaultWatchControl): WatchControl

    @Binds
    @Singleton
    abstract fun bindStatusStore(impl: FileStatusCache): StatusStore

    @Binds
    @Singleton
    abstract fun bindCarTitleStore(impl: PrefsCarTitleStore): CarTitleStore

    @Binds
    @Singleton
    abstract fun bindThemeStore(impl: PrefsThemeStore): ThemeStore

    @Binds
    @Singleton
    abstract fun bindSyncedAccentSource(impl: SyncedAccentStore): SyncedAccentSource

    @Binds
    @Singleton
    abstract fun bindUpdater(impl: PackageWatchUpdater): WatchUpdater

    companion object {
        @Provides
        @Singleton
        fun updateEndpoints(): UpdateEndpoints = UpdateEndpoints.fromBaseUrl(BuildConfig.UPDATE_BASE_URL)

        @Provides
        @Singleton
        fun updateHttp(): UpdateHttp = UpdateHttp.create()
    }
}
