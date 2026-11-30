package eu.reluxgroup.landian.ipc

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.core.badge.LandianBadgeComposer
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.data.db.TransferRecord
import eu.reluxgroup.landian.core.data.db.TransferStatus
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.BridgeSelfTestSummary
import eu.reluxgroup.landian.core.policy.CrossProfileProbeResult
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.core.policy.SelfTestTrafficLight
import eu.reluxgroup.landian.rust.FilterDiagnosticRecord
import eu.reluxgroup.landian.rust.importFilterDiagnosticsJson
import eu.reluxgroup.landian.provider.CrossProfileDocumentsProvider
import eu.reluxgroup.landian.service.FileShuttleService
import eu.reluxgroup.landian.service.LandianProfileService
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Coroutine-first Hilt singleton orchestrating all cross-profile IPC between Personal ("Privat")
 * and Work ("Arbeit"): app inventory, cloning, freezing, Bridge policies, Panic Lockdown,
 * and File Shuttle 2.0 transfers.
 */
@Singleton
class CrossProfileBridgeClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val policyManager: BridgePolicyManager,
    private val prefs: LandianPreferences,
    private val storeRepository: RustStoreRepository,
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Volatile
    private var localProfileService: ILandianService? = null

    @Volatile
    private var remoteProfileService: ILandianService? = null

    @Volatile
    private var remoteShuttleService: IFileShuttleService? = null

    fun setRemoteProfileService(service: ILandianService?) {
        remoteProfileService = service
    }

    fun isRemoteProfileServiceAlive(): Boolean =
        remoteProfileService?.let { runCatching { it.ping(); true }.getOrDefault(false) } == true

    /**
     * Self-healing lazy binder to Work profile's `ILandianService` via `ILandianServiceCallback`
     * inside a signed `ACTION_START_SERVICE` cross-profile Intent.
     * Works reliably from any Activity, ViewModel, Service, or background WorkManager worker
     * without depending on `startActivityForResult`.
     */
    suspend fun getRemoteProfileService(): ILandianService? = withContext(Dispatchers.IO) {
        remoteProfileService?.takeIf { runCatching { it.ping(); true }.getOrDefault(false) }
            ?.let { return@withContext it }

        if (!eu.reluxgroup.landian.core.security.CrossProfileAuth.isPaired(context)) {
            return@withContext null
        }

        withTimeoutOrNull(6_000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : ILandianServiceCallback.Stub() {
                    override fun onConnected(service: ILandianService?) {
                        if (service != null) {
                            runCatching {
                                service.setStartActivityProxy(
                                    object : IStartActivityProxy.Stub() {
                                        override fun startActivity(intent: Intent?) {
                                            if (intent != null) {
                                                CrossProfileIntentRouter.routeUnsigned(context, intent)
                                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                runCatching { context.startActivity(intent) }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        remoteProfileService = service
                        if (cont.isActive) cont.resume(service)
                    }
                }
                val intent = Intent(CrossProfileProxyActivity.ACTION_START_SERVICE).apply {
                    putExtra("extra", Bundle().apply { putBinder("callback", callback.asBinder()) })
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!CrossProfileIntentRouter.routeSigned(context, intent)) {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                runCatching { context.startActivity(intent) }.onFailure { err ->
                    LocalCrashLogger.recordException(context, "getRemoteProfileService", err)
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private suspend fun getLocalProfileService(): ILandianService? = withContext(Dispatchers.Main) {
        localProfileService?.takeIf { runCatching { it.ping(); true }.getOrDefault(false) }?.let { return@withContext it }
        withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine { cont ->
                val intent = Intent(context, LandianProfileService::class.java)
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val svc = ILandianService.Stub.asInterface(binder)
                        localProfileService = svc
                        if (cont.isActive) cont.resume(svc)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        localProfileService = null
                    }
                }
                val bound = runCatching { context.bindService(intent, conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
                if (!bound && cont.isActive) cont.resume(null)
            }
        }
    }

    suspend fun getRemoteFileShuttle(): IFileShuttleService? = withContext(Dispatchers.IO) {
        remoteShuttleService?.takeIf { runCatching { it.ping(); true }.getOrDefault(false) }?.let { return@withContext it }
        withTimeoutOrNull(5_000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : IFileShuttleCallback.Stub() {
                    override fun onConnected(service: IFileShuttleService?) {
                        remoteShuttleService = service
                        if (cont.isActive) cont.resume(service)
                    }
                }
                val intent = Intent(CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE).apply {
                    putExtra("extra", Bundle().apply { putBinder("callback", callback.asBinder()) })
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val routed = CrossProfileIntentRouter.routeSigned(context, intent) || run {
                    intent.action = CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE_2
                    CrossProfileIntentRouter.routeSigned(context, intent)
                }
                if (!routed) {
                    if (cont.isActive) cont.resume(null)
                    return@suspendCancellableCoroutine
                }
                runCatching { context.startActivity(intent) }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun loadPersonalApps(showSystem: Boolean): List<AppInfoParcel> = withContext(Dispatchers.IO) {
        val svc = getLocalProfileService()
        if (svc != null) {
            withTimeoutOrNull(6_000L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        svc.getApps(
                            object : IGetAppsCallback.Stub() {
                                override fun onAppsLoaded(apps: MutableList<AppInfoParcel>?) {
                                    if (cont.isActive) cont.resume(apps.orEmpty())
                                }
                            },
                            showSystem,
                        )
                    }.onFailure { if (cont.isActive) cont.resume(emptyList()) }
                }
            }.orEmpty()
        } else {
            loadLocalAppsFallback(showSystem)
        }
    }

    private fun loadLocalAppsFallback(showSystem: Boolean): List<AppInfoParcel> {
        val pm = context.packageManager
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
        return runCatching { pm.getInstalledApplications(flags) }.getOrDefault(emptyList())
            .asSequence()
            .filter { it.packageName != context.packageName }
            .filter {
                val isSys = (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                showSystem || !isSys || pm.getLaunchIntentForPackage(it.packageName) != null
            }
            .map {
                AppInfoParcel.from(
                    it,
                    runCatching { it.loadLabel(pm).toString() }.getOrDefault(it.packageName),
                    false,
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    suspend fun loadWorkApps(showSystem: Boolean): List<AppInfoParcel> = withContext(Dispatchers.IO) {
        val svc = getRemoteProfileService() ?: return@withContext emptyList()
        withTimeoutOrNull(6_000L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    svc.getApps(
                        object : IGetAppsCallback.Stub() {
                            override fun onAppsLoaded(apps: MutableList<AppInfoParcel>?) {
                                if (cont.isActive) cont.resume(apps.orEmpty())
                            }
                        },
                        showSystem,
                    )
                }.onFailure { if (cont.isActive) cont.resume(emptyList()) }
            }
        }.orEmpty()
    }

    suspend fun loadAppIconBitmap(packageName: String, fromWork: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        if (!fromWork) {
            return@withContext runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                LandianBadgeComposer.drawableToBitmap(info.loadUnbadgedIcon(context.packageManager), 128)
            }.getOrNull()
        }
        val svc = getRemoteProfileService() ?: return@withContext null
        withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                val stubInfo = AppInfoParcel(packageName, packageName, "")
                runCatching {
                    svc.loadIcon(
                        stubInfo,
                        object : ILoadIconCallback.Stub() {
                            override fun onIconLoaded(icon: Bitmap?) {
                                if (cont.isActive) cont.resume(icon)
                            }
                        },
                    )
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    suspend fun cloneAppToWork(app: AppInfoParcel): Result<String> = withContext(Dispatchers.IO) {
        val svc = getRemoteProfileService()
            ?: return@withContext Result.failure(IllegalStateException("Work profile service not connected"))
        val outcome: Pair<Int, String> = withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine<Pair<Int, String>> { cont ->
                runCatching {
                    svc.cloneOrInstallApp(
                        app,
                        object : IAppInstallCallback.Stub() {
                            override fun onResult(resultCode: Int, message: String?) {
                                if (cont.isActive) cont.resume(resultCode to (message ?: ""))
                            }
                        },
                    )
                }.onFailure { err ->
                    if (cont.isActive) cont.resume(Activity.RESULT_CANCELED to (err.message ?: "Error"))
                }
            }
        } ?: return@withContext Result.failure(IllegalStateException("Clone timed out"))

        if (outcome.first == Activity.RESULT_OK) {
            Result.success(outcome.second)
        } else {
            Result.failure(IllegalStateException(outcome.second.ifBlank { "Install canceled" }))
        }
    }

    suspend fun uninstallWorkApp(app: AppInfoParcel): Result<Unit> = withContext(Dispatchers.IO) {
        val svc = getRemoteProfileService() ?: return@withContext Result.failure(IllegalStateException("Work profile offline"))
        val ok = withTimeoutOrNull(20_000L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    svc.uninstallApp(
                        app,
                        object : IAppInstallCallback.Stub() {
                            override fun onResult(resultCode: Int, message: String?) {
                                if (cont.isActive) cont.resume(resultCode == Activity.RESULT_OK)
                            }
                        },
                    )
                }.onFailure { if (cont.isActive) cont.resume(false) }
            }
        } == true
        if (ok) Result.success(Unit) else Result.failure(IllegalStateException("Uninstall canceled"))
    }

    suspend fun freezeWorkApp(packageName: String) = withContext(Dispatchers.IO) {
        runCatching { getRemoteProfileService()?.freezeApp(packageName) }
    }

    suspend fun unfreezeWorkApp(packageName: String) = withContext(Dispatchers.IO) {
        runCatching { getRemoteProfileService()?.unfreezeApp(packageName) }
    }

    suspend fun freezeWorkApps(packages: List<String>) = withContext(Dispatchers.IO) {
        if (packages.isEmpty()) return@withContext
        val svc = getRemoteProfileService()
        if (svc != null) {
            runCatching { svc.freezeApps(packages.toMutableList()) }
        } else {
            val intent = Intent(CrossProfileProxyActivity.ACTION_FREEZE_ALL_IN_LIST).apply {
                putExtra("list", packages.toTypedArray())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (CrossProfileIntentRouter.routeSigned(context, intent)) {
                runCatching { context.startActivity(intent) }
            }
        }
    }

    suspend fun unfreezeWorkApps(packages: List<String>) = withContext(Dispatchers.IO) {
        if (packages.isEmpty()) return@withContext
        runCatching { getRemoteProfileService()?.unfreezeApps(packages.toMutableList()) }
    }

    fun launchUnfreezeWorkApp(packageName: String) {
        val intent = Intent(CrossProfileProxyActivity.ACTION_PUBLIC_UNFREEZE_AND_LAUNCH).apply {
            component = ComponentName(context, CrossProfileProxyActivity::class.java)
            putExtra("packageName", packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * Persists and applies Bridge policies both locally and inside the Work profile Profile Owner.
     */
    suspend fun applyBridgePolicy(config: BridgePolicyConfig): PolicyResult<Unit> = withContext(Dispatchers.IO) {
        prefs.updateBridgePolicy(config)
        val encoded = json.encodeToString(config)

        if (policyManager.isProfileOwner()) {
            return@withContext when (val r = policyManager.applyBridgePolicies(config)) {
                is PolicyResult.Success -> PolicyResult.Success(Unit)
                is PolicyResult.NotProfileOwner -> r
                is PolicyResult.OemRestricted -> r
                is PolicyResult.Error -> r
            }
        }

        val remote = getRemoteProfileService()
        if (remote != null) {
            return@withContext runCatching {
                remote.applyBridgePolicyJson(encoded)
                PolicyResult.Success(Unit)
            }.getOrElse { err ->
                LocalCrashLogger.recordException(context, "applyBridgePolicy.remote", err)
                PolicyResult.Error(err.message ?: "Remote policy sync failed", err)
            }
        }

        // Cross-profile intent trampoline fallback when service isn't currently bound
        val syncIntent = Intent(CrossProfileProxyActivity.ACTION_SYNCHRONIZE_POLICY).apply {
            putExtra(CrossProfileProxyActivity.EXTRA_POLICY_JSON, encoded)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return@withContext if (CrossProfileIntentRouter.routeSigned(context, syncIntent)) {
            runCatching { context.startActivity(syncIntent) }
            PolicyResult.Success(Unit)
        } else {
            PolicyResult.NotProfileOwner("Work profile not yet provisioned")
        }
    }

    /**
     * Panic Lockdown: seals all Bridge rules to ISOLATED, tries to pause Work profile, and freezes all Work apps.
     */
    suspend fun triggerPanicLockdown(): PolicyResult<Unit> = withContext(Dispatchers.IO) {
        val isolated = BridgePolicyConfig.fromPreset(BridgePreset.ISOLATED)
        prefs.updateBridgePolicy(isolated)
        val remote = getRemoteProfileService()
        if (remote != null) {
            runCatching { remote.triggerPanicLockdown() }
        } else {
            val intent = Intent(CrossProfileProxyActivity.ACTION_PANIC_LOCKDOWN).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (CrossProfileIntentRouter.routeSigned(context, intent)) {
                runCatching { context.startActivity(intent) }
            }
        }
        policyManager.trySetWorkProfilePaused(true)
        PolicyResult.Success(Unit)
    }

    /**
     * Pauses Work profile via Quiet Mode when Android permits, otherwise freezes non-exempt Work apps.
     */
    suspend fun pauseWorkOrFreezeFallback(exemptPackages: Set<String> = emptySet()): PolicyResult<String> =
        withContext(Dispatchers.IO) {
            when (val quietResult = policyManager.trySetWorkProfilePaused(true)) {
                is PolicyResult.Success -> PolicyResult.Success("quiet_mode")
                else -> {
                    val workApps = loadWorkApps(showSystem = false)
                        .filterNot { it.packageName in exemptPackages || it.isHidden }
                        .map { it.packageName }
                    freezeWorkApps(workApps)
                    PolicyResult.Success("freeze_fallback:${workApps.size}")
                }
            }
        }

    suspend fun resumeWorkOrUnfreezeFallback(): PolicyResult<String> = withContext(Dispatchers.IO) {
        val quietResult = policyManager.trySetWorkProfilePaused(false)
        val frozenApps = loadWorkApps(showSystem = false).filter { it.isHidden }.map { it.packageName }
        if (frozenApps.isNotEmpty()) unfreezeWorkApps(frozenApps)
        if (quietResult is PolicyResult.Success) {
            PolicyResult.Success("resumed_quiet_mode")
        } else {
            PolicyResult.Success("unfroze:${frozenApps.size}")
        }
    }

    suspend fun reapplyCurrentBridgePolicies(): PolicyResult<Unit> = withContext(Dispatchers.IO) {
        applyBridgePolicy(prefs.current().bridgePolicy)
    }

    suspend fun runFullBridgeSelfTest(): BridgeSelfTestSummary = withContext(Dispatchers.IO) {
        val personalLabel = context.getString(eu.reluxgroup.landian.R.string.profile_personal)
        val personalProbes = policyManager.runCrossProfileSelfTest(personalLabel)

        val remote = getRemoteProfileService()
        val workReachable = remote != null || policyManager.isProfileOwner()

        val workProbes: List<CrossProfileProbeResult> = when {
            remote != null -> runCatching {
                json.decodeFromString<List<CrossProfileProbeResult>>(remote.runCrossProfileSelfTestJson())
            }.getOrDefault(emptyList())
            policyManager.isProfileOwner() ->
                policyManager.runCrossProfileSelfTest(context.getString(eu.reluxgroup.landian.R.string.profile_work))
            else -> emptyList()
        }

        val filterDiagnostics: List<FilterDiagnosticRecord> = when {
            remote != null -> runCatching {
                importFilterDiagnosticsJson(remote.getFilterDiagnosticsJson())
            }.getOrDefault(emptyList())
            policyManager.isProfileOwner() -> storeRepository.listFilterDiagnostics()
            else -> emptyList()
        }

        val allProbes = personalProbes + workProbes
        val foundCount = allProbes.count { it.forwarderFound }
        val failedFilters = filterDiagnostics.count { !it.active }

        val light = when {
            workReachable &&
                personalProbes.isNotEmpty() &&
                workProbes.isNotEmpty() &&
                foundCount == allProbes.size &&
                failedFilters == 0 -> SelfTestTrafficLight.GREEN
            foundCount > 0 || (filterDiagnostics.isNotEmpty() && failedFilters < filterDiagnostics.size) ->
                SelfTestTrafficLight.AMBER
            else -> SelfTestTrafficLight.RED
        }

        BridgeSelfTestSummary(
            trafficLight = light,
            personalProbes = personalProbes,
            workProbes = workProbes,
            filterDiagnostics = filterDiagnostics,
            workProfileReachable = workReachable,
        )
    }

    /**
     * Reads Personal contacts (READ_CONTACTS), serializes via Rust (`serializeContactsJson`),
     * streams via ParcelFileDescriptor pipe to Work's `LandianProfileService`, and writes them into
     * the local `"Landian"` account via Rust's `computeContactsDiff`.
     */
    suspend fun syncPersonalContactsToWork(
        allowedLabels: List<String>,
    ): eu.reluxgroup.landian.core.contacts.ContactSyncSummary = withContext(Dispatchers.IO) {
        if (!eu.reluxgroup.landian.core.contacts.PersonalContactsReader.hasReadPermission(context)) {
            return@withContext eu.reluxgroup.landian.core.contacts.ContactSyncSummary(
                error = context.getString(eu.reluxgroup.landian.R.string.contacts_perm_missing),
            )
        }
        if (!eu.reluxgroup.landian.core.security.CrossProfileAuth.isPaired(context)) {
            return@withContext eu.reluxgroup.landian.core.contacts.ContactSyncSummary(
                error = context.getString(eu.reluxgroup.landian.R.string.contacts_ipc_not_paired),
            )
        }
        val remote = getRemoteProfileService()
            ?: return@withContext eu.reluxgroup.landian.core.contacts.ContactSyncSummary(
                error = context.getString(eu.reluxgroup.landian.R.string.contacts_work_service_unavailable),
            )

        return@withContext try {
            val personalContacts = eu.reluxgroup.landian.core.contacts.PersonalContactsReader
                .readAllPersonalContacts(context)
            val payloadBytes = eu.reluxgroup.landian.rust.serializeContactsJson(personalContacts)
                .toByteArray(Charsets.UTF_8)

            val pipe = ParcelFileDescriptor.createPipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]

            val writerThread = Thread {
                runCatching {
                    writeEnd.use { fd ->
                        FileOutputStream(fd.fileDescriptor).use { out ->
                            out.write(payloadBytes)
                            out.flush()
                        }
                    }
                }
            }.apply { start() }

            val resultJson = readEnd.use { rd ->
                remote.syncContactsFromPfd(rd, allowedLabels)
            }
            writerThread.join(10_000L)

            val summary = runCatching {
                json.decodeFromString<eu.reluxgroup.landian.core.contacts.ContactSyncSummary>(resultJson)
            }.getOrElse {
                eu.reluxgroup.landian.core.contacts.ContactSyncSummary(error = it.message ?: "Parse error")
            }

            if (summary.error.isBlank()) {
                prefs.setContactSyncLastTimestamp(System.currentTimeMillis())
            }
            summary
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "syncPersonalContactsToWork", e)
            eu.reluxgroup.landian.core.contacts.ContactSyncSummary(error = e.message ?: "Transfer failed")
        }
    }

    suspend fun collectFullDiagnostics(): String = withContext(Dispatchers.IO) {
        val config = prefs.current().bridgePolicy
        val localReport = policyManager.buildDiagnosticsReport(config)
        val remoteReport = runCatching { getRemoteProfileService()?.collectDiagnosticsReport() }.getOrNull()
        val selfTest = runFullBridgeSelfTest()
        buildString {
            appendLine(localReport)
            appendLine()
            appendLine("=== Cross-Profile Self-Test (${selfTest.trafficLight}) ===")
            (selfTest.personalProbes + selfTest.workProbes).forEach { p ->
                val mark = if (p.forwarderFound) "OK" else "MISSING"
                val openableTag = if (p.openable) " [OPENABLE]" else ""
                appendLine("[$mark] ${p.profile} | ${p.action}$openableTag (${p.mimeType}) -> ${p.forwarderComponent.ifBlank { "none" }}")
            }
            if (selfTest.filterDiagnostics.isNotEmpty()) {
                appendLine()
                appendLine("=== Per-Filter Policy Results ===")
                selfTest.filterDiagnostics.forEach { f ->
                    val status = if (f.active) "ACTIVE" else "FAILED (${f.reason})"
                    appendLine("• ${f.ruleId}: $status")
                }
            }
            if (!remoteReport.isNullOrBlank()) {
                appendLine()
                appendLine("=== Work Profile (Profile Owner Live State) ===")
                appendLine(remoteReport)
            }
        }
    }

    // -------------------------------------------------------------------------
    // File Shuttle 2.0 Operations
    // -------------------------------------------------------------------------
    fun listLocalFiles(dirPath: String): List<FileEntryParcel> {
        val root = Environment.getExternalStorageDirectory()
        val dir = if (dirPath.isBlank()) root else File(dirPath)
        val children = dir.listFiles() ?: return emptyList()
        return children
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .map { f ->
                val mime = if (f.isDirectory) {
                    android.provider.DocumentsContract.Document.MIME_TYPE_DIR
                } else {
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
                        ?: "application/octet-stream"
                }
                FileEntryParcel(
                    documentId = f.absolutePath,
                    displayName = f.name,
                    absolutePath = f.absolutePath,
                    mimeType = mime,
                    sizeBytes = if (f.isDirectory) 0L else f.length(),
                    lastModified = f.lastModified(),
                    isDirectory = f.isDirectory,
                    flags = 0,
                )
            }
    }

    suspend fun listRemoteFiles(dirPath: String): List<FileEntryParcel> = withContext(Dispatchers.IO) {
        val shuttle = getRemoteFileShuttle() ?: return@withContext emptyList()
        val path = dirPath.ifBlank { CrossProfileDocumentsProvider.DUMMY_ROOT }
        runCatching { shuttle.listFiles(path).orEmpty() }.getOrDefault(emptyList())
    }

    suspend fun transferFile(
        sourcePath: String,
        targetDirPath: String,
        direction: TransferDirection,
        isMove: Boolean,
        onProgress: (Float) -> Unit = {},
    ): Result<TransferRecord> = withContext(Dispatchers.IO) {
        val fileName = File(sourcePath).name
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val shuttle = getRemoteFileShuttle()
            ?: return@withContext Result.failure(IllegalStateException("Other profile File Shuttle unavailable"))

        val recordId = storeRepository.insert(
            TransferRecord(
                fileName = fileName,
                sourcePath = sourcePath,
                targetPath = targetDirPath,
                mimeType = mime,
                sizeBytes = if (direction == TransferDirection.PERSONAL_TO_WORK) File(sourcePath).length() else 0L,
                direction = direction.name,
                isMove = isMove,
                status = TransferStatus.IN_PROGRESS.name,
            ),
        )

        return@withContext try {
            val finalTargetPath: String
            var blake3Hex = ""
            var transferredBytes = 0L
            if (direction == TransferDirection.PERSONAL_TO_WORK) {
                val srcFile = File(sourcePath)
                require(srcFile.exists() && srcFile.isFile) { "Source file not found: $sourcePath" }
                val remoteDir = targetDirPath.ifBlank { shuttle.ensureLandianDownloadDir() }
                val createdPath = shuttle.createFile(remoteDir, mime, srcFile.name)
                    ?: error("Could not create destination file in Work")
                finalTargetPath = createdPath
                val totalSize = srcFile.length().coerceAtLeast(1L)
                val remoteFd = shuttle.openFile(createdPath, "w") ?: error("Could not open remote file for writing")
                remoteFd.use { pfd ->
                    FileInputStream(srcFile).use { input ->
                        FileOutputStream(pfd.fileDescriptor).use { output ->
                            val (bytes, hash) = CrossProfileIntentRouter.pipeStreamsWithBlake3(input, output) { copied ->
                                onProgress((copied.toFloat() / totalSize).coerceIn(0f, 1f))
                            }
                            transferredBytes = bytes
                            blake3Hex = hash
                        }
                    }
                }
                if (isMove) srcFile.delete()
                shuttle.notifyIncomingTransfer(srcFile.name, createdPath, mime)
            } else {
                val meta = shuttle.getFileMeta(sourcePath)
                val totalSize = (meta?.sizeBytes ?: 1L).coerceAtLeast(1L)
                val localDir = File(
                    targetDirPath.ifBlank {
                        File(Environment.getExternalStorageDirectory(), FileShuttleService.LANDIAN_FOLDER_RELATIVE).absolutePath
                    },
                ).apply { mkdirs() }
                var dstFile = File(localDir, fileName)
                var idx = 1
                while (dstFile.exists()) {
                    val base = fileName.substringBeforeLast('.')
                    val suffix = if (fileName.contains('.')) ".${fileName.substringAfterLast('.')}" else ""
                    dstFile = File(localDir, "$base ($idx)$suffix")
                    idx++
                }
                finalTargetPath = dstFile.absolutePath
                val stagingFile = File(context.cacheDir, "landian_stage_${System.currentTimeMillis()}_${dstFile.name}")
                try {
                    val remoteFd = shuttle.openFile(sourcePath, "r") ?: error("Could not read file from Work")
                    remoteFd.use { pfd ->
                        FileInputStream(pfd.fileDescriptor).use { input ->
                            FileOutputStream(stagingFile).use { output ->
                                CrossProfileIntentRouter.pipeStreamsWithBlake3(input, output) { copied ->
                                    onProgress(((copied.toFloat() / totalSize) * 0.7f).coerceIn(0f, 0.7f))
                                }
                            }
                        }
                    }
                    // Finalize with Rust resumable chunked copy + BLAKE3 verification
                    val rustRes = eu.reluxgroup.landian.rust.copyFileChunkedResumable(
                        sourcePath = stagingFile.absolutePath,
                        destPath = dstFile.absolutePath,
                        chunkSizeBytes = 256u * 1024u,
                        verifySourceChecksum = true,
                        callback = object : eu.reluxgroup.landian.rust.TransferProgressCallback {
                            override fun onProgress(bytesCopied: ULong, totalBytes: ULong) {
                                val frac = if (totalBytes > 0uL) bytesCopied.toFloat() / totalBytes.toFloat() else 1f
                                onProgress((0.7f + frac * 0.3f).coerceIn(0f, 1f))
                            }
                            override fun isCancelled(): Boolean = false
                        },
                    )
                    transferredBytes = rustRes.bytesCopied.toLong()
                    blake3Hex = rustRes.blake3Hex
                } finally {
                    stagingFile.delete()
                }
                if (isMove) shuttle.deleteFile(sourcePath)
                CrossProfileIntentRouter.showIncomingTransferNotification(context, dstFile.name, dstFile, mime)
            }

            onProgress(1f)
            storeRepository.updateStatus(
                id = recordId,
                status = TransferStatus.COMPLETED.name,
                targetPath = finalTargetPath,
                blake3Hex = blake3Hex,
                transferredBytes = transferredBytes,
            )
            val completed = TransferRecord(
                id = recordId,
                fileName = fileName,
                sourcePath = sourcePath,
                targetPath = finalTargetPath,
                mimeType = mime,
                sizeBytes = transferredBytes.coerceAtLeast(
                    File(if (direction == TransferDirection.PERSONAL_TO_WORK) sourcePath else finalTargetPath).length(),
                ),
                direction = direction.name,
                isMove = isMove,
                status = TransferStatus.COMPLETED.name,
                blake3Hex = blake3Hex,
            )
            Result.success(completed)
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "transferFile:$fileName", e)
            storeRepository.updateStatus(recordId, TransferStatus.FAILED.name, targetDirPath, e.message)
            Result.failure(e)
        }
    }

    suspend fun pushClipboardToOtherProfile(text: String): Boolean = withContext(Dispatchers.IO) {
        val shuttle = getRemoteFileShuttle() ?: return@withContext false
        runCatching { shuttle.setClipboardText(text); true }.getOrDefault(false)
    }

    suspend fun pullClipboardFromOtherProfile(): String? = withContext(Dispatchers.IO) {
        val shuttle = getRemoteFileShuttle() ?: return@withContext null
        runCatching { shuttle.getClipboardText() }.getOrNull()
    }

    fun applyDocumentsProviderEnabled(enabled: Boolean) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, CrossProfileDocumentsProvider::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
