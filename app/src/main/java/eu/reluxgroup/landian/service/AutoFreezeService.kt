package eu.reluxgroup.landian.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Auto-Freeze Service running inside Work Profile (Shelter parity).
 * Freezes apps launched via "Unfreeze & Launch" after screen lock with configurable delay
 * and optional foreground-app exclusion.
 */
class AutoFreezeService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 0x4A02
        private const val APP_INACTIVE_TIMEOUT_MS = 1000L
        private val pendingPackages = LinkedHashSet<String>()

        @Synchronized
        fun registerApp(packageName: String) {
            pendingPackages.add(packageName)
        }

        @Synchronized
        fun hasPendingApps(): Boolean = pendingPackages.isNotEmpty()

        @Synchronized
        fun drainPendingApps(): List<String> {
            val copy = pendingPackages.toList()
            pendingPackages.clear()
            return copy
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var policyManager: BridgePolicyManager
    private lateinit var prefs: LandianPreferences
    private var alarmManager: AlarmManager? = null
    private var screenLockTimeMs: Long = -1L
    private var usageSnapshot: Map<String, UsageStats> = emptyMap()
    private var unlockRegistered = false

    private val unlockReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            alarmManager?.cancel(freezeAlarmListener)
        }
    }

    private val freezeAlarmListener: AlarmManager.OnAlarmListener = AlarmManager.OnAlarmListener {
        if (unlockRegistered) {
            runCatching { unregisterReceiver(unlockReceiver) }
            unlockRegistered = false
        }
        val toFreeze = drainPendingApps()
        toFreeze.forEach { pkg ->
            val stats = usageSnapshot[pkg]
            val isForegroundAtLock = stats != null &&
                (screenLockTimeMs - stats.lastTimeUsed) <= APP_INACTIVE_TIMEOUT_MS &&
                stats.totalTimeInForeground >= APP_INACTIVE_TIMEOUT_MS
            if (!isForegroundAtLock) {
                policyManager.setAppHidden(pkg, true)
            }
        }
        stopSelf()
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scope.launch {
                val cfg = prefs.current()
                screenLockTimeMs = System.currentTimeMillis()
                usageSnapshot = if (cfg.autoFreezeSkipForeground &&
                    CrossProfileIntentRouter.hasUsageStatsPermission(this@AutoFreezeService)
                ) {
                    val usm = getSystemService(UsageStatsManager::class.java)
                    usm?.queryAndAggregateUsageStats(
                        screenLockTimeMs - APP_INACTIVE_TIMEOUT_MS,
                        screenLockTimeMs,
                    ).orEmpty()
                } else {
                    emptyMap()
                }

                val delayMs = cfg.autoFreezeDelaySeconds.coerceAtLeast(0) * 1000L
                alarmManager?.set(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + delayMs,
                    "landian_autofreeze",
                    freezeAlarmListener,
                    null,
                )
                if (!unlockRegistered) {
                    val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        registerReceiver(unlockReceiver, filter, RECEIVER_NOT_EXPORTED)
                    } else {
                        registerReceiver(unlockReceiver, filter)
                    }
                    unlockRegistered = true
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        policyManager = BridgePolicyManager(applicationContext)
        prefs = LandianPreferences(applicationContext)
        alarmManager = getSystemService(AlarmManager::class.java)

        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(lockReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(lockReceiver, filter)
        }

        val freezeNowIntent = Intent(CrossProfileProxyActivity.ACTION_PUBLIC_FREEZE_ALL)
        CrossProfileIntentRouter.routeUnsigned(this, freezeNowIntent)
        val pi = PendingIntent.getActivity(
            this,
            0,
            freezeNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        startForeground(
            NOTIFICATION_ID,
            CrossProfileIntentRouter.buildServiceNotification(
                context = this,
                title = getString(R.string.service_auto_freeze_title),
                body = getString(R.string.service_auto_freeze_desc),
                actionLabel = getString(R.string.service_auto_freeze_now),
                actionIntent = pi,
            ),
        )
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(lockReceiver) }
        if (unlockRegistered) runCatching { unregisterReceiver(unlockReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
