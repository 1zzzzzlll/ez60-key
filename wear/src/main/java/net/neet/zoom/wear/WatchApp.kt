package net.neet.zoom.wear

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.neet.zoom.core.common.Diag
import net.neet.zoom.wear.tile.CarTileTheme

@HiltAndroidApp
class WatchApp : Application() {
    @Inject lateinit var tileTheme: CarTileTheme
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        // 正式包也落盘：蓝牙在车边失败时电脑不在旁边，只能事后连上去拉文件。
        // 调试包同时把全部行送进 logcat（标签 zoom），正式包只送蓝牙相关的几行。
        val fileSink = WearDiagFiles.install(this)
        Diag.install { line ->
            if (BuildConfig.DEBUG || (BuildConfig.WEAR_DIAGNOSTICS && localControlDiagnostic.containsMatchIn(line))) {
                Log.d(WearDiagFiles.LOGCAT_TAG, line)
            }
            WearDiagFiles.submit(line)
        }
        Diag.i(
            "app",
            "watch start v${BuildConfig.VERSION_NAME} sdk=${Build.VERSION.SDK_INT} " +
                "android=${Build.VERSION.RELEASE} device=${Build.MANUFACTURER}/${Build.MODEL} " +
                "file=$fileSink",
        )
        tileTheme.observe(scope)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        tileTheme.configurationChanged(newConfig)
    }

    private companion object {
        val localControlDiagnostic = Regex(""" [IWE]/(ble|BleKeyLink|ctl|wear-climate) """)
    }
}
