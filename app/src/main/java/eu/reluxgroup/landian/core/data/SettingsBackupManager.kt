package eu.reluxgroup.landian.core.data

import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.core.policy.WorkScheduleConfig
import eu.reluxgroup.landian.rust.LandianSettingsModel
import eu.reluxgroup.landian.rust.exportSettingsJson as rustExportSettingsJson
import eu.reluxgroup.landian.rust.exportShelterMigrationJson as rustExportShelterMigrationJson
import eu.reluxgroup.landian.rust.importSettingsJson as rustImportSettingsJson
import eu.reluxgroup.landian.rust.importShelterMigrationJson as rustImportShelterMigrationJson
import eu.reluxgroup.landian.rust.ShelterMigrationManifest as RustMigrationManifest

data class ShelterMigrationManifest(
    val exportedAtEpochMs: Long,
    val source: String = "Shelter / Existing Work Profile",
    val packages: List<String>,
)

/**
 * JSON backup & Shelter Migration serializer delegating directly to Rust (`serde_json` in `landian-core`).
 */
object SettingsBackupManager {

    fun exportSettingsJson(snapshot: LandianSettingsSnapshot): String =
        rustExportSettingsJson(snapshot.toRustModel())

    fun importSettingsJson(rawJson: String): Result<LandianSettingsSnapshot> = runCatching {
        val model = rustImportSettingsJson(rawJson)
        require(model.schemaVersion >= 1u) { "Unsupported Landian backup schema version" }
        model.toSnapshot()
    }

    fun exportMigrationJson(packages: List<String>, nowMs: Long = System.currentTimeMillis()): String {
        val clean = packages.distinct().sorted()
        return rustExportShelterMigrationJson(
            RustMigrationManifest(
                exportedAtEpochMs = nowMs,
                sourceApp = "Shelter / Existing Work Profile",
                workPackages = clean,
                autoFreezePackages = emptyList(),
                crossProfilePackages = emptyList(),
                bridgePolicy = BridgePolicyConfig().toRust(),
            ),
        )
    }

    fun importMigrationJson(rawJson: String): Result<ShelterMigrationManifest> = runCatching {
        val m = rustImportShelterMigrationJson(rawJson)
        ShelterMigrationManifest(
            exportedAtEpochMs = m.exportedAtEpochMs,
            source = m.sourceApp,
            packages = m.workPackages.distinct().sorted(),
        )
    }

    private fun LandianSettingsSnapshot.toRustModel(): LandianSettingsModel = LandianSettingsModel(
        schemaVersion = schemaVersion.coerceAtLeast(1).toUInt(),
        onboardingCompleted = onboardingCompleted,
        languageTag = languageTag,
        bridgePolicy = bridgePolicy.toRust(),
        workSchedule = workSchedule.toRust(),
        themePreference = theme.toRust(),
        dynamicColorEnabled = dynamicColor,
        autoFreezeEnabled = autoFreezeEnabled,
        autoFreezeDelaySeconds = autoFreezeDelaySeconds.coerceAtLeast(0).toUInt(),
        autoFreezeSkipForeground = autoFreezeSkipForeground,
        autoFreezePackages = autoFreezePackages.toList().sorted(),
        documentsProviderEnabled = documentsProviderEnabled,
        screenshotMirror = mirrorScreenshots.toRust(),
        cameraMirror = mirrorCamera.toRust(),
        landianFolderSyncEnabled = syncLandianFolderEnabled,
        clipboardSyncEnabled = clipboardSyncEnabled,
        clipboardTextOnly = clipboardTextOnly,
        biometricAppLock = biometricAppLock,
        biometricTransferLock = biometricTransferLock,
        customAppLabels = customAppLabels,
        migratedPackages = migratedPackages,
        fileShuttleEnabled = documentsProviderEnabled,
        contactSyncMode = contactSyncMode.toRust(),
        contactSyncAllowedLabels = contactSyncAllowedLabels.toList().sorted(),
        contactSyncLastEpochMs = contactSyncLastEpochMs,
        landianFolderTreeUri = landianFolderTreeUri,
        ipcPaired = ipcPaired,
    )

    private fun LandianSettingsModel.toSnapshot(): LandianSettingsSnapshot = LandianSettingsSnapshot(
        schemaVersion = schemaVersion.toInt(),
        theme = ThemePreference.fromRust(themePreference),
        dynamicColor = dynamicColorEnabled,
        languageTag = languageTag,
        bridgePolicy = BridgePolicyConfig.fromRust(bridgePolicy),
        autoFreezeEnabled = autoFreezeEnabled,
        autoFreezeDelaySeconds = autoFreezeDelaySeconds.toInt(),
        autoFreezeSkipForeground = autoFreezeSkipForeground,
        autoFreezePackages = autoFreezePackages.toSet(),
        documentsProviderEnabled = documentsProviderEnabled,
        syncLandianFolderEnabled = landianFolderSyncEnabled,
        mirrorScreenshots = MirrorDirection.fromRust(screenshotMirror),
        mirrorCamera = MirrorDirection.fromRust(cameraMirror),
        clipboardSyncEnabled = clipboardSyncEnabled,
        clipboardTextOnly = clipboardTextOnly,
        workSchedule = WorkScheduleConfig.fromRust(workSchedule),
        biometricAppLock = biometricAppLock,
        biometricTransferLock = biometricTransferLock,
        customAppLabels = customAppLabels,
        onboardingCompleted = onboardingCompleted,
        migratedPackages = migratedPackages,
        contactSyncMode = ContactSyncMode.fromRust(contactSyncMode),
        contactSyncAllowedLabels = contactSyncAllowedLabels.toSet(),
        contactSyncLastEpochMs = contactSyncLastEpochMs,
        landianFolderTreeUri = landianFolderTreeUri,
        ipcPaired = ipcPaired,
    )
}
