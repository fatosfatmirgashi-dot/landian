package eu.reluxgroup.landian.ui.settings

import android.content.Context
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.data.SettingsBackupManager
import eu.reluxgroup.landian.core.oem.OemCompatibilityChecker
import eu.reluxgroup.landian.core.oem.OemDiagnosticInfo
import eu.reluxgroup.landian.core.policy.BridgeSelfTestSummary
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.core.policy.WorkScheduleConfig
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.service.WorkScheduleWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class SettingsUiState(
    val settings: LandianSettingsSnapshot = LandianSettingsSnapshot(),
    val oemInfo: OemDiagnosticInfo? = null,
    val diagnosticsText: String = "",
    val selfTest: BridgeSelfTestSummary? = null,
    val isReapplyingPolicies: Boolean = false,
    val crashLogText: String = "",
    val workApps: List<AppInfoParcel> = emptyList(),
    val message: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : ViewModel() {

    private val oemInfo = MutableStateFlow<OemDiagnosticInfo?>(null)
    private val diagnostics = MutableStateFlow("")
    private val selfTest = MutableStateFlow<BridgeSelfTestSummary?>(null)
    private val reapplying = MutableStateFlow(false)
    private val crashLog = MutableStateFlow("")
    private val workApps = MutableStateFlow<List<AppInfoParcel>>(emptyList())
    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        prefs.settingsFlow,
        oemInfo,
        diagnostics,
        selfTest,
        reapplying,
        crashLog,
        workApps,
        feedback,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        SettingsUiState(
            settings = values[0] as LandianSettingsSnapshot,
            oemInfo = values[1] as OemDiagnosticInfo?,
            diagnosticsText = values[2] as String,
            selfTest = values[3] as BridgeSelfTestSummary?,
            isReapplyingPolicies = values[4] as Boolean,
            crashLogText = values[5] as String,
            workApps = values[6] as List<AppInfoParcel>,
            message = values[7] as String?,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshDiagnostics()
        refreshCrashLog()
        refreshOemCheck()
        viewModelScope.launch {
            workApps.value = bridgeClient.loadWorkApps(showSystem = false)
        }
    }

    fun setTheme(theme: ThemePreference) = viewModelScope.launch { prefs.setTheme(theme) }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { prefs.setDynamicColor(enabled) }

    fun setLanguage(tag: String) {
        viewModelScope.launch {
            prefs.setLanguageTag(tag)
            val locales = if (tag.isBlank()) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(tag)
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }

    fun setAutoFreeze(enabled: Boolean, delaySeconds: Int, skipForeground: Boolean) {
        viewModelScope.launch {
            prefs.setAutoFreezeConfig(enabled, delaySeconds, skipForeground)
        }
    }

    fun setDocumentsProvider(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setDocumentsProviderEnabled(enabled)
            bridgeClient.applyDocumentsProviderEnabled(enabled)
        }
    }

    fun setBiometrics(appLock: Boolean, transferLock: Boolean) {
        viewModelScope.launch { prefs.setBiometrics(appLock, transferLock) }
    }

    fun buildRepairLaunchIntent(candidateHex: String, code: String): android.content.Intent? {
        val intent = android.content.Intent(eu.reluxgroup.landian.ui.ConfirmRepairActivity.ACTION_REQUEST_REPAIR).apply {
            putExtra(eu.reluxgroup.landian.ui.ConfirmRepairActivity.EXTRA_CANDIDATE_KEY_HEX, candidateHex)
            putExtra(eu.reluxgroup.landian.ui.ConfirmRepairActivity.EXTRA_VERIFICATION_CODE, code)
        }
        return if (eu.reluxgroup.landian.ipc.CrossProfileIntentRouter.routeUnsigned(context, intent)) {
            intent
        } else {
            feedback.value = context.getString(eu.reluxgroup.landian.R.string.ipc_repair_work_missing)
            null
        }
    }

    fun completePersonalRepair(candidateHex: String, returnedCode: String?, expectedCode: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (returnedCode == expectedCode &&
                eu.reluxgroup.landian.core.security.CrossProfileAuth.importHexKey(context, candidateHex)
            ) {
                prefs.setIpcPaired(true)
                feedback.value = context.getString(eu.reluxgroup.landian.R.string.ipc_repair_success)
            } else {
                feedback.value = context.getString(eu.reluxgroup.landian.R.string.ipc_repair_cancelled)
            }
        }
    }

    fun updateWorkSchedule(schedule: WorkScheduleConfig) {
        viewModelScope.launch {
            prefs.updateWorkSchedule(schedule)
            if (schedule.enabled) {
                WorkScheduleWorker.schedulePeriodic(context)
            } else {
                WorkScheduleWorker.cancel(context)
            }
        }
    }

    fun exportSettingsToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val jsonText = SettingsBackupManager.exportSettingsJson(prefs.current())
            val res = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonText.toByteArray(Charsets.UTF_8))
                }
            }
            feedback.value = if (res.isSuccess) "JSON export ✓" else res.exceptionOrNull()?.message
        }
    }

    fun importSettingsFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                    ?: error("Empty file")
                val snapshot = SettingsBackupManager.importSettingsJson(raw).getOrThrow()
                prefs.applyFullSnapshot(snapshot)
                bridgeClient.applyBridgePolicy(snapshot.bridgePolicy)
                bridgeClient.applyDocumentsProviderEnabled(snapshot.documentsProviderEnabled)
            }
            feedback.value = if (res.isSuccess) "JSON import ✓" else res.exceptionOrNull()?.message
        }
    }

    fun refreshOemCheck() {
        oemInfo.value = OemCompatibilityChecker.inspect(context)
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            selfTest.value = bridgeClient.runFullBridgeSelfTest()
            diagnostics.value = bridgeClient.collectFullDiagnostics()
        }
    }

    fun reapplyBridgePolicies() {
        viewModelScope.launch {
            reapplying.value = true
            val result = bridgeClient.reapplyCurrentBridgePolicies()
            feedback.value = when (result) {
                is PolicyResult.Success -> "Policies ✓"
                is PolicyResult.NotProfileOwner -> result.reason
                is PolicyResult.OemRestricted -> result.reason
                is PolicyResult.Error -> result.message
            }
            selfTest.value = bridgeClient.runFullBridgeSelfTest()
            diagnostics.value = bridgeClient.collectFullDiagnostics()
            reapplying.value = false
        }
    }

    fun refreshCrashLog() {
        viewModelScope.launch {
            crashLog.value = withContext(Dispatchers.IO) { LocalCrashLogger.readLogs(context) }
        }
    }

    fun clearCrashLog() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { LocalCrashLogger.clearLogs(context) }
            crashLog.value = ""
        }
    }

    fun clearMessage() {
        feedback.value = null
    }
}
