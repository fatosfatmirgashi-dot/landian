package eu.reluxgroup.landian.service.contacts

import android.content.Context
import android.provider.ContactsContract
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import java.util.concurrent.TimeUnit

/**
 * WorkManager CoroutineWorker mirroring Personal contacts into Work's local "Landian" account
 * completely off the Main Thread (supports debounced ContentObserver triggers, system JobScheduler
 * ContentUri triggers that survive process restarts/reboots, and periodic fallback).
 */
@HiltWorker
class ContactsSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val cfg = prefs.current()
        if (cfg.contactSyncMode == ContactSyncMode.OFF) return Result.success()
        val summary = bridgeClient.syncPersonalContactsToWork(cfg.contactSyncAllowedLabels.toList())
        if (cfg.contactSyncMode == ContactSyncMode.AUTO) {
            scheduleContentUriTrigger(applicationContext)
        }
        return if (summary.error.isBlank()) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_ONESHOT = "landian_contacts_sync_once"
        private const val UNIQUE_CONTENT_TRIGGER = "landian_contacts_sync_uri_trigger"
        private const val UNIQUE_PERIODIC = "landian_contacts_sync_periodic"

        fun enqueueDebounced(context: Context, delaySeconds: Long = 4L) {
            val req = OneTimeWorkRequestBuilder<ContactsSyncWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_ONESHOT,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }

        /**
         * Registers a JobScheduler-backed ContentUri trigger so Android wakes ContactsSyncWorker
         * when Personal contacts change even if LandianSyncService is stopped.
         */
        fun scheduleContentUriTrigger(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .addContentUriTrigger(ContactsContract.Contacts.CONTENT_URI, true)
                    .addContentUriTrigger(ContactsContract.RawContacts.CONTENT_URI, true)
                    .setTriggerContentUpdateDelay(3, TimeUnit.SECONDS)
                    .setTriggerContentMaxDelay(15, TimeUnit.SECONDS)
                    .build()
                val req = OneTimeWorkRequestBuilder<ContactsSyncWorker>()
                    .setConstraints(constraints)
                    .build()
                WorkManager.getInstance(context).enqueueUniqueWork(
                    UNIQUE_CONTENT_TRIGGER,
                    ExistingWorkPolicy.REPLACE,
                    req,
                )
            }
        }

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<ContactsSyncWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                req,
            )
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(UNIQUE_ONESHOT)
            wm.cancelUniqueWork(UNIQUE_CONTENT_TRIGGER)
            wm.cancelUniqueWork(UNIQUE_PERIODIC)
        }
    }
}
