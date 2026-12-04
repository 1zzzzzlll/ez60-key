package net.neet.zoom

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.InstallIn
import dagger.hilt.EntryPoint
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AppShortcuts
import net.neet.zoom.data.DiagFiles
import net.neet.zoom.work.MemberDayScheduler
import net.neet.zoom.work.SignScheduler

@HiltAndroidApp
class ZoomApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagFiles.install(this)
        ZoomIcons.warm()
        SignScheduler.ensure(this)
        MemberDayScheduler.ensure(this)
        val entry = EntryPointAccessors.fromApplication(this, ShortcutsEntry::class.java)
        entry.shortcuts().sync(entry.appearance().state.value.paint)
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ShortcutsEntry {
    fun shortcuts(): AppShortcuts
    fun appearance(): AppearanceStore
}
