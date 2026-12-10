package com.freepodcast.data.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.freepodcast.core.backup.FullBackupManager
import com.freepodcast.core.settings.AppSettingsRepository
import com.freepodcast.core.settings.AutoBackupFrequency
import java.util.concurrent.TimeUnit

/**
 * Periodically writes a hash-deduplicated JSON snapshot for Android Auto Backup
 * so subscriptions, progress, bookmarks, and settings sync transparently to Google Drive.
 */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val frequency = AppSettingsRepository.getInstance(applicationContext)
            .settings
            .value
            .autoBackupFrequency
        if (frequency == AutoBackupFrequency.OFF) {
            return Result.success()
        }

        runCatching {
            FullBackupManager(applicationContext).writeAutoBackupSnapshotIfChanged()
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "freepodcast_auto_backup"
        const val UNIQUE_INITIAL_WORK_NAME = "freepodcast_auto_backup_initial"

        fun schedulePeriodicBackup(context: Context) {
            val appContext = context.applicationContext
            val frequency = AppSettingsRepository.getInstance(appContext)
                .settings
                .value
                .autoBackupFrequency
            applyScheduleInternal(
                context = appContext,
                frequency = frequency,
                existingPolicy = ExistingPeriodicWorkPolicy.KEEP,
            )

            if (frequency != AutoBackupFrequency.OFF &&
                FullBackupManager(appContext).getLastAutoBackupTimestamp() == 0L
            ) {
                val initialRequest = OneTimeWorkRequestBuilder<AutoBackupWorker>()
                    .setInitialDelay(2, TimeUnit.MINUTES)
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    )
                    .build()
                WorkManager.getInstance(appContext).enqueueUniqueWork(
                    UNIQUE_INITIAL_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    initialRequest,
                )
            }
        }

        fun applySchedule(context: Context, frequency: AutoBackupFrequency) {
            applyScheduleInternal(
                context = context.applicationContext,
                frequency = frequency,
                existingPolicy = ExistingPeriodicWorkPolicy.UPDATE,
            )
        }

        private fun applyScheduleInternal(
            context: Context,
            frequency: AutoBackupFrequency,
            existingPolicy: ExistingPeriodicWorkPolicy,
        ) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (frequency == AutoBackupFrequency.OFF) {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                workManager.cancelUniqueWork(UNIQUE_INITIAL_WORK_NAME)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(
                frequency.intervalHours.toLong(),
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                existingPolicy,
                request,
            )
        }
    }
}
