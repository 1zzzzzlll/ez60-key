package net.neet.zoom.work

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import net.neet.zoom.core.auth.AuthRepository
import net.neet.zoom.core.common.Diag
import net.neet.zoom.data.AutoKeyStore
import net.neet.zoom.service.DigitalKeyService

/**
 * 无感开闭锁的兜底巡检：进程被系统清掉后，定时把保活服务拉回来。
 * 划掉任务时另有即时拉起的闹钟（见 [DigitalKeyService]），这里只兜底。
 */
class KeyAliveWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entry = EntryPointAccessors.fromApplication(applicationContext, KeyAliveEntryPoint::class.java)
        if (!entry.autoKey().enabled.value || entry.auth().session.value == null) return Result.success()
        runCatching {
            ContextCompat.startForegroundService(applicationContext, DigitalKeyService.intent(applicationContext))
        }.onFailure {
            Diag.w("autokey", "watchdog start service fail: ${it.javaClass.simpleName}")
        }
        return Result.success()
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface KeyAliveEntryPoint {
    fun autoKey(): AutoKeyStore
    fun auth(): AuthRepository
}

object KeyAliveScheduler {
    fun ensure(context: Context) {
        val req = PeriodicWorkRequestBuilder<KeyAliveWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }

    private const val NAME = "zoom_key_alive"
}
