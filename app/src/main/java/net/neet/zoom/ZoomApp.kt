package net.neet.zoom

import android.app.Application
import androidx.core.content.ContextCompat
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.designsystem.icon.ZoomIcons
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.AppShortcuts
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.data.DiagFiles
import net.neet.zoom.service.DigitalKeyEngine
import net.neet.zoom.service.DigitalKeyService
import net.neet.zoom.work.KeyAliveScheduler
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
        KeyAliveScheduler.ensure(this)
        val entry = EntryPointAccessors.fromApplication(this, ShortcutsEntry::class.java)
        entry.shortcuts().sync(entry.appearance().state.value.paint)
        // 引擎构造即启动探测器；界面没打开也要跑（服务保活后进程重建走这里）。
        entry.engine()
        if (entry.autoKey().enabled.value && entry.auth().session.value != null) {
            runCatching {
                ContextCompat.startForegroundService(this, DigitalKeyService.intent(this))
            }.onFailure {
                // 被后台启动限制拦住时，由保活心跳稍后再拉起。
                net.neet.zoom.core.common.Diag.w(
                    "autokey",
                    "app start service fail: ${it.javaClass.simpleName}",
                )
            }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ShortcutsEntry {
    fun shortcuts(): AppShortcuts
    fun appearance(): AppearanceStore
    fun autoKey(): AutoKeyStore
    fun engine(): DigitalKeyEngine
    fun auth(): AuthRepository
}