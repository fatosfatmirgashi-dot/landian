package eu.reluxgroup.landian.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.service.LandianSyncService
import eu.reluxgroup.landian.service.WorkScheduleWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores WorkSchedule, LandianSyncService, and (inside Work profile) automatically
 * re-applies Bridge cross-profile IntentFilter policies on BOOT_COMPLETED,
 * MY_PACKAGE_REPLACED, and USER_UNLOCKED so file pickers never lose Work access.
 */
class BootScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_USER_UNLOCKED
        if (!supported) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val prefs = LandianPreferences(appContext)
                val snapshot = prefs.current()

                val policyManager = BridgePolicyManager(appContext)
                if (policyManager.isProfileOwner()) {
                    val res = policyManager.applyBridgePolicies(snapshot.bridgePolicy)
                    when (res) {
                        is PolicyResult.Success -> LocalCrashLogger.recordInfo(
                            appContext,
                            "BootPolicyReapply",
                            "Re-applied ${res.value} Bridge filters on $action",
                        )
                        is PolicyResult.OemRestricted -> LocalCrashLogger.recordWarning(
                            appContext,
                            "BootPolicyReapply",
                            "OEM restricted on $action: ${res.reason}",
                        )
                        is PolicyResult.Error -> LocalCrashLogger.recordWarning(
                            appContext,
                            "BootPolicyReapply",
                            "Error on $action: ${res.message}",
                        )
                        is PolicyResult.NotProfileOwner -> Unit
                    }
                }

                if (snapshot.workSchedule.enabled) {
                    WorkScheduleWorker.schedulePeriodic(appContext)
                }
                if (!policyManager.isProfileOwner() &&
                    snapshot.contactSyncMode == eu.reluxgroup.landian.core.policy.ContactSyncMode.AUTO
                ) {
                    eu.reluxgroup.landian.service.contacts.ContactsSyncWorker.schedulePeriodic(appContext)
                    eu.reluxgroup.landian.service.contacts.ContactsSyncWorker.scheduleContentUriTrigger(appContext)
                }
                val needsSyncService = snapshot.syncLandianFolderEnabled ||
                    snapshot.mirrorScreenshots != MirrorDirection.OFF ||
                    snapshot.mirrorCamera != MirrorDirection.OFF ||
                    snapshot.clipboardSyncEnabled ||
                    snapshot.contactSyncMode == eu.reluxgroup.landian.core.policy.ContactSyncMode.AUTO
                if (needsSyncService) {
                    runCatching {
                        ContextCompat.startForegroundService(
                            appContext,
                            Intent(appContext, LandianSyncService::class.java),
                        )
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
