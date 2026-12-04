package net.neet.zoom.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.auth.MemberDayRepository
import net.neet.zoom.core.common.Outcome
import net.neet.zoom.data.AppearanceStore
import net.neet.zoom.data.MemberDayNotifier
import java.util.concurrent.TimeUnit

class MemberDayWatchWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val entry = EntryPointAccessors.fromApplication(
            applicationContext,
            MemberDayEntryPoint::class.java,
        )
        return when (val r = entry.memberDay().probe()) {
            is Outcome.Ok -> {
                val watch = r.value.watch
                if (watch.entered || watch.enrollEnded) entry.notifier().withdraw()
                if (r.value.alert && entry.appearance().memberDayNotify()) entry.notifier().send(watch)
                Result.success()
            }
            is Outcome.Err -> Result.retry()
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MemberDayEntryPoint {
    fun memberDay(): MemberDayRepository
    fun notifier(): MemberDayNotifier
    fun appearance(): AppearanceStore
}

object MemberDayScheduler {
    fun ensure(context: Context) {
        val req = PeriodicWorkRequestBuilder<MemberDayWatchWorker>(6, TimeUnit.HOURS)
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

    private const val NAME = "zoom_member_day_watch"
}
