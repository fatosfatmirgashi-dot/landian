package eu.reluxgroup.landian.ui.bridge

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.PolicyResult
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BridgeSettingsUiState(
    val policy: BridgePolicyConfig = BridgePolicyConfig(),
    val candidatePackages: List<AppInfoParcel> = emptyList(),
    val lastResultNote: String? = null,
)

@HiltViewModel
class BridgeSettingsViewModel @Inject constructor(
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : ViewModel() {

    private val candidates = MutableStateFlow<List<AppInfoParcel>>(emptyList())
    private val note = MutableStateFlow<String?>(null)

    val uiState: StateFlow<BridgeSettingsUiState> = combine(
        prefs.settingsFlow,
        candidates,
        note,
    ) { settings, apps, msg ->
        BridgeSettingsUiState(
            policy = settings.bridgePolicy,
            candidatePackages = apps,
            lastResultNote = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BridgeSettingsUiState())

    init {
        viewModelScope.launch {
            candidates.value = bridgeClient.loadPersonalApps(showSystem = false)
        }
    }

    fun applyPreset(preset: BridgePreset) {
        viewModelScope.launch {
            val currentPkgs = prefs.current().bridgePolicy.crossProfilePackages
            persistAndApply(BridgePolicyConfig.fromPreset(preset, currentPkgs))
        }
    }

    fun updateRule(transform: (BridgePolicyConfig) -> BridgePolicyConfig) {
        viewModelScope.launch {
            val updated = transform(prefs.current().bridgePolicy)
            val normalized = updated.copy(preset = updated.detectMatchingPreset())
            persistAndApply(normalized)
        }
    }

    fun toggleCrossProfilePackage(packageName: String) {
        updateRule { cfg ->
            val set = cfg.crossProfilePackages.toMutableSet()
            if (!set.add(packageName)) set.remove(packageName)
            cfg.copy(crossProfilePackages = set)
        }
    }

    private suspend fun persistAndApply(config: BridgePolicyConfig) {
        val result = bridgeClient.applyBridgePolicy(config)
        note.value = when (result) {
            is PolicyResult.Success -> null
            is PolicyResult.NotProfileOwner -> result.reason
            is PolicyResult.OemRestricted -> result.reason
            is PolicyResult.Error -> result.message
        }
    }
}
