package net.neet.zoom.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import net.neet.zoom.core.common.Outcome
import java.util.concurrent.TimeUnit

class DailySignWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = EntryPointAccessors.fromApplication(
            applicationContext,
            SignEntryPoint::class.java,
        ).signIn()
        return when (repo.ensureToday()) {
            is Outcome.Ok -> Result.success()
            is Outcome.Err -> Result.retry()
        }
    }
}

object SignScheduler {
    fun ensure(context: Context) {
        val req = PeriodicWorkRequestBuilder<DailySignWorker>(12, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }

    private const val NAME = "zoom_daily_sign"
}
