package eu.reluxgroup.landian.core.policy

import android.app.admin.DevicePolicyManager
import android.app.admin.PackagePolicy
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.oem.OemCompatibilityChecker
import eu.reluxgroup.landian.receiver.LandianDeviceAdminReceiver
import eu.reluxgroup.landian.rust.FilterDiagnosticRecord
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import eu.reluxgroup.landian.ui.MainActivity
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CrossProfileProbeResult(
    val profile: String,
    val action: String,
    val mimeType: String,
    val openable: Boolean,
    val forwarderFound: Boolean,
    val forwarderComponent: String = "",
)

enum class SelfTestTrafficLight {
    GREEN,
    AMBER,
    RED,
}

data class BridgeSelfTestSummary(
    val trafficLight: SelfTestTrafficLight,
    val personalProbes: List<CrossProfileProbeResult>,
    val workProbes: List<CrossProfileProbeResult>,
    val filterDiagnostics: List<FilterDiagnosticRecord>,
    val workProfileReachable: Boolean,
)

/**
 * Centralized Android Enterprise / DevicePolicyManager controller for Landian.
 * Every policy call flows through this class with comprehensive error handling and OEM resilience.
 */
@Singleton
class BridgePolicyManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dpm: DevicePolicyManager?
        get() = context.getSystemService(DevicePolicyManager::class.java)

    private val userManager: UserManager?
        get() = context.getSystemService(UserManager::class.java)

    val adminComponent: ComponentName
        get() = ComponentName(context.applicationContext, LandianDeviceAdminReceiver::class.java)

    fun isProfileOwner(): Boolean = runCatching {
        dpm?.isProfileOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun findWorkProfileHandle(): UserHandle? = runCatching {
        val um = userManager ?: return null
        val self = android.os.Process.myUserHandle()
        um.userProfiles.firstOrNull { it != self }
    }.getOrNull()

    fun hasAnyWorkProfile(): Boolean = findWorkProfileHandle() != null

    fun isWorkProfileQuietModeEnabled(): Boolean = runCatching {
        val handle = findWorkProfileHandle() ?: return false
        userManager?.isQuietModeEnabled(handle) == true
    }.getOrDefault(false)

    fun isShelterInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo("net.typeblog.shelter", 0)
        true
    }.getOrDefault(false)

    /**
     * Checks whether Landian itself controls an active Work Profile on this device.
     */
    fun isLandianWorkProfileActive(): Boolean {
        if (isProfileOwner()) return true
        val probe = Intent(CrossProfileProxyActivity.ACTION_TRY_START_SERVICE)
        val matches = runCatching {
            context.packageManager.queryIntentActivities(probe, 0)
        }.getOrDefault(emptyList())
        return matches.any { it.activityInfo.packageName != context.packageName }
    }

    /**
     * Builds the Android Enterprise managed profile provisioning Intent and embeds the freshly
     * generated 256-bit IPC pairing key exclusively inside EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
     * (zero Trust-on-First-Use).
     */
    fun createProvisioningIntent(): Intent {
        val adminExtras = eu.reluxgroup.landian.core.security.CrossProfileAuth
            .prepareProvisioningAdminExtras(context)
        return Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, adminComponent)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, adminExtras)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, false)
            putExtra(DevicePolicyManager.EXTRA_PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED, false)
        }
    }

    /**
     * Finalizes newly provisioned Work Profile: names it "Arbeit"/"Work", hides Landian's Work launcher icon,
     * enables the profile, clears restrictive install flags, and applies initial Bridge policies.
     */
    fun finalizeProvisionedProfile(config: BridgePolicyConfig): PolicyResult<Unit> {
        val manager = dpm ?: return PolicyResult.Error("DevicePolicyManager unavailable")
        if (!isProfileOwner()) {
            return PolicyResult.NotProfileOwner("Must be invoked inside the Work profile")
        }
        return try {
            runCatching {
                manager.setProfileName(adminComponent, context.getString(R.string.profile_work))
            }
            // Hide Landian launcher icon inside Work profile (managed from Personal)
            runCatching {
                context.packageManager.setComponentEnabledSetting(
                    ComponentName(context.applicationContext, MainActivity::class.java),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            enforceBaseUserRestrictions(manager)
            applyBridgePolicies(config)
            manager.setProfileEnabled(adminComponent)
            PolicyResult.Success(Unit)
        } catch (e: SecurityException) {
            LocalCrashLogger.recordException(context, "BridgePolicyManager.finalize", e)
            PolicyResult.OemRestricted("OEM restricted profile finalization: ${e.message}")
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "BridgePolicyManager.finalize", e)
            PolicyResult.Error("Provisioning finalization failed: ${e.message}", e)
        }
    }

    private fun enforceBaseUserRestrictions(manager: DevicePolicyManager) {
        runCatching { manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_APPS) }
        runCatching { manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES) }
        runCatching { manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_UNINSTALL_APPS) }
        runCatching { manager.addUserRestriction(adminComponent, UserManager.ALLOW_PARENT_PROFILE_APP_LINKING) }
        // Ensure Work profile is marked setup-complete so Work apps appear in Multitask / Recents
        // (critical when profile was provisioned via ADB or third-party DPC migration).
        runCatching {
            @Suppress("DEPRECATION")
            manager.setSecureSetting(adminComponent, "user_setup_complete", "1")
        }
    }

    /**
     * Applies ALL Bridge policies cleanly inside the Work profile (Profile Owner):
     * 1) Internal Landian cross-profile IPC intent filters (always kept active)
     * 2) Bidirectional user-facing intent filters (FLAG_PARENT_CAN_ACCESS_MANAGED | FLAG_MANAGED_CAN_ACCESS_PARENT)
     * 3) Copy/Paste restriction (DISALLOW_CROSS_PROFILE_COPY_PASTE)
     * 4) Contacts & Caller-ID visibility (legacy + Android 14+ PackagePolicy APIs)
     * 5) Cross-profile packages (Android 11+)
     */
    fun applyBridgePolicies(config: BridgePolicyConfig): PolicyResult<Int> {
        val manager = dpm ?: return PolicyResult.Error("DevicePolicyManager unavailable")
        if (!isProfileOwner()) {
            return PolicyResult.NotProfileOwner("Not profile owner in current user")
        }
        return try {
            enforceBaseUserRestrictions(manager)
            manager.clearCrossProfileIntentFilters(adminComponent)
            registerInternalIpcFilters(manager)

            val bidirectionalFlags = DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED or
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT

            val nowMs = System.currentTimeMillis()
            val filterEntries = buildBridgeIntentFilterEntries(config)
            val diagnosticEntries = mutableListOf<FilterDiagnosticRecord>()
            var appliedCount = 0
            for ((spec, filter) in filterEntries) {
                val res = runCatching {
                    manager.addCrossProfileIntentFilter(adminComponent, filter, bidirectionalFlags)
                }
                if (res.isSuccess) {
                    appliedCount++
                    diagnosticEntries.add(
                        FilterDiagnosticRecord(
                            ruleId = spec.ruleId,
                            action = spec.action,
                            active = true,
                            reason = "",
                            checkedAtEpochMs = nowMs,
                        ),
                    )
                } else {
                    val reason = res.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
                        ?: "Unknown error"
                    LocalCrashLogger.recordWarning(context, "BridgeFilter", "Failed filter ${spec.ruleId}: $reason")
                    diagnosticEntries.add(
                        FilterDiagnosticRecord(
                            ruleId = spec.ruleId,
                            action = spec.action,
                            active = false,
                            reason = reason,
                            checkedAtEpochMs = nowMs,
                        ),
                    )
                }
            }
            RustStoreRepository.getInstance(context).saveFilterDiagnostics(diagnosticEntries)

            // Copy / Paste policy
            runCatching {
                if (config.allowCrossProfileCopyPaste) {
                    manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE)
                } else {
                    manager.addUserRestriction(adminComponent, UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE)
                }
            }.onFailure { err ->
                LocalCrashLogger.recordWarning(context, "CopyPastePolicy", err.message ?: "Restricted")
            }

            // Contacts & Caller-ID visibility (legacy + Android 14+ PackagePolicy API)
            applyContactsAndCallerIdPolicies(manager, config)

            // Cross-profile packages (Android 11+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    manager.setCrossProfilePackages(adminComponent, config.crossProfilePackages)
                }.onFailure { err ->
                    LocalCrashLogger.recordWarning(context, "CrossProfilePackages", err.message ?: "Failed")
                }
            }

            manager.setProfileEnabled(adminComponent)
            PolicyResult.Success(appliedCount)
        } catch (e: SecurityException) {
            LocalCrashLogger.recordException(context, "BridgePolicyManager.applyBridge", e)
            PolicyResult.OemRestricted("OEM blocked policy update: ${e.message}")
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "BridgePolicyManager.applyBridge", e)
            PolicyResult.Error("Policy update failed: ${e.message}", e)
        }
    }

    private fun applyContactsAndCallerIdPolicies(
        manager: DevicePolicyManager,
        config: BridgePolicyConfig,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+ PackagePolicy APIs (supersedes deprecated boolean methods)
            runCatching {
                val contactsPolicy = if (config.allowContactsSearch) {
                    PackagePolicy(PackagePolicy.PACKAGE_POLICY_BLOCKLIST, emptySet())
                } else {
                    PackagePolicy(PackagePolicy.PACKAGE_POLICY_ALLOWLIST, emptySet())
                }
                manager.setManagedProfileContactsAccessPolicy(contactsPolicy)
            }.onFailure {
                // Fallback for OEM builds with incomplete API 34 DPC support
                @Suppress("DEPRECATION")
                runCatching {
                    manager.setCrossProfileContactsSearchDisabled(adminComponent, !config.allowContactsSearch)
                }
            }

            runCatching {
                val callerIdPolicy = if (config.allowCallerId) {
                    PackagePolicy(PackagePolicy.PACKAGE_POLICY_BLOCKLIST, emptySet())
                } else {
                    PackagePolicy(PackagePolicy.PACKAGE_POLICY_ALLOWLIST, emptySet())
                }
                manager.setManagedProfileCallerIdAccessPolicy(callerIdPolicy)
            }.onFailure {
                @Suppress("DEPRECATION")
                runCatching {
                    manager.setCrossProfileCallerIdDisabled(adminComponent, !config.allowCallerId)
                }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.setCrossProfileContactsSearchDisabled(adminComponent, !config.allowContactsSearch)
            }
            @Suppress("DEPRECATION")
            runCatching {
                manager.setCrossProfileCallerIdDisabled(adminComponent, !config.allowCallerId)
            }
        }
    }

    private fun registerInternalIpcFilters(manager: DevicePolicyManager) {
        val parentToWork = DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
        val workToParent = DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED

        val toWorkActions = listOf(
            CrossProfileProxyActivity.ACTION_START_SERVICE,
            CrossProfileProxyActivity.ACTION_TRY_START_SERVICE,
            CrossProfileProxyActivity.ACTION_UNFREEZE_AND_LAUNCH,
            CrossProfileProxyActivity.ACTION_FREEZE_ALL_IN_LIST,
            CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE,
            CrossProfileProxyActivity.ACTION_SYNCHRONIZE_POLICY,
            CrossProfileProxyActivity.ACTION_INSTALL_PACKAGE,
            CrossProfileProxyActivity.ACTION_UNINSTALL_PACKAGE,
            CrossProfileProxyActivity.ACTION_DELIVER_SHARED_FILE,
            CrossProfileProxyActivity.ACTION_PANIC_LOCKDOWN,
            eu.reluxgroup.landian.ui.ConfirmRepairActivity.ACTION_REQUEST_REPAIR,
        )
        for (action in toWorkActions) {
            manager.addCrossProfileIntentFilter(adminComponent, IntentFilter(action), parentToWork)
        }

        val toParentActions = listOf(
            CrossProfileProxyActivity.ACTION_PUBLIC_FREEZE_ALL,
            CrossProfileProxyActivity.ACTION_FINALIZE_PROVISION,
            CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE_2,
            CrossProfileProxyActivity.ACTION_DELIVER_SHARED_FILE,
        )
        for (action in toParentActions) {
            manager.addCrossProfileIntentFilter(adminComponent, IntentFilter(action), workToParent)
        }
    }

    /**
     * Converts Rust's `bridgeRequiredIntentSpecs` into Android `IntentFilter` objects.
     * All rule & MIME policy logic lives in `landian-core` (Rust).
     */
    internal fun buildBridgeIntentFilters(config: BridgePolicyConfig): List<IntentFilter> =
        buildBridgeIntentFilterEntries(config).map { it.second }

    internal fun buildBridgeIntentFilterEntries(
        config: BridgePolicyConfig,
    ): List<Pair<eu.reluxgroup.landian.rust.BridgeIntentSpec, IntentFilter>> {
        val specs = eu.reluxgroup.landian.rust.bridgeRequiredIntentSpecs(config.toRust())
        return specs.map { spec ->
            val filter = IntentFilter(spec.action).apply {
                for (category in spec.categories) {
                    addCategory(category)
                }
                for (mime in spec.mimeTypes) {
                    runCatching { addDataType(mime) }
                }
                for (scheme in spec.dataSchemes) {
                    addDataScheme(scheme)
                }
            }
            spec to filter
        }
    }

    /**
     * Probes PackageManager in the current profile to verify whether Android's cross-profile
     * IntentForwarderActivity appears for GET_CONTENT, OPEN_DOCUMENT, and SEND (image/* and */*).
     */
    fun runCrossProfileSelfTest(profileLabel: String): List<CrossProfileProbeResult> {
        data class ProbeSpec(val action: String, val mime: String, val openable: Boolean)

        val probes = listOf(
            ProbeSpec(Intent.ACTION_GET_CONTENT, "image/*", true),
            ProbeSpec(Intent.ACTION_GET_CONTENT, "*/*", true),
            ProbeSpec(Intent.ACTION_OPEN_DOCUMENT, "image/*", true),
            ProbeSpec(Intent.ACTION_OPEN_DOCUMENT, "*/*", true),
            ProbeSpec(Intent.ACTION_SEND, "image/*", false),
            ProbeSpec(Intent.ACTION_SEND, "*/*", false),
        )
        val pm = context.packageManager

        return probes.map { spec ->
            val intent = Intent(spec.action).apply {
                type = spec.mime
                if (spec.openable) addCategory(Intent.CATEGORY_OPENABLE)
            }
            val matches = runCatching {
                val defaultMatches = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                val allMatches = pm.queryIntentActivities(intent, 0)
                (defaultMatches + allMatches).distinctBy { "${it.activityInfo.packageName}/${it.activityInfo.name}" }
            }.getOrDefault(emptyList())

            val forwarder = matches.firstOrNull { info ->
                val cls = info.activityInfo.name.orEmpty()
                val pkg = info.activityInfo.packageName.orEmpty()
                cls.contains("IntentForwarder", ignoreCase = true) ||
                    cls.contains("ForwardIntentToManagedProfile", ignoreCase = true) ||
                    cls.contains("ForwardIntentToParent", ignoreCase = true) ||
                    (pkg == "android" && cls.contains("Forward", ignoreCase = true))
            }

            CrossProfileProbeResult(
                profile = profileLabel,
                action = spec.action.substringAfterLast('.'),
                mimeType = spec.mime,
                openable = spec.openable,
                forwarderFound = forwarder != null,
                forwarderComponent = forwarder?.let { "${it.activityInfo.packageName}/${it.activityInfo.name}" }.orEmpty(),
            )
        }
    }

    /**
     * Clones an existing Personal app into the Work profile using DevicePolicyManager.installExistingPackage (API 28+).
     */
    fun installExistingPackageInWork(packageName: String): PolicyResult<Boolean> {
        val manager = dpm ?: return PolicyResult.Error("DevicePolicyManager unavailable")
        if (!isProfileOwner()) return PolicyResult.NotProfileOwner("Not profile owner")
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val installed = manager.installExistingPackage(adminComponent, packageName)
                if (installed) {
                    runCatching { manager.setApplicationHidden(adminComponent, packageName, false) }
                }
                PolicyResult.Success(installed)
            } else {
                PolicyResult.Success(false, note = "Requires API 28+; use PackageInstaller fallback")
            }
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "installExistingPackage:$packageName", e)
            PolicyResult.Error("Failed to clone $packageName: ${e.message}", e)
        }
    }

    fun enableSystemApp(packageName: String): PolicyResult<Unit> {
        val manager = dpm ?: return PolicyResult.Error("DevicePolicyManager unavailable")
        if (!isProfileOwner()) return PolicyResult.NotProfileOwner("Not profile owner")
        return try {
            manager.enableSystemApp(adminComponent, packageName)
            manager.setApplicationHidden(adminComponent, packageName, false)
            PolicyResult.Success(Unit)
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "enableSystemApp:$packageName", e)
            PolicyResult.Error(e.message ?: "Failed to enable system app", e)
        }
    }

    fun setAppHidden(packageName: String, hidden: Boolean): PolicyResult<Boolean> {
        val manager = dpm ?: return PolicyResult.Error("DevicePolicyManager unavailable")
        if (!isProfileOwner()) return PolicyResult.NotProfileOwner("Not profile owner")
        return try {
            val changed = manager.setApplicationHidden(adminComponent, packageName, hidden)
            PolicyResult.Success(changed)
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "setAppHidden:$packageName", e)
            PolicyResult.Error("Could not ${if (hidden) "freeze" else "unfreeze"} $packageName: ${e.message}", e)
        }
    }

    fun isAppHidden(packageName: String): Boolean {
        if (!isProfileOwner()) return false
        return runCatching {
            dpm?.isApplicationHidden(adminComponent, packageName) == true
        }.getOrDefault(false)
    }

    /**
     * Attempts to pause/resume the Work profile via UserManager.requestQuietModeEnabled (API 28+).
     * Note: Android restricts quiet mode toggling to default launchers on many builds.
     * Callers should fall back to freezing non-exempt Work apps when OemRestricted is returned.
     */
    fun trySetWorkProfilePaused(paused: Boolean): PolicyResult<Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return PolicyResult.OemRestricted("Quiet mode requires Android 9+", fallbackUsed = true)
        }
        val handle = findWorkProfileHandle()
            ?: return PolicyResult.NotProfileOwner("No Work profile found")
        return try {
            val ok = userManager?.requestQuietModeEnabled(paused, handle) == true
            if (ok) {
                PolicyResult.Success(true)
            } else {
                PolicyResult.OemRestricted(
                    "Android restricted quiet mode to the system launcher; freezing Work apps instead.",
                    fallbackUsed = true,
                )
            }
        } catch (e: SecurityException) {
            PolicyResult.OemRestricted(
                "Quiet mode requires system launcher privileges; freezing Work apps instead.",
                fallbackUsed = true,
            )
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "requestQuietMode", e)
            PolicyResult.Error("Quiet mode failed: ${e.message}", e)
        }
    }

    /**
     * Panic Lockdown inside Work profile:
     * Seals all user Bridge rules, disables copy/paste & contacts visibility, clears cross-profile packages,
     * and freezes all non-system Work apps.
     */
    fun executePanicLockdownInWork(): PolicyResult<Int> {
        if (!isProfileOwner()) return PolicyResult.NotProfileOwner("Not profile owner")
        applyBridgePolicies(BridgePolicyConfig.fromPreset(BridgePreset.ISOLATED))
        val pm = context.packageManager
        val installed = runCatching {
            pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
        }.getOrDefault(emptyList())

        var frozenCount = 0
        for (app in installed) {
            val isSystem = (app.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            if (!isSystem && app.packageName != context.packageName) {
                if (setAppHidden(app.packageName, true) is PolicyResult.Success) {
                    frozenCount++
                }
            }
        }
        return PolicyResult.Success(frozenCount)
    }

    fun getCrossProfilePackages(): List<String> {
        if (!isProfileOwner() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching {
            dpm?.getCrossProfilePackages(adminComponent)?.sorted().orEmpty()
        }.getOrDefault(emptyList())
    }

    fun setCrossProfilePackages(packages: Set<String>): PolicyResult<Unit> {
        if (!isProfileOwner()) return PolicyResult.NotProfileOwner("Not profile owner")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return PolicyResult.OemRestricted("Requires Android 11+")
        }
        return try {
            dpm?.setCrossProfilePackages(adminComponent, packages)
            PolicyResult.Success(Unit)
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "setCrossProfilePackages", e)
            PolicyResult.Error(e.message ?: "Failed", e)
        }
    }

    /**
     * Generates a human-readable plaintext diagnostics readout of all live DevicePolicyManager state.
     */
    fun buildDiagnosticsReport(config: BridgePolicyConfig): String {
        val oem = OemCompatibilityChecker.inspect(context)
        val manager = dpm
        val restrictions = runCatching {
            if (isProfileOwner()) manager?.getUserRestrictions(adminComponent) else null
        }.getOrNull()

        val copyPasteBlocked = restrictions?.getBoolean(UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE)
        val contactsPolicyText = if (isProfileOwner() && manager != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    val p = manager.getManagedProfileContactsAccessPolicy()
                    "PackagePolicy(type=${p?.policyType}, packages=${p?.packageNames})"
                }.getOrElse { "Fallback legacy" }
            } else {
                @Suppress("DEPRECATION")
                "searchDisabled=${manager.getCrossProfileContactsSearchDisabled(adminComponent)}"
            }
        } else {
            "Read inside Work profile"
        }

        val callerIdPolicyText = if (isProfileOwner() && manager != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    val p = manager.getManagedProfileCallerIdAccessPolicy()
                    "PackagePolicy(type=${p?.policyType}, packages=${p?.packageNames})"
                }.getOrElse { "Fallback legacy" }
            } else {
                @Suppress("DEPRECATION")
                "callerIdDisabled=${manager.getCrossProfileCallerIdDisabled(adminComponent)}"
            }
        } else {
            "Read inside Work profile"
        }

        val setupComplete = runCatching {
            android.provider.Settings.Secure.getInt(context.contentResolver, "user_setup_complete", -1)
        }.getOrDefault(-1)

        return buildString {
            appendLine("=== Landian Policy Diagnostics ===")
            appendLine("Device: ${oem.manufacturerDisplay} (${oem.vendor})")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Is Profile Owner (this process): ${isProfileOwner()}")
            appendLine("Work Profile Present: ${hasAnyWorkProfile()}")
            appendLine("Work Profile Quiet Mode: ${isWorkProfileQuietModeEnabled()}")
            appendLine("User Setup Complete (Multitask/Recents): ${setupComplete == 1} (raw=$setupComplete)")
            appendLine("Battery Optimization Ignored: ${oem.isBatteryOptimizationIgnored}")
            appendLine()
            appendLine("--- Bridge Preset & Visual State ---")
            appendLine("Preset: ${config.preset} | Visual: ${config.visualState()}")
            appendLine("ACTION_SEND: ${config.allowSend}")
            appendLine("ACTION_SEND_MULTIPLE: ${config.allowSendMultiple}")
            appendLine("ACTION_VIEW: ${config.allowView}")
            appendLine("ACTION_GET_CONTENT: ${config.allowGetContent}")
            appendLine("ACTION_OPEN_DOCUMENT: ${config.allowOpenDocument}")
            appendLine("ACTION_PICK: ${config.allowPick}")
            appendLine("ACTION_CREATE_DOCUMENT: ${config.allowCreateDocument}")
            appendLine("ACTION_IMAGE_CAPTURE: ${config.allowImageCapture}")
            appendLine()
            appendLine("--- Restrictions & Android 14+ Policies ---")
            appendLine("DISALLOW_CROSS_PROFILE_COPY_PASTE: ${copyPasteBlocked ?: !config.allowCrossProfileCopyPaste}")
            appendLine("Contacts Policy: $contactsPolicyText")
            appendLine("Caller-ID Policy: $callerIdPolicyText")
            appendLine("Cross-Profile Packages: ${getCrossProfilePackages().ifEmpty { config.crossProfilePackages.toList() }}")
        }
    }
}
