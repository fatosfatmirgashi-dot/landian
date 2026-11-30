package eu.reluxgroup.landian.ui.settings

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MedicalInformation
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import eu.reluxgroup.landian.ui.ConfirmRepairActivity
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.components.SettingToggleRow
import eu.reluxgroup.landian.ui.theme.LandianBlue

@Composable
fun SettingsScreen(
    onOpenBridgeSettings: () -> Unit,
    onOpenWorkSchedule: () -> Unit,
    onOpenContactsSync: () -> Unit = {},
    onOpenOemCheck: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenCrashLog: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showUsageAccessRationale by remember { mutableStateOf(false) }

    if (showUsageAccessRationale) {
        AlertDialog(
            onDismissRequest = { showUsageAccessRationale = false },
            title = { Text(stringResource(R.string.usage_stats_rationale_title)) },
            text = { Text(stringResource(R.string.usage_stats_rationale_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUsageAccessRationale = false
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.usage_stats_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUsageAccessRationale = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.exportSettingsToUri(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importSettingsFromUri(uri) }

    var pendingRepair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showPersonalRepairDialog by remember { mutableStateOf(false) }

    val repairWorkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val candidate = pendingRepair
        pendingRepair = null
        if (candidate != null && res.resultCode == Activity.RESULT_OK) {
            val returnedCode = res.data?.getStringExtra(ConfirmRepairActivity.EXTRA_VERIFICATION_CODE)
            viewModel.completePersonalRepair(candidate.first, returnedCode, candidate.second)
        } else if (candidate != null) {
            viewModel.completePersonalRepair("", null, candidate.second)
        }
    }

    if (showPersonalRepairDialog && pendingRepair != null) {
        val (candidateHex, code) = pendingRepair!!
        AlertDialog(
            onDismissRequest = {
                showPersonalRepairDialog = false
                pendingRepair = null
            },
            title = { Text(stringResource(R.string.ipc_repair_personal_dialog_title)) },
            text = { Text(stringResource(R.string.ipc_repair_personal_dialog_body, code)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPersonalRepairDialog = false
                        val workIntent = viewModel.buildRepairLaunchIntent(candidateHex, code)
                        if (workIntent != null) {
                            repairWorkLauncher.launch(workIntent)
                        } else {
                            pendingRepair = null
                        }
                    },
                ) {
                    Text(stringResource(R.string.ipc_repair_confirm_button))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPersonalRepairDialog = false
                        pendingRepair = null
                    },
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    SettingsScreenContent(
        state = state,
        onOpenBridgeSettings = onOpenBridgeSettings,
        onOpenWorkSchedule = onOpenWorkSchedule,
        onOpenContactsSync = onOpenContactsSync,
        onOpenOemCheck = onOpenOemCheck,
        onOpenDiagnostics = onOpenDiagnostics,
        onOpenCrashLog = onOpenCrashLog,
        onOpenOnboarding = onOpenOnboarding,
        onOpenAbout = onOpenAbout,
        onSetTheme = viewModel::setTheme,
        onSetDynamicColor = viewModel::setDynamicColor,
        onSetLanguage = viewModel::setLanguage,
        onSetAutoFreeze = { enabled, delay, skipFg ->
            viewModel.setAutoFreeze(enabled, delay, skipFg)
            if (skipFg && !eu.reluxgroup.landian.ipc.CrossProfileIntentRouter.hasUsageStatsPermission(context)) {
                showUsageAccessRationale = true
            }
        },
        onSetDocumentsProvider = viewModel::setDocumentsProvider,
        onSetBiometrics = viewModel::setBiometrics,
        onRequestRepairIpc = {
            pendingRepair = CrossProfileAuth.generatePendingRepairCandidate()
            showPersonalRepairDialog = true
        },
        onExportJson = { exportLauncher.launch("landian-settings.json") },
        onImportJson = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
        onClearMessage = viewModel::clearMessage,
    )
}

@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    onOpenBridgeSettings: () -> Unit = {},
    onOpenWorkSchedule: () -> Unit = {},
    onOpenContactsSync: () -> Unit = {},
    onOpenOemCheck: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenCrashLog: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onSetTheme: (ThemePreference) -> Unit = {},
    onSetDynamicColor: (Boolean) -> Unit = {},
    onSetLanguage: (String) -> Unit = {},
    onSetAutoFreeze: (Boolean, Int, Boolean) -> Unit = { _, _, _ -> },
    onSetDocumentsProvider: (Boolean) -> Unit = {},
    onSetBiometrics: (Boolean, Boolean) -> Unit = { _, _ -> },
    onRequestRepairIpc: () -> Unit = {},
    onExportJson: () -> Unit = {},
    onImportJson: () -> Unit = {},
    onClearMessage: () -> Unit = {},
) {
    val cfg = state.settings

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.nav_settings),
                style = MaterialTheme.typography.headlineMedium,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!state.message.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = LandianBlue.copy(alpha = 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onClearMessage),
                    ) {
                        Text(
                            text = state.message.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            // Appearance & Language
            item {
                Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                ThemePreference.DARK to stringResource(R.string.settings_theme_dark),
                                ThemePreference.LIGHT to stringResource(R.string.settings_theme_light),
                                ThemePreference.SYSTEM to stringResource(R.string.settings_theme_system),
                            ).forEach { (pref, label) ->
                                FilterChip(
                                    selected = cfg.theme == pref,
                                    onClick = { onSetTheme(pref) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            SettingToggleRow(
                                title = stringResource(R.string.settings_dynamic_color),
                                checked = cfg.dynamicColor,
                                onCheckedChange = onSetDynamicColor,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "de" to "Deutsch",
                                    "en" to "English",
                                    "sq" to "Shqip",
                                ).forEach { (tag, label) ->
                                    FilterChip(
                                        selected = cfg.languageTag == tag,
                                        onClick = { onSetLanguage(tag) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bridge, Schedule & Shelter Features
            item {
                Text(stringResource(R.string.settings_autofreeze), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Column {
                        NavSettingRow(Icons.Rounded.Tune, stringResource(R.string.bridge_settings_title), onClick = onOpenBridgeSettings)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.Contacts, stringResource(R.string.contacts_sync_title), onClick = onOpenContactsSync)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.Schedule, stringResource(R.string.settings_work_schedule), onClick = onOpenWorkSchedule)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.settings_autofreeze_enable),
                            checked = cfg.autoFreezeEnabled,
                            onCheckedChange = {
                                onSetAutoFreeze(it, cfg.autoFreezeDelaySeconds, cfg.autoFreezeSkipForeground)
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.settings_autofreeze_skip_fg),
                            checked = cfg.autoFreezeSkipForeground,
                            onCheckedChange = {
                                onSetAutoFreeze(cfg.autoFreezeEnabled, cfg.autoFreezeDelaySeconds, it)
                            },
                        )
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                            Text(
                                text = "${stringResource(R.string.settings_autofreeze_delay)}: ${cfg.autoFreezeDelaySeconds}s",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Slider(
                                value = cfg.autoFreezeDelaySeconds.toFloat(),
                                onValueChange = {
                                    onSetAutoFreeze(cfg.autoFreezeEnabled, it.toInt(), cfg.autoFreezeSkipForeground)
                                },
                                valueRange = 0f..120f,
                                steps = 11,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.settings_file_shuttle_provider),
                            checked = cfg.documentsProviderEnabled,
                            onCheckedChange = onSetDocumentsProvider,
                        )
                    }
                }
            }

            // Security & Backup
            item {
                Text(stringResource(R.string.settings_security), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Column {
                        SettingToggleRow(
                            title = stringResource(R.string.settings_biometric_app),
                            checked = cfg.biometricAppLock,
                            onCheckedChange = { onSetBiometrics(it, cfg.biometricTransferLock) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.settings_biometric_transfer),
                            checked = cfg.biometricTransferLock,
                            onCheckedChange = { onSetBiometrics(cfg.biometricAppLock, it) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(
                            Icons.Rounded.Key,
                            stringResource(R.string.ipc_repair_menu_title),
                            onClick = onRequestRepairIpc,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(
                            Icons.Rounded.Upload,
                            stringResource(R.string.settings_backup_export),
                            onClick = onExportJson,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(
                            Icons.Rounded.Download,
                            stringResource(R.string.settings_backup_import),
                            onClick = onImportJson,
                        )
                    }
                }
            }

            // Diagnostics, OEM, Migration & About
            item {
                SectionCard {
                    Column {
                        NavSettingRow(Icons.Rounded.PhoneAndroid, stringResource(R.string.settings_oem_check), onClick = onOpenOemCheck)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.MedicalInformation, stringResource(R.string.settings_diagnostics), onClick = onOpenDiagnostics)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.BugReport, stringResource(R.string.settings_crash_log), onClick = onOpenCrashLog)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.RocketLaunch, stringResource(R.string.settings_onboarding), onClick = onOpenOnboarding)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        NavSettingRow(Icons.Rounded.Info, stringResource(R.string.settings_about), onClick = onOpenAbout)
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun NavSettingRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = LandianBlue)
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
