package net.neet.zoom.wear

import android.app.Application
import android.content.res.Configuration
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
        // 手表上不方便导出日志文件，调试包把诊断日志送进 logcat，标签 zoom。
        Diag.install { line ->
            if (BuildConfig.DEBUG || (BuildConfig.WEAR_DIAGNOSTICS && localControlDiagnostic.containsMatchIn(line))) {
                Log.d("zoom", line)
            }
        }
        tileTheme.observe(scope)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        tileTheme.configurationChanged(newConfig)
    }

    private companion object {
        val localControlDiagnostic = Regex(""" [IWE]/(ble|BleKeyLink|ctl|wear-proximity|wear-climate) """)
    }
}
