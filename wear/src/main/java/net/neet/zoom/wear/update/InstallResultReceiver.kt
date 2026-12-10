package net.neet.zoom.wear.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** 系统安装结束后把结果广播到这里；安装成功时进程会先被系统结束，收不到那一次结果。 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        val updater = EntryPointAccessors.fromApplication(context.applicationContext, UpdateEntryPoint::class.java).updater()
        updater.handleResult(status, message, confirm)
    }

    companion object {
        const val ACTION = "net.neet.zoom.wear.INSTALL_RESULT"
    }
}

// 广播接收器由系统创建，不走构造函数注入，只能从应用对象里取。
@EntryPoint
@InstallIn(SingletonComponent::class)
interface UpdateEntryPoint {
    fun updater(): PackageWatchUpdater
}
