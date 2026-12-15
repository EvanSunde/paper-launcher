package app.atmos.wallpaper

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.atmos.atmos
import java.util.concurrent.TimeUnit

/**
 * The only background work Atmos does: once a day, while charging and idle, re-scan wallpaper folders,
 * pre-analyse upcoming wallpapers (subject masks, tags) and import usage history. Never on battery.
 */
class MaintenanceWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.atmos
        runCatching { app.wallpapers.maintenance() }
        runCatching { app.usage.importHistory(applicationContext) }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<MaintenanceWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresCharging(true).setRequiresDeviceIdle(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("atmos-maintenance", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
