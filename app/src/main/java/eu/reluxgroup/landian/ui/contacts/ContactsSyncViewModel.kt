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
    val isIpcPaired: Boolean = false,
    val personalContactCount: Int = 0,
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
    private val ipcPaired = MutableStateFlow(eu.reluxgroup.landian.core.security.CrossProfileAuth.isPaired(context))
    private val contactCount = MutableStateFlow(0)
    private val labels = MutableStateFlow<List<String>>(emptyList())
    private val syncing = MutableStateFlow(false)
    private val summary = MutableStateFlow<ContactSyncSummary?>(null)

    val uiState: StateFlow<ContactsSyncUiState> = combine(
        prefs.settingsFlow,
        hasPermission,
        ipcPaired,
        contactCount,
        labels,
        syncing,
        summary,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        ContactsSyncUiState(
            settings = values[0] as LandianSettingsSnapshot,
            hasReadContactsPermission = values[1] as Boolean,
            isIpcPaired = values[2] as Boolean,
            personalContactCount = values[3] as Int,
            availableLabels = values[4] as List<String>,
            isSyncing = values[5] as Boolean,
            lastSummary = values[6] as ContactSyncSummary?,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsSyncUiState())

    init {
        refreshPermissionAndLabels()
    }

    fun refreshPermissionAndLabels() {
        viewModelScope.launch {
            val granted = PersonalContactsReader.hasReadPermission(context)
            hasPermission.value = granted
            ipcPaired.value = eu.reluxgroup.landian.core.security.CrossProfileAuth.isPaired(context)
            if (granted) {
                val (avail, count) = withContext(Dispatchers.IO) {
                    PersonalContactsReader.readAvailableLabels(context) to
                        PersonalContactsReader.readAllPersonalContacts(context).size
                }
                labels.value = avail
                contactCount.value = count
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
                    ContactsSyncWorker.scheduleContentUriTrigger(context)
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

    fun buildRepairLaunchIntent(candidateHex: String, code: String): Intent? {
        val intent = Intent(eu.reluxgroup.landian.ui.ConfirmRepairActivity.ACTION_REQUEST_REPAIR).apply {
            putExtra(eu.reluxgroup.landian.ui.ConfirmRepairActivity.EXTRA_CANDIDATE_KEY_HEX, candidateHex)
            putExtra(eu.reluxgroup.landian.ui.ConfirmRepairActivity.EXTRA_VERIFICATION_CODE, code)
        }
        return if (eu.reluxgroup.landian.ipc.CrossProfileIntentRouter.routeUnsigned(context, intent)) {
            intent
        } else {
            summary.value = ContactSyncSummary(
                error = context.getString(eu.reluxgroup.landian.R.string.ipc_repair_work_missing),
            )
            null
        }
    }

    fun completePersonalRepair(candidateHex: String, returnedCode: String?, expectedCode: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (returnedCode == expectedCode &&
                eu.reluxgroup.landian.core.security.CrossProfileAuth.importHexKey(context, candidateHex)
            ) {
                prefs.setIpcPaired(true)
                ipcPaired.value = true
                // Immediately establish Work profile IPC binding and sync if permission is granted
                bridgeClient.getRemoteProfileService()
                if (PersonalContactsReader.hasReadPermission(context)) {
                    syncNow()
                }
            } else {
                summary.value = ContactSyncSummary(
                    error = context.getString(eu.reluxgroup.landian.R.string.ipc_repair_cancelled),
                )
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
            ipcPaired.value = eu.reluxgroup.landian.core.security.CrossProfileAuth.isPaired(context)
            val cur = prefs.current()
            val result = bridgeClient.syncPersonalContactsToWork(cur.contactSyncAllowedLabels.toList())
            summary.value = result
            if (PersonalContactsReader.hasReadPermission(context)) {
                contactCount.value = withContext(Dispatchers.IO) {
                    PersonalContactsReader.readAllPersonalContacts(context).size
                }
            }
            syncing.value = false
        }
    }
}
