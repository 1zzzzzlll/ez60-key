package net.neet.zoom.wear

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import net.neet.zoom.core.common.Diag

@HiltAndroidApp
class WatchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 手表上不方便导出日志文件，调试包把诊断日志送进 logcat，标签 zoom。
        Diag.install { if (BuildConfig.DEBUG) Log.d("zoom", it) }
    }
}
