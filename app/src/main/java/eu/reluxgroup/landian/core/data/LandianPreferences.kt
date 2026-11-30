package eu.reluxgroup.landian.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.core.policy.WorkScheduleConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.landianDataStore: DataStore<Preferences> by preferencesDataStore(name = "landian_prefs")

@Serializable
data class LandianSettingsSnapshot(
    val schemaVersion: Int = 2,
    val theme: ThemePreference = ThemePreference.DARK,
    val dynamicColor: Boolean = false,
    val languageTag: String = "",
    val bridgePolicy: BridgePolicyConfig = BridgePolicyConfig(),
    val autoFreezeEnabled: Boolean = true,
    val autoFreezeDelaySeconds: Int = 0,
    val autoFreezeSkipForeground: Boolean = false,
    val autoFreezePackages: Set<String> = emptySet(),
    val documentsProviderEnabled: Boolean = true,
    val syncLandianFolderEnabled: Boolean = true,
    val mirrorScreenshots: MirrorDirection = MirrorDirection.OFF,
    val mirrorCamera: MirrorDirection = MirrorDirection.OFF,
    val clipboardSyncEnabled: Boolean = false,
    val clipboardTextOnly: Boolean = true,
    val workSchedule: WorkScheduleConfig = WorkScheduleConfig(),
    val biometricAppLock: Boolean = false,
    val biometricTransferLock: Boolean = false,
    val customAppLabels: Map<String, String> = emptyMap(),
    val onboardingCompleted: Boolean = false,
    val migratedPackages: List<String> = emptyList(),
    val contactSyncMode: ContactSyncMode = ContactSyncMode.OFF,
    val contactSyncAllowedLabels: Set<String> = emptySet(),
    val contactSyncLastEpochMs: Long = 0L,
    val landianFolderTreeUri: String = "",
    val ipcPaired: Boolean = false,
)

