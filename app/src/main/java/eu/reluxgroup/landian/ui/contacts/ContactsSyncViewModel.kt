package eu.reluxgroup.landian.ui.contacts

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.core.contacts.ContactSyncSummary
import eu.reluxgroup.landian.core.contacts.PersonalContactsReader
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.service.LandianSyncService
import eu.reluxgroup.landian.service.contacts.ContactsSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ContactsSyncUiState(
    val settings: LandianSettingsSnapshot = LandianSettingsSnapshot(),
    val hasReadContactsPermission: Boolean = false,
    val availableLabels: List<String> = emptyList(),
    val isSyncing: Boolean = false,
    val lastSummary: ContactSyncSummary? = null,
)

@HiltViewModel
class ContactsSyncViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : ViewModel() {

    private val hasPermission = MutableStateFlow(PersonalContactsReader.hasReadPermission(context))
    private val labels = MutableStateFlow<List<String>>(emptyList())
    private val syncing = MutableStateFlow(false)
    private val summary = MutableStateFlow<ContactSyncSummary?>(null)

    val uiState: StateFlow<ContactsSyncUiState> = combine(
        prefs.settingsFlow,
        hasPermission,
        labels,
        syncing,
        summary,
    ) { settings, perm, availLabels, isSyncing, sum ->
        ContactsSyncUiState(
            settings = settings,
            hasReadContactsPermission = perm,
            availableLabels = availLabels,
            isSyncing = isSyncing,
            lastSummary = sum,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsSyncUiState())

    init {
        refreshPermissionAndLabels()
    }

    fun refreshPermissionAndLabels() {
        viewModelScope.launch {
            val granted = PersonalContactsReader.hasReadPermission(context)
            hasPermission.value = granted
            if (granted) {
                labels.value = withContext(Dispatchers.IO) {
                    PersonalContactsReader.readAvailableLabels(context)
                }
            }
        }
    }

    fun setMode(mode: ContactSyncMode) {
        viewModelScope.launch {
            val currentLabels = prefs.current().contactSyncAllowedLabels
            prefs.setContactSyncConfig(mode, currentLabels)
            when (mode) {
                ContactSyncMode.OFF -> ContactsSyncWorker.cancel(context)
                ContactSyncMode.ONE_TIME -> {
                    ContactsSyncWorker.cancel(context)
                    if (PersonalContactsReader.hasReadPermission(context)) {
                        syncNow()
                    }
                }
                ContactSyncMode.AUTO -> {
                    ContactsSyncWorker.schedulePeriodic(context)
                    runCatching {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, LandianSyncService::class.java),
                        )
                    }
                    if (PersonalContactsReader.hasReadPermission(context)) {
                        syncNow()
                    }
                }
            }
        }
    }

    fun toggleLabel(label: String) {
        viewModelScope.launch {
            val cur = prefs.current()
            val next = cur.contactSyncAllowedLabels.toMutableSet()
            if (!next.add(label)) next.remove(label)
            prefs.setContactSyncConfig(cur.contactSyncMode, next)
        }
    }

    fun clearLabelFilter() {
        viewModelScope.launch {
            val cur = prefs.current()
            prefs.setContactSyncConfig(cur.contactSyncMode, emptySet())
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            syncing.value = true
            val cur = prefs.current()
            val result = bridgeClient.syncPersonalContactsToWork(cur.contactSyncAllowedLabels.toList())
            summary.value = result
            syncing.value = false
        }
    }
}
