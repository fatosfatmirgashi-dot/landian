package eu.reluxgroup.landian.service

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.WorkScheduleEvaluator
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager job evaluating "Arbeitszeit-Plan":
 * - Outside configured hours: pauses Work profile where Android permits, otherwise freezes all non-exempt Work apps.
 * - Inside configured hours: resumes Work profile / unfreezes scheduled apps.
 */
@HiltWorker
class WorkScheduleWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val snapshot = prefs.current()
        val schedule = snapshot.workSchedule
        if (!schedule.enabled) return Result.success()

        val shouldBeActive = WorkScheduleEvaluator.isWithinWorkHours(schedule, LocalDateTime.now())
        if (shouldBeActive) {
            bridgeClient.resumeWorkOrUnfreezeFallback()
        } else {
            bridgeClient.pauseWorkOrFreezeFallback(exemptPackages = schedule.exemptPackages)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "landian_work_schedule_evaluator"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<WorkScheduleWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
