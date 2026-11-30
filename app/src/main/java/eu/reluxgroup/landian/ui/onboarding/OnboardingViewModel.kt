package eu.reluxgroup.landian.ui.onboarding

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val hasExistingWorkProfile: Boolean = false,
    val isShelterInstalled: Boolean = false,
    val isLandianActive: Boolean = false,
    val migratedPackages: List<String> = emptyList(),
    val selectedPreset: BridgePreset = BridgePreset.OPEN,
    val statusMessage: String? = null,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val prefs: LandianPreferences,
    private val policyManager: BridgePolicyManager,
    private val bridgeClient: CrossProfileBridgeClient,
) : ViewModel() {

    private val status = MutableStateFlow<String?>(null)

    val uiState: StateFlow<OnboardingUiState> = combine(prefs.settingsFlow, status) { settings, msg ->
        OnboardingUiState(
            hasExistingWorkProfile = policyManager.hasAnyWorkProfile(),
            isShelterInstalled = policyManager.isShelterInstalled(),
            isLandianActive = policyManager.isLandianWorkProfileActive(),
            migratedPackages = settings.migratedPackages,
            selectedPreset = settings.bridgePolicy.preset,
            statusMessage = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnboardingUiState())

    fun createProvisioningIntent(): Intent = policyManager.createProvisioningIntent()

    fun exportExistingWorkApps() {
        viewModelScope.launch {
            val workApps = bridgeClient.loadWorkApps(showSystem = false)
            val fallbackPersonal = if (workApps.isEmpty()) {
                // If Shelter currently owns the Work profile (so Landian cannot bind inside it yet),
                // capture installed user apps as migration candidates.
                bridgeClient.loadPersonalApps(showSystem = false)
                    .filter { !it.isSystem }
                    .map { it.packageName }
            } else {
                workApps.map { it.packageName }
            }
            prefs.setMigratedPackages(fallbackPersonal)
            status.value = "${fallbackPersonal.size} Apps für Migration gesichert."
        }
    }

    fun recloneMigratedApps() {
        viewModelScope.launch {
            val exported = prefs.current().migratedPackages
            if (exported.isEmpty()) {
                status.value = "Keine exportierte App-Liste vorhanden."
                return@launch
            }
            val personalByPkg = bridgeClient.loadPersonalApps(showSystem = true).associateBy { it.packageName }
            var cloned = 0
            for (pkg in exported) {
                val app = personalByPkg[pkg] ?: continue
                if (bridgeClient.cloneAppToWork(app).isSuccess) cloned++
            }
            status.value = "$cloned / ${exported.size} Apps erfolgreich in Arbeit geklont."
        }
    }

    fun selectInitialPreset(preset: BridgePreset) {
        viewModelScope.launch {
            bridgeClient.applyBridgePolicy(BridgePolicyConfig.fromPreset(preset))
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            prefs.setOnboardingCompleted(true)
        }
    }
}
