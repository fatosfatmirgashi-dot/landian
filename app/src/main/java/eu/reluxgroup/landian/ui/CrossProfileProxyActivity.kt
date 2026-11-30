package eu.reluxgroup.landian.ui

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.core.content.ContextCompat
import eu.reluxgroup.landian.LandianApplication
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ipc.IAppInstallCallback
import eu.reluxgroup.landian.ipc.IFileShuttleCallback
import eu.reluxgroup.landian.ipc.IFileShuttleService
import eu.reluxgroup.landian.ipc.ILandianService
import eu.reluxgroup.landian.ipc.ILandianServiceCallback
import eu.reluxgroup.landian.provider.LandianFileProviderProxy
import eu.reluxgroup.landian.service.AutoFreezeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Translucent cross-profile intent trampoline (modernized Kotlin evolution of Shelter's DummyActivity).
 * Authenticated with HMAC-SHA256 via CrossProfileAuth so third-party apps cannot invoke privileged actions.
 */
class CrossProfileProxyActivity : Activity() {

    companion object {
        const val ACTION_FINALIZE_PROVISION = "eu.reluxgroup.landian.action.FINALIZE_PROVISION"
        const val ACTION_START_SERVICE = "eu.reluxgroup.landian.action.START_SERVICE"
        const val ACTION_TRY_START_SERVICE = "eu.reluxgroup.landian.action.TRY_START_SERVICE"
        const val ACTION_INSTALL_PACKAGE = "eu.reluxgroup.landian.action.INSTALL_PACKAGE"
        const val ACTION_UNINSTALL_PACKAGE = "eu.reluxgroup.landian.action.UNINSTALL_PACKAGE"
        const val ACTION_UNFREEZE_AND_LAUNCH = "eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH"
        const val ACTION_PUBLIC_UNFREEZE_AND_LAUNCH = "eu.reluxgroup.landian.action.PUBLIC_UNFREEZE_AND_LAUNCH"
        const val ACTION_PUBLIC_FREEZE_ALL = "eu.reluxgroup.landian.action.PUBLIC_FREEZE_ALL"
        const val ACTION_FREEZE_ALL_IN_LIST = "eu.reluxgroup.landian.action.FREEZE_ALL_IN_LIST"
        const val ACTION_START_FILE_SHUTTLE = "eu.reluxgroup.landian.action.START_FILE_SHUTTLE"
        const val ACTION_START_FILE_SHUTTLE_2 = "eu.reluxgroup.landian.action.START_FILE_SHUTTLE_2"
        const val ACTION_SYNCHRONIZE_POLICY = "eu.reluxgroup.landian.action.SYNCHRONIZE_POLICY"
        const val ACTION_DELIVER_SHARED_FILE = "eu.reluxgroup.landian.action.DELIVER_SHARED_FILE"
        const val ACTION_PANIC_LOCKDOWN = "eu.reluxgroup.landian.action.PANIC_LOCKDOWN"
        const val ACTION_PACKAGEINSTALLER_CALLBACK = "eu.reluxgroup.landian.action.PACKAGEINSTALLER_CALLBACK"

        const val EXTRA_POLICY_JSON = "policy_json"

        private val PUBLIC_UNSIGNED_ACTIONS = setOf(
            ACTION_FINALIZE_PROVISION,
            ACTION_PUBLIC_FREEZE_ALL,
            ACTION_PUBLIC_UNFREEZE_AND_LAUNCH,
        )

        private val SAME_PROCESS_ACTIONS = setOf(
            ACTION_INSTALL_PACKAGE,
            ACTION_UNINSTALL_PACKAGE,
            ACTION_UNFREEZE_AND_LAUNCH,
        )

        @Volatile
        private var lastSameProcessRequestMs: Long = -1L

        @Synchronized
        fun registerSameProcessRequest(intent: Intent) {
            lastSameProcessRequestMs = System.currentTimeMillis()
            intent.putExtra("landian_same_process", true)
        }

        @Synchronized
        private fun consumeSameProcessRequest(intent: Intent): Boolean {
            if (!intent.getBooleanExtra("landian_same_process", false)) return false
            if (lastSameProcessRequestMs < 0L) return false
            val valid = (System.currentTimeMillis() - lastSameProcessRequestMs) <= 5_000L &&
                intent.action in SAME_PROCESS_ACTIONS
            if (valid) lastSameProcessRequestMs = -1L
            return valid
        }
    }

    private lateinit var policyManager: BridgePolicyManager
    private lateinit var prefs: LandianPreferences
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        policyManager = BridgePolicyManager(applicationContext)
        prefs = LandianPreferences(applicationContext)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_PACKAGEINSTALLER_CALLBACK) {
            handlePackageInstallerCallback(intent)
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) {
            finish()
            return
        }
        val action = intent.action.orEmpty()
        val sameProcessOk = consumeSameProcessRequest(intent)
        val authOk = sameProcessOk || CrossProfileAuth.verifyIntent(this, intent)
        if (!authOk && action !in PUBLIC_UNSIGNED_ACTIONS) {
            finish()
            return
        }

        when (action) {
            ACTION_FINALIZE_PROVISION -> handleFinalizeProvision()
            ACTION_TRY_START_SERVICE -> {
                setResult(RESULT_OK)
                finish()
            }
            ACTION_START_SERVICE -> handleStartProfileService()
            ACTION_START_FILE_SHUTTLE, ACTION_START_FILE_SHUTTLE_2 -> handleStartFileShuttle()
            ACTION_SYNCHRONIZE_POLICY -> handleSynchronizePolicy(intent)
            ACTION_PANIC_LOCKDOWN -> handlePanicLockdown()
            ACTION_INSTALL_PACKAGE -> handleInstallPackage(intent)
            ACTION_UNINSTALL_PACKAGE -> handleUninstallPackage(intent)
            ACTION_UNFREEZE_AND_LAUNCH, ACTION_PUBLIC_UNFREEZE_AND_LAUNCH -> handleUnfreezeAndLaunch(intent)
            ACTION_PUBLIC_FREEZE_ALL -> handlePublicFreezeAll()
            ACTION_FREEZE_ALL_IN_LIST -> handleFreezeAllInList(intent)
            else -> finish()
        }
    }

    private fun handleFinalizeProvision() {
        CoroutineScope(Dispatchers.IO).launch {
            val cfg = prefs.current().bridgePolicy
            if (policyManager.isProfileOwner()) {
                policyManager.finalizeProvisionedProfile(cfg)
            } else {
                prefs.setOnboardingCompleted(true)
                runOnUiThread {
                    Toast.makeText(this@CrossProfileProxyActivity, R.string.provision_finished, Toast.LENGTH_LONG).show()
                }
            }
            finish()
        }
    }

    private fun handleStartProfileService() {
        val app = application as LandianApplication
        app.bindLocalProfileService(
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val landianSvc = ILandianService.Stub.asInterface(service)
                    val cbBinder = intent.getBundleExtra("extra")?.getBinder("callback")
                    if (cbBinder != null && landianSvc != null) {
                        val cb = ILandianServiceCallback.Stub.asInterface(cbBinder)
                        runCatching { cb?.onConnected(landianSvc) }
                    }
                    val data = Intent().apply {
                        putExtra("extra", Bundle().apply { putBinder("service", service) })
                    }
                    setResult(RESULT_OK, data)
                    finish()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            },
            foreground = true,
        )
    }

    private fun handleStartFileShuttle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            finish()
            return
        }
        val app = application as LandianApplication
        app.bindLocalFileShuttleService(
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val shuttle = IFileShuttleService.Stub.asInterface(binder)
                    val cbBinder = intent.getBundleExtra("extra")?.getBinder("callback")
                    val cb = IFileShuttleCallback.Stub.asInterface(cbBinder)
                    runCatching { cb?.onConnected(shuttle) }
                    finish()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            },
        )
    }

    private fun handleSynchronizePolicy(intent: Intent) {
        val raw = intent.getStringExtra(EXTRA_POLICY_JSON)
        CoroutineScope(Dispatchers.IO).launch {
            val cfg = raw?.let { runCatching { json.decodeFromString<BridgePolicyConfig>(it) }.getOrNull() }
                ?: prefs.current().bridgePolicy
            prefs.updateBridgePolicy(cfg)
            if (policyManager.isProfileOwner()) {
                policyManager.applyBridgePolicies(cfg)
            }
            finish()
        }
    }

    private fun handlePanicLockdown() {
        CoroutineScope(Dispatchers.IO).launch {
            if (policyManager.isProfileOwner()) {
                policyManager.executePanicLockdownInWork()
            }
            finish()
        }
    }

    private fun handleInstallPackage(intent: Intent) {
        val apkPath = intent.getStringExtra("apk")
        val splitApks = intent.getStringArrayExtra("split_apks")
        @Suppress("DEPRECATION")
        val directUri: Uri? = intent.getParcelableExtra("direct_install_apk")

        val uris = buildList {
            when {
                directUri != null -> add(directUri)
                !apkPath.isNullOrBlank() -> add(Uri.fromFile(File(apkPath)))
            }
            splitApks?.forEach { add(Uri.fromFile(File(it))) }
        }
        if (uris.isEmpty()) {
            notifyInstallResult(RESULT_CANCELED, "No APK path provided")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val pi = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val sessionId = pi.createSession(params)
                val session = pi.openSession(sessionId)
                uris.forEach { uri ->
                    contentResolver.openInputStream(uri)?.use { input ->
                        session.openWrite(UUID.randomUUID().toString(), 0, -1).use { out ->
                            CrossProfileIntentRouter.pipeStreams(input, out)
                            session.fsync(out)
                        }
                    }
                }
                val callbackIntent = Intent(this@CrossProfileProxyActivity, CrossProfileProxyActivity::class.java).apply {
                    action = ACTION_PACKAGEINSTALLER_CALLBACK
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val piCallback = PendingIntent.getActivity(this@CrossProfileProxyActivity, sessionId, callbackIntent, flags)
                session.commit(piCallback.intentSender)
                session.close()
            } catch (e: Exception) {
                LocalCrashLogger.recordException(this@CrossProfileProxyActivity, "PackageInstaller.install", e)
                notifyInstallResult(RESULT_CANCELED, e.message ?: "Install failed")
            }
        }
    }

    private fun handleUninstallPackage(intent: Intent) {
        val pkg = intent.getStringExtra("package") ?: run {
            notifyInstallResult(RESULT_CANCELED, "Missing package")
            return
        }
        val pi = packageManager.packageInstaller
        val cbIntent = Intent(this, CrossProfileProxyActivity::class.java).apply {
            action = ACTION_PACKAGEINSTALLER_CALLBACK
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pending = PendingIntent.getActivity(this, pkg.hashCode(), cbIntent, flags)
        runCatching { pi.uninstall(pkg, pending.intentSender) }
            .onFailure { notifyInstallResult(RESULT_CANCELED, it.message ?: "Uninstall failed") }
    }

    private fun handlePackageInstallerCallback(intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmIntent: Intent? = intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirmIntent != null) startActivity(confirmIntent)
            }
            PackageInstaller.STATUS_SUCCESS -> notifyInstallResult(RESULT_OK, "OK")
            else -> notifyInstallResult(RESULT_CANCELED, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Failed")
        }
    }

    private fun notifyInstallResult(resultCode: Int, message: String) {
        LandianFileProviderProxy.clearForwardProxy()
        val cbBinder = intent.getBundleExtra("callback")?.getBinder("callback")
        if (cbBinder != null) {
            runCatching { IAppInstallCallback.Stub.asInterface(cbBinder)?.onResult(resultCode, message) }
        }
        finish()
    }

    private fun handleUnfreezeAndLaunch(intent: Intent) {
        val pkg = intent.getStringExtra("packageName") ?: run { finish(); return }
        CoroutineScope(Dispatchers.IO).launch {
            if (!policyManager.isProfileOwner()) {
                val cfg = prefs.current()
                val shouldAutoFreeze = cfg.autoFreezeEnabled && pkg in cfg.autoFreezePackages
                val forward = Intent(ACTION_UNFREEZE_AND_LAUNCH).apply {
                    putExtra("packageName", pkg)
                    putExtra("shouldFreeze", shouldAutoFreeze)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (CrossProfileIntentRouter.routeSigned(this@CrossProfileProxyActivity, forward)) {
                    runCatching { startActivity(forward) }
                }
                finish()
                return@launch
            }

            policyManager.setAppHidden(pkg, false)
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                if (intent.getBooleanExtra("shouldFreeze", false)) {
                    AutoFreezeService.registerApp(pkg)
                    ContextCompat.startForegroundService(
                        this@CrossProfileProxyActivity,
                        Intent(this@CrossProfileProxyActivity, AutoFreezeService::class.java),
                    )
                }
                launch.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                )
                runCatching { startActivity(launch) }
            } else {
                runOnUiThread {
                    Toast.makeText(
                        this@CrossProfileProxyActivity,
                        getString(R.string.launch_app_fail, pkg),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            finish()
        }
    }

    private fun handlePublicFreezeAll() {
        CoroutineScope(Dispatchers.IO).launch {
            if (!policyManager.isProfileOwner()) {
                val list = prefs.current().autoFreezePackages.toTypedArray()
                val forward = Intent(ACTION_FREEZE_ALL_IN_LIST).apply {
                    putExtra("list", list)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (CrossProfileIntentRouter.routeSigned(this@CrossProfileProxyActivity, forward)) {
                    runCatching { startActivity(forward) }
                }
            }
            finish()
        }
    }

    private fun handleFreezeAllInList(intent: Intent) {
        if (policyManager.isProfileOwner()) {
            val pkgs = intent.getStringArrayExtra("list").orEmpty()
            pkgs.forEach { policyManager.setAppHidden(it, true) }
            stopService(Intent(this, AutoFreezeService::class.java))
            Toast.makeText(this, R.string.freeze_all_success, Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
