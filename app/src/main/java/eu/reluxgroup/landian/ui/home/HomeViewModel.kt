package eu.reluxgroup.landian.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val settings: LandianSettingsSnapshot = LandianSettingsSnapshot(),
    val isWorkProfileActive: Boolean = false,
    val isWorkPaused: Boolean = false,
    val personalAppCount: Int = 0,
    val workAppCount: Int = 0,
    val transferCount: Int = 0,
    val statusMessage: String? = null,
    val isBusy: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val prefs: LandianPreferences,
    private val policyManager: BridgePolicyManager,
    private val bridgeClient: CrossProfileBridgeClient,
    private val storeRepository: RustStoreRepository,
) : ViewModel() {

    private val profileStatus = MutableStateFlow(ProfileMetrics())
    private val feedback = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)

    private data class ProfileMetrics(
        val workActive: Boolean = false,
        val workPaused: Boolean = false,
        val personalApps: Int = 0,
        val workApps: Int = 0,
        val transfers: Int = 0,
    )

    val uiState: StateFlow<HomeUiState> = combine(
        prefs.settingsFlow,
        profileStatus,
        feedback,
        busy,
    ) { settings, metrics, msg, isBusy ->
        HomeUiState(
            settings = settings,
            isWorkProfileActive = metrics.workActive,
            isWorkPaused = metrics.workPaused,
            personalAppCount = metrics.personalApps,
            workAppCount = metrics.workApps,
            transferCount = metrics.transfers,
            statusMessage = msg,
            isBusy = isBusy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        viewModelScope.launch {
            val active = policyManager.isLandianWorkProfileActive() || policyManager.hasAnyWorkProfile()
            val paused = policyManager.isWorkProfileQuietModeEnabled()
            val pCount = bridgeClient.loadPersonalApps(showSystem = false).size
            val wCount = if (active) bridgeClient.loadWorkApps(showSystem = false).size else 0
            val tCount = storeRepository.countTransfers().toInt()
            profileStatus.value = ProfileMetrics(
                workActive = active,
                workPaused = paused,
                personalApps = pCount,
                workApps = wCount,
                transfers = tCount,
            )
        }
    }

    fun selectPreset(preset: BridgePreset) {
        viewModelScope.launch {
            busy.value = true
            val existingPkgs = prefs.current().bridgePolicy.crossProfilePackages
            val next = BridgePolicyConfig.fromPreset(preset, existingPkgs)
            val result = bridgeClient.applyBridgePolicy(next)
            feedback.value = when (result) {
                is PolicyResult.Success -> null
                is PolicyResult.NotProfileOwner -> result.reason
                is PolicyResult.OemRestricted -> result.reason
                is PolicyResult.Error -> result.message
            }
            busy.value = false
        }
    }

    fun toggleWorkPaused() {
        viewModelScope.launch {
            busy.value = true
            val currentlyPaused = profileStatus.value.workPaused
            val res = if (currentlyPaused) {
                bridgeClient.resumeWorkOrUnfreezeFallback()
            } else {
                bridgeClient.pauseWorkOrFreezeFallback(prefs.current().workSchedule.exemptPackages)
            }
            if (res is PolicyResult.Success && res.value.startsWith("freeze_fallback:")) {
                val count = res.value.substringAfter(":")
                feedback.value = "Fallback: $count Arbeits-Apps eingefroren"
            }
            refreshStatus()
            busy.value = false
        }
    }

    fun triggerPanicLockdown(confirmationText: String) {
        viewModelScope.launch {
            busy.value = true
            bridgeClient.triggerPanicLockdown()
            feedback.value = confirmationText
            refreshStatus()
            busy.value = false
        }
    }

    fun clearMessage() {
        feedback.value = null
    }
}
