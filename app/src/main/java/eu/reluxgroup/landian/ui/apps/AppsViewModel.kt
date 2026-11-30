package eu.reluxgroup.landian.ui.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.badge.LandianBadgeComposer
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MessengerItem(
    val packageName: String,
    val displayName: String,
    val installedInPersonal: Boolean,
    val installedInWork: Boolean,
    val personalInfo: AppInfoParcel?,
)

data class AppsUiState(
    val personalApps: List<AppInfoParcel> = emptyList(),
    val workApps: List<AppInfoParcel> = emptyList(),
    val showSystem: Boolean = false,
    val searchQuery: String = "",
    val autoFreezePackages: Set<String> = emptySet(),
    val customLabels: Map<String, String> = emptyMap(),
    val messengers: List<MessengerItem> = emptyList(),
    val isLoading: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class AppsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
) : ViewModel() {

    companion object {
        val MESSENGER_PACK = listOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "org.thoughtcrime.securesms" to "Signal",
        )
    }

    private val personal = MutableStateFlow<List<AppInfoParcel>>(emptyList())
    private val work = MutableStateFlow<List<AppInfoParcel>>(emptyList())
    private val showSystem = MutableStateFlow(false)
    private val query = MutableStateFlow("")
    private val loading = MutableStateFlow(false)
    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<AppsUiState> = combine(
        personal,
        work,
        showSystem,
        query,
        prefs.settingsFlow,
        loading,
        feedback,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val pList = values[0] as List<AppInfoParcel>
        @Suppress("UNCHECKED_CAST")
        val wList = values[1] as List<AppInfoParcel>
        val sys = values[2] as Boolean
        val q = values[3] as String
        val settings = values[4] as eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
        val isLoad = values[5] as Boolean
        val msg = values[6] as String?

        val pMap = pList.associateBy { it.packageName }
        val wPkgs = wList.map { it.packageName }.toSet()
        val messengerItems = MESSENGER_PACK.map { (pkg, name) ->
            MessengerItem(
                packageName = pkg,
                displayName = name,
                installedInPersonal = pkg in pMap,
                installedInWork = pkg in wPkgs,
                personalInfo = pMap[pkg],
            )
        }

        AppsUiState(
            personalApps = filterApps(pList, q, settings.customAppLabels),
            workApps = filterApps(wList, q, settings.customAppLabels),
            showSystem = sys,
            searchQuery = q,
            autoFreezePackages = settings.autoFreezePackages,
            customLabels = settings.customAppLabels,
            messengers = messengerItems,
            isLoading = isLoad,
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppsUiState())

    init {
        refresh()
    }

    private fun filterApps(
        list: List<AppInfoParcel>,
        queryText: String,
        customLabels: Map<String, String>,
    ): List<AppInfoParcel> {
        if (queryText.isBlank()) return list
        val needle = queryText.trim().lowercase()
        return list.filter { app ->
            val custom = customLabels[app.packageName].orEmpty()
            app.label.lowercase().contains(needle) ||
                custom.lowercase().contains(needle) ||
                app.packageName.lowercase().contains(needle)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            loading.value = true
            val sys = showSystem.value
            personal.value = bridgeClient.loadPersonalApps(sys)
            work.value = bridgeClient.loadWorkApps(sys)
            loading.value = false
        }
    }

    fun setSearchQuery(text: String) {
        query.value = text
    }

    fun setShowSystem(enabled: Boolean) {
        showSystem.value = enabled
        refresh()
    }

    fun cloneToWork(app: AppInfoParcel) {
        viewModelScope.launch {
            loading.value = true
            val res = bridgeClient.cloneAppToWork(app)
            feedback.value = if (res.isSuccess) {
                "${app.label} → ${context.getString(R.string.profile_work)}"
            } else {
                res.exceptionOrNull()?.message
            }
            refresh()
            loading.value = false
        }
    }

    fun cloneAllInstalledMessengers() {
        viewModelScope.launch {
            loading.value = true
            val items = uiState.value.messengers.filter { it.installedInPersonal && !it.installedInWork }
            var ok = 0
            for (item in items) {
                item.personalInfo?.let { info ->
                    if (bridgeClient.cloneAppToWork(info).isSuccess) ok++
                }
            }
            feedback.value = "$ok / ${items.size} Messenger → ${context.getString(R.string.profile_work)}"
            refresh()
            loading.value = false
        }
    }

    fun toggleFreeze(app: AppInfoParcel) {
        viewModelScope.launch {
            if (app.isHidden) {
                bridgeClient.unfreezeWorkApp(app.packageName)
            } else {
                bridgeClient.freezeWorkApp(app.packageName)
            }
            refresh()
        }
    }

    fun unfreezeAndLaunch(app: AppInfoParcel) {
        bridgeClient.launchUnfreezeWorkApp(app.packageName)
    }

    fun toggleAutoFreeze(packageName: String) {
        viewModelScope.launch {
            prefs.toggleAutoFreezePackage(packageName)
        }
    }

    fun renameClonedApp(packageName: String, newName: String) {
        viewModelScope.launch {
            prefs.setCustomAppLabel(packageName, newName)
        }
    }

    fun uninstallWorkApp(app: AppInfoParcel) {
        viewModelScope.launch {
            bridgeClient.uninstallWorkApp(app)
            refresh()
        }
    }

    fun createBadgedShortcut(app: AppInfoParcel, customLabel: String?) {
        viewModelScope.launch {
            val bitmap = bridgeClient.loadAppIconBitmap(app.packageName, fromWork = true)
                ?: bridgeClient.loadAppIconBitmap(app.packageName, fromWork = false)
            if (bitmap == null) {
                feedback.value = context.getString(R.string.launch_app_fail, app.label)
                return@launch
            }
            val launchIntent = Intent(CrossProfileProxyActivity.ACTION_PUBLIC_UNFREEZE_AND_LAUNCH).apply {
                component = ComponentName(context, CrossProfileProxyActivity::class.java)
                putExtra("packageName", app.packageName)
            }
            val title = customLabel?.takeIf { it.isNotBlank() } ?: app.label
            val ok = LandianBadgeComposer.requestPinnedShortcut(
                context = context,
                shortcutId = "landian_work_${app.packageName}",
                label = title,
                launchIntent = launchIntent,
                appIconBitmap = bitmap,
            )
            feedback.value = context.getString(
                if (ok) R.string.shortcut_created else R.string.unsupported_launcher,
            )
        }
    }

    fun clearMessage() {
        feedback.value = null
    }
}