@Singleton
class LandianPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val BRIDGE_POLICY_JSON = stringPreferencesKey("bridge_policy_json")
        val AUTO_FREEZE_ENABLED = booleanPreferencesKey("auto_freeze_enabled")
        val AUTO_FREEZE_DELAY = intPreferencesKey("auto_freeze_delay")
        val AUTO_FREEZE_SKIP_FG = booleanPreferencesKey("auto_freeze_skip_fg")
        val AUTO_FREEZE_PACKAGES = stringSetPreferencesKey("auto_freeze_packages")
        val DOCUMENTS_PROVIDER = booleanPreferencesKey("documents_provider_enabled")
        val SYNC_LANDIAN_FOLDER = booleanPreferencesKey("sync_landian_folder")
        val MIRROR_SCREENSHOTS = stringPreferencesKey("mirror_screenshots")
        val MIRROR_CAMERA = stringPreferencesKey("mirror_camera")
        val CLIPBOARD_SYNC = booleanPreferencesKey("clipboard_sync")
        val CLIPBOARD_TEXT_ONLY = booleanPreferencesKey("clipboard_text_only")
        val WORK_SCHEDULE_JSON = stringPreferencesKey("work_schedule_json")
        val BIOMETRIC_APP_LOCK = booleanPreferencesKey("biometric_app_lock")
        val BIOMETRIC_TRANSFER_LOCK = booleanPreferencesKey("biometric_transfer_lock")
        val CUSTOM_APP_LABELS_JSON = stringPreferencesKey("custom_app_labels_json")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val MIGRATED_PACKAGES_JSON = stringPreferencesKey("migrated_packages_json")
        val CONTACT_SYNC_MODE = stringPreferencesKey("contact_sync_mode")
        val CONTACT_SYNC_LABELS = stringSetPreferencesKey("contact_sync_labels")
        val CONTACT_SYNC_LAST_MS = longPreferencesKey("contact_sync_last_ms")
        val LANDIAN_FOLDER_TREE_URI = stringPreferencesKey("landian_folder_tree_uri")
        val IPC_PAIRED = booleanPreferencesKey("ipc_paired")
    }

    val settingsFlow: Flow<LandianSettingsSnapshot> = context.landianDataStore.data.map { prefs ->
        LandianSettingsSnapshot(
            theme = prefs[Keys.THEME]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
                ?: ThemePreference.DARK,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: false,
            languageTag = prefs[Keys.LANGUAGE_TAG] ?: "",
            bridgePolicy = prefs[Keys.BRIDGE_POLICY_JSON]?.let {
                runCatching { json.decodeFromString<BridgePolicyConfig>(it) }.getOrNull()
            } ?: BridgePolicyConfig(),
            autoFreezeEnabled = prefs[Keys.AUTO_FREEZE_ENABLED] ?: true,
            autoFreezeDelaySeconds = prefs[Keys.AUTO_FREEZE_DELAY] ?: 0,
            autoFreezeSkipForeground = prefs[Keys.AUTO_FREEZE_SKIP_FG] ?: true,
            autoFreezePackages = prefs[Keys.AUTO_FREEZE_PACKAGES] ?: emptySet(),
            documentsProviderEnabled = prefs[Keys.DOCUMENTS_PROVIDER] ?: true,
            syncLandianFolderEnabled = prefs[Keys.SYNC_LANDIAN_FOLDER] ?: true,
            mirrorScreenshots = prefs[Keys.MIRROR_SCREENSHOTS]?.let {
                runCatching { MirrorDirection.valueOf(it) }.getOrNull()
            } ?: MirrorDirection.OFF,
            mirrorCamera = prefs[Keys.MIRROR_CAMERA]?.let {
                runCatching { MirrorDirection.valueOf(it) }.getOrNull()
            } ?: MirrorDirection.OFF,
            clipboardSyncEnabled = prefs[Keys.CLIPBOARD_SYNC] ?: false,
            clipboardTextOnly = prefs[Keys.CLIPBOARD_TEXT_ONLY] ?: true,
            workSchedule = prefs[Keys.WORK_SCHEDULE_JSON]?.let {
                runCatching { json.decodeFromString<WorkScheduleConfig>(it) }.getOrNull()
            } ?: WorkScheduleConfig(),
            biometricAppLock = prefs[Keys.BIOMETRIC_APP_LOCK] ?: false,
            biometricTransferLock = prefs[Keys.BIOMETRIC_TRANSFER_LOCK] ?: false,
            customAppLabels = prefs[Keys.CUSTOM_APP_LABELS_JSON]?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
            } ?: emptyMap(),
            onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: false,
            migratedPackages = prefs[Keys.MIGRATED_PACKAGES_JSON]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
            } ?: emptyList(),
            contactSyncMode = prefs[Keys.CONTACT_SYNC_MODE]?.let {
                runCatching { ContactSyncMode.valueOf(it) }.getOrNull()
            } ?: ContactSyncMode.OFF,
            contactSyncAllowedLabels = prefs[Keys.CONTACT_SYNC_LABELS] ?: emptySet(),
            contactSyncLastEpochMs = prefs[Keys.CONTACT_SYNC_LAST_MS] ?: 0L,
            landianFolderTreeUri = prefs[Keys.LANDIAN_FOLDER_TREE_URI] ?: "",
            ipcPaired = prefs[Keys.IPC_PAIRED] ?: false,
        )
    }

    suspend fun current(): LandianSettingsSnapshot = settingsFlow.first()

    suspend fun updateBridgePolicy(config: BridgePolicyConfig) {
        context.landianDataStore.edit {
            it[Keys.BRIDGE_POLICY_JSON] = json.encodeToString(config)
        }
    }

    suspend fun setTheme(theme: ThemePreference) {
        context.landianDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.landianDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setLanguageTag(tag: String) {
        context.landianDataStore.edit { it[Keys.LANGUAGE_TAG] = tag }
    }

    suspend fun setAutoFreezeConfig(enabled: Boolean, delaySeconds: Int, skipForeground: Boolean) {
        context.landianDataStore.edit {
            it[Keys.AUTO_FREEZE_ENABLED] = enabled
            it[Keys.AUTO_FREEZE_DELAY] = delaySeconds.coerceIn(0, 600)
            it[Keys.AUTO_FREEZE_SKIP_FG] = skipForeground
        }
    }

    suspend fun toggleAutoFreezePackage(packageName: String) {
        context.landianDataStore.edit { prefs ->
            val current = prefs[Keys.AUTO_FREEZE_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) current.remove(packageName)
            prefs[Keys.AUTO_FREEZE_PACKAGES] = current
        }
    }

    suspend fun setCustomAppLabel(packageName: String, customLabel: String?) {
        context.landianDataStore.edit { prefs ->
            val map = prefs[Keys.CUSTOM_APP_LABELS_JSON]?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
            }?.toMutableMap() ?: mutableMapOf()
            if (customLabel.isNullOrBlank()) {
                map.remove(packageName)
            } else {
                map[packageName] = customLabel.trim()
            }
            prefs[Keys.CUSTOM_APP_LABELS_JSON] = json.encodeToString(map)
        }
    }

    suspend fun setDocumentsProviderEnabled(enabled: Boolean) {
        context.landianDataStore.edit { it[Keys.DOCUMENTS_PROVIDER] = enabled }
    }

    suspend fun setSyncOptions(
        syncLandianFolder: Boolean,
        mirrorScreenshots: MirrorDirection,
        mirrorCamera: MirrorDirection,
        clipboardSync: Boolean,
        clipboardTextOnly: Boolean,
    ) {
        context.landianDataStore.edit {
            it[Keys.SYNC_LANDIAN_FOLDER] = syncLandianFolder
            it[Keys.MIRROR_SCREENSHOTS] = mirrorScreenshots.name
            it[Keys.MIRROR_CAMERA] = mirrorCamera.name
            it[Keys.CLIPBOARD_SYNC] = clipboardSync
            it[Keys.CLIPBOARD_TEXT_ONLY] = clipboardTextOnly
        }
    }

    suspend fun updateWorkSchedule(schedule: WorkScheduleConfig) {
        context.landianDataStore.edit { it[Keys.WORK_SCHEDULE_JSON] = json.encodeToString(schedule) }
    }

    suspend fun setBiometrics(appLock: Boolean, transferLock: Boolean) {
        context.landianDataStore.edit {
            it[Keys.BIOMETRIC_APP_LOCK] = appLock
            it[Keys.BIOMETRIC_TRANSFER_LOCK] = transferLock
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.landianDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun setMigratedPackages(packages: List<String>) {
        context.landianDataStore.edit {
            it[Keys.MIGRATED_PACKAGES_JSON] = json.encodeToString(packages.distinct())
        }
    }

    suspend fun setContactSyncConfig(mode: ContactSyncMode, allowedLabels: Set<String>) {
        context.landianDataStore.edit {
            it[Keys.CONTACT_SYNC_MODE] = mode.name
            it[Keys.CONTACT_SYNC_LABELS] = allowedLabels
        }
    }

    suspend fun setContactSyncLastTimestamp(epochMs: Long) {
        context.landianDataStore.edit {
            it[Keys.CONTACT_SYNC_LAST_MS] = epochMs
        }
    }

    suspend fun setLandianFolderTreeUri(uriString: String) {
        context.landianDataStore.edit {
            it[Keys.LANDIAN_FOLDER_TREE_URI] = uriString
        }
    }

    suspend fun setIpcPaired(paired: Boolean) {
        context.landianDataStore.edit {
            it[Keys.IPC_PAIRED] = paired
        }
    }

    suspend fun applyFullSnapshot(snapshot: LandianSettingsSnapshot) {
        context.landianDataStore.edit {
            it[Keys.THEME] = snapshot.theme.name
            it[Keys.DYNAMIC_COLOR] = snapshot.dynamicColor
            it[Keys.LANGUAGE_TAG] = snapshot.languageTag
            it[Keys.BRIDGE_POLICY_JSON] = json.encodeToString(snapshot.bridgePolicy)
            it[Keys.AUTO_FREEZE_ENABLED] = snapshot.autoFreezeEnabled
            it[Keys.AUTO_FREEZE_DELAY] = snapshot.autoFreezeDelaySeconds
            it[Keys.AUTO_FREEZE_SKIP_FG] = snapshot.autoFreezeSkipForeground
            it[Keys.AUTO_FREEZE_PACKAGES] = snapshot.autoFreezePackages
            it[Keys.DOCUMENTS_PROVIDER] = snapshot.documentsProviderEnabled
            it[Keys.SYNC_LANDIAN_FOLDER] = snapshot.syncLandianFolderEnabled
            it[Keys.MIRROR_SCREENSHOTS] = snapshot.mirrorScreenshots.name
            it[Keys.MIRROR_CAMERA] = snapshot.mirrorCamera.name
            it[Keys.CLIPBOARD_SYNC] = snapshot.clipboardSyncEnabled
            it[Keys.CLIPBOARD_TEXT_ONLY] = snapshot.clipboardTextOnly
            it[Keys.WORK_SCHEDULE_JSON] = json.encodeToString(snapshot.workSchedule)
            it[Keys.BIOMETRIC_APP_LOCK] = snapshot.biometricAppLock
            it[Keys.BIOMETRIC_TRANSFER_LOCK] = snapshot.biometricTransferLock
            it[Keys.CUSTOM_APP_LABELS_JSON] = json.encodeToString(snapshot.customAppLabels)
            it[Keys.MIGRATED_PACKAGES_JSON] = json.encodeToString(snapshot.migratedPackages)
            it[Keys.CONTACT_SYNC_MODE] = snapshot.contactSyncMode.name
            it[Keys.CONTACT_SYNC_LABELS] = snapshot.contactSyncAllowedLabels
            it[Keys.CONTACT_SYNC_LAST_MS] = snapshot.contactSyncLastEpochMs
            it[Keys.LANDIAN_FOLDER_TREE_URI] = snapshot.landianFolderTreeUri
            it[Keys.IPC_PAIRED] = snapshot.ipcPaired
        }
    }
}
