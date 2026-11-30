package eu.reluxgroup.landian.service

import android.app.Activity
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import eu.reluxgroup.landian.LandianApplication
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.badge.LandianBadgeComposer
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.rust.exportFilterDiagnosticsJson
import kotlinx.serialization.encodeToString
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ipc.IAppInstallCallback
import eu.reluxgroup.landian.ipc.IGetAppsCallback
import eu.reluxgroup.landian.ipc.ILandianService
import eu.reluxgroup.landian.ipc.ILoadIconCallback
import eu.reluxgroup.landian.ipc.IStartActivityProxy
import eu.reluxgroup.landian.ipc.UriForwardProxy
import eu.reluxgroup.landian.provider.LandianFileProviderProxy
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Core cross-profile AIDL management service running in both Personal ("Privat") and Work ("Arbeit").
 * Uses Coroutines on Dispatchers.IO — never blocks Main Thread.
 */
class LandianProfileService : Service() {

    companion object {
        const val EXTRA_FOREGROUND = "foreground"
        private const val NOTIFICATION_ID = 0x4A01
        const val RESULT_CANNOT_INSTALL_SYSTEM_APP = 100001
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var policyManager: BridgePolicyManager
    private var startActivityProxy: IStartActivityProxy? = null
    private val json = Json { ignoreUnknownKeys = true }

    private val binder = object : ILandianService.Stub() {
        override fun ping() = Unit

        override fun stopService(killProcess: Boolean) {
            serviceScope.launch {
                (application as? LandianApplication)?.unbindLocalProfileService()
                stopSelf()
                if (killProcess && !(policyManager.isProfileOwner() && AutoFreezeService.hasPendingApps())) {
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
            }
        }

        override fun getApps(callback: IGetAppsCallback?, showAll: Boolean) {
            if (callback == null) return
            serviceScope.launch {
                val pm = packageManager
                val pmFlags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
                val installed = runCatching { pm.getInstalledApplications(pmFlags) }.getOrDefault(emptyList())
                val result = installed
                    .asSequence()
                    .filter { it.packageName != packageName }
                    .filter { app ->
                        val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        val isHidden = policyManager.isAppHidden(app.packageName)
                        val isInstalled = (app.flags and ApplicationInfo.FLAG_INSTALLED) != 0
                        val launchable = pm.getLaunchIntentForPackage(app.packageName) != null
                        showAll || (!isSystem && isInstalled) || isHidden || launchable
                    }
                    .map { app ->
                        val label = runCatching { app.loadLabel(pm).toString() }.getOrDefault(app.packageName)
                        AppInfoParcel.from(app, label, policyManager.isAppHidden(app.packageName))
                    }
                    .sortedWith(compareBy<AppInfoParcel> { it.isHidden }.thenBy { it.label.lowercase() })
                    .toList()
                runCatching { callback.onAppsLoaded(result) }
            }
        }

        override fun loadIcon(app: AppInfoParcel?, callback: ILoadIconCallback?) {
            if (app == null || callback == null) return
            serviceScope.launch {
                val bitmap = runCatching {
                    val info = packageManager.getApplicationInfo(
                        app.packageName,
                        PackageManager.MATCH_UNINSTALLED_PACKAGES,
                    )
                    LandianBadgeComposer.drawableToBitmap(info.loadUnbadgedIcon(packageManager), 128)
                }.getOrNull()
                runCatching { callback.onIconLoaded(bitmap) }
            }
        }

        override fun cloneOrInstallApp(app: AppInfoParcel?, callback: IAppInstallCallback?) {
            if (app == null) return
            serviceScope.launch {
                if (policyManager.isProfileOwner()) {
                    // 1) Prefer instant Android 9+ DevicePolicyManager.installExistingPackage!
                    val existingResult = policyManager.installExistingPackageInWork(app.packageName)
                    if (existingResult is PolicyResult.Success && existingResult.value) {
                        runCatching { callback?.onResult(Activity.RESULT_OK, "installExistingPackage") }
                        return@launch
                    }
                    // 2) System app enable path
                    if (app.isSystem) {
                        when (val res = policyManager.enableSystemApp(app.packageName)) {
                            is PolicyResult.Success -> runCatching { callback?.onResult(Activity.RESULT_OK, "enabledSystemApp") }
                            is PolicyResult.Error -> runCatching { callback?.onResult(Activity.RESULT_CANCELED, res.message) }
                            else -> runCatching { callback?.onResult(Activity.RESULT_CANCELED, "Unavailable") }
                        }
                        return@launch
                    }
                } else if (app.isSystem) {
                    runCatching { callback?.onResult(RESULT_CANNOT_INSTALL_SYSTEM_APP, "Cannot install system app in Personal") }
                    return@launch
                }

                // 3) Fallback: PackageInstaller APK session via CrossProfileProxyActivity
                val intent = Intent(CrossProfileProxyActivity.ACTION_INSTALL_PACKAGE).apply {
                    component = ComponentName(this@LandianProfileService, CrossProfileProxyActivity::class.java)
                    putExtra("package", app.packageName)
                    putExtra("apk", app.sourceDir)
                    putExtra("split_apks", app.splitSourceDirs.toTypedArray())
                    putExtra("callback", Bundle().apply {
                        callback?.let { putBinder("callback", it.asBinder()) }
                    })
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                CrossProfileProxyActivity.registerSameProcessRequest(intent)
                runCatching {
                    startActivityProxy?.startActivity(intent) ?: startActivity(intent)
                }.onFailure { err ->
                    LocalCrashLogger.recordException(this@LandianProfileService, "cloneOrInstallApp", err)
                    runCatching { callback?.onResult(Activity.RESULT_CANCELED, err.message) }
                }
            }
        }

        override fun installApk(uriForwarder: UriForwardProxy?, callback: IAppInstallCallback?) {
            if (uriForwarder == null) return
            val uri = LandianFileProviderProxy.registerForwardProxy(uriForwarder, "apk")
            val intent = Intent(CrossProfileProxyActivity.ACTION_INSTALL_PACKAGE).apply {
                component = ComponentName(this@LandianProfileService, CrossProfileProxyActivity::class.java)
                putExtra("direct_install_apk", uri)
                putExtra("callback", Bundle().apply {
                    callback?.let { putBinder("callback", it.asBinder()) }
                })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            CrossProfileProxyActivity.registerSameProcessRequest(intent)
            runCatching { startActivityProxy?.startActivity(intent) ?: startActivity(intent) }
        }

        override fun uninstallApp(app: AppInfoParcel?, callback: IAppInstallCallback?) {
            if (app == null) return
            if (app.isSystem) {
                if (policyManager.isProfileOwner()) {
                    policyManager.setAppHidden(app.packageName, true)
                    runCatching { callback?.onResult(Activity.RESULT_OK, "hiddenSystemApp") }
                } else {
                    runCatching { callback?.onResult(RESULT_CANNOT_INSTALL_SYSTEM_APP, "Cannot uninstall system app") }
                }
                return
            }
            val intent = Intent(CrossProfileProxyActivity.ACTION_UNINSTALL_PACKAGE).apply {
                component = ComponentName(this@LandianProfileService, CrossProfileProxyActivity::class.java)
                putExtra("package", app.packageName)
                putExtra("callback", Bundle().apply {
                    callback?.let { putBinder("callback", it.asBinder()) }
                })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            CrossProfileProxyActivity.registerSameProcessRequest(intent)
            runCatching { startActivityProxy?.startActivity(intent) ?: startActivity(intent) }
        }

        override fun freezeApp(packageName: String?) {
            if (!packageName.isNullOrBlank()) policyManager.setAppHidden(packageName, true)
        }

        override fun unfreezeApp(packageName: String?) {
            if (!packageName.isNullOrBlank()) policyManager.setAppHidden(packageName, false)
        }

        override fun freezeApps(packageNames: MutableList<String>?) {
            packageNames?.forEach { policyManager.setAppHidden(it, true) }
        }

        override fun unfreezeApps(packageNames: MutableList<String>?) {
            packageNames?.forEach { policyManager.setAppHidden(it, false) }
        }

        override fun applyBridgePolicyJson(policyJson: String?) {
            if (policyJson.isNullOrBlank()) return
            val config = runCatching { json.decodeFromString<BridgePolicyConfig>(policyJson) }.getOrNull() ?: return
            serviceScope.launch {
                runCatching { LandianPreferences(applicationContext).updateBridgePolicy(config) }
            }
            policyManager.applyBridgePolicies(config)
        }

        override fun collectDiagnosticsReport(): String {
            return policyManager.buildDiagnosticsReport(BridgePolicyConfig())
        }

        override fun getFilterDiagnosticsJson(): String {
            val records = RustStoreRepository.getInstance(applicationContext).listFilterDiagnostics()
            return runCatching { exportFilterDiagnosticsJson(records) }.getOrDefault("[]")
        }

        override fun runCrossProfileSelfTestJson(): String {
            val results = policyManager.runCrossProfileSelfTest(getString(R.string.profile_work))
            return runCatching { json.encodeToString(results) }.getOrDefault("[]")
        }

        override fun syncContactsFromPfd(
            contactsPfd: android.os.ParcelFileDescriptor?,
            allowedLabels: MutableList<String>?,
        ): String {
            if (contactsPfd == null) {
                return json.encodeToString(
                    eu.reluxgroup.landian.core.contacts.ContactSyncSummary(error = "Missing contacts stream"),
                )
            }
            return try {
                val rawJson = contactsPfd.use { pfd ->
                    java.io.FileInputStream(pfd.fileDescriptor).bufferedReader(Charsets.UTF_8).readText()
                }
                val records = eu.reluxgroup.landian.rust.deserializeContactsJson(rawJson)
                val summary = eu.reluxgroup.landian.core.contacts.WorkContactsWriter.applyPersonalContactsMirror(
                    context = applicationContext,
                    personalContacts = records,
                    allowedLabels = allowedLabels.orEmpty(),
                )
                json.encodeToString(summary)
            } catch (e: Exception) {
                LocalCrashLogger.recordException(this@LandianProfileService, "syncContactsFromPfd", e)
                json.encodeToString(
                    eu.reluxgroup.landian.core.contacts.ContactSyncSummary(error = e.message ?: "Contact sync failed"),
                )
            }
        }

        override fun triggerPanicLockdown() {
            policyManager.executePanicLockdownInWork()
        }

        override fun getCrossProfilePackages(): MutableList<String> =
            policyManager.getCrossProfilePackages().toMutableList()

        override fun setCrossProfilePackages(packages: MutableList<String>?) {
            policyManager.setCrossProfilePackages(packages?.toSet().orEmpty())
        }

        override fun hasUsageStatsPermission(): Boolean =
            CrossProfileIntentRouter.hasUsageStatsPermission(this@LandianProfileService)

        override fun setStartActivityProxy(proxy: IStartActivityProxy?) {
            startActivityProxy = proxy
        }
    }

    override fun onCreate() {
        super.onCreate()
        policyManager = BridgePolicyManager(applicationContext)
        // Automatically enforce Bridge policies on every Work-profile service startup
        // so cross-profile file pickers (GET_CONTENT / OPEN_DOCUMENT / SEND) stay active.
        if (policyManager.isProfileOwner()) {
            serviceScope.launch {
                val cfg = runCatching {
                    LandianPreferences(applicationContext).current().bridgePolicy
                }.getOrDefault(BridgePolicyConfig())
                policyManager.applyBridgePolicies(cfg)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        if (intent?.getBooleanExtra(EXTRA_FOREGROUND, false) == true) {
            runCatching {
                startForeground(
                    NOTIFICATION_ID,
                    CrossProfileIntentRouter.buildServiceNotification(
                        this,
                        getString(R.string.service_title),
                        getString(R.string.service_desc),
                    ),
                )
            }
        }
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopForeground(STOP_FOREGROUND_REMOVE)
        return false
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
