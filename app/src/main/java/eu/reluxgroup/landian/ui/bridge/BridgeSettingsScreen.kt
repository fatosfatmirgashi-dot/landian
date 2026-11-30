package eu.reluxgroup.landian.ui.bridge

import android.os.Build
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.ui.components.ExpressivePresetBar
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.components.SettingToggleRow
import eu.reluxgroup.landian.ui.theme.LandianBlue

@Composable
fun BridgeSettingsScreen(
    onBack: () -> Unit,
    viewModel: BridgeSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BridgeSettingsContent(
        state = state,
        onBack = onBack,
        onApplyPreset = viewModel::applyPreset,
        onUpdateRule = viewModel::updateRule,
        onToggleCrossProfilePackage = viewModel::toggleCrossProfilePackage,
    )
}

@Composable
internal fun BridgeSettingsContent(
    state: BridgeSettingsUiState,
    onBack: () -> Unit,
    onApplyPreset: (BridgePreset) -> Unit,
    onUpdateRule: ((eu.reluxgroup.landian.core.policy.BridgePolicyConfig) -> eu.reluxgroup.landian.core.policy.BridgePolicyConfig) -> Unit,
    onToggleCrossProfilePackage: (String) -> Unit,
) {
    val policy = state.policy

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            }
            Text(
                text = stringResource(R.string.bridge_settings_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                ExpressivePresetBar(
                    selected = policy.preset,
                    onSelect = onApplyPreset,
                )
            }

            if (policy.preset == BridgePreset.OPEN) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = LandianBlue.copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = LandianBlue)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    stringResource(R.string.bridge_open_warning_title),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    stringResource(R.string.bridge_open_warning_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (!state.lastResultNote.isNullOrBlank()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = state.lastResultNote.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }

            item {
                Text(
                    text = stringResource(R.string.bridge_intent_rules),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                SectionCard {
                    Column {
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_send),
                            checked = policy.allowSend,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowSend = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_send_multiple),
                            checked = policy.allowSendMultiple,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowSendMultiple = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_view),
                            checked = policy.allowView,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowView = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_get_content),
                            checked = policy.allowGetContent,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowGetContent = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_open_document),
                            checked = policy.allowOpenDocument,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowOpenDocument = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_pick),
                            checked = policy.allowPick,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowPick = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_create_document),
                            checked = policy.allowCreateDocument,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowCreateDocument = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_rule_image_capture),
                            checked = policy.allowImageCapture,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowImageCapture = v) } },
                        )
                    }
                }
            }

            item {
                SectionCard {
                    Column {
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_copy_paste),
                            subtitle = "DISALLOW_CROSS_PROFILE_COPY_PASTE",
                            checked = policy.allowCrossProfileCopyPaste,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowCrossProfileCopyPaste = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_contacts_search),
                            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                "Android 14+ PackagePolicy API"
                            } else {
                                "DevicePolicyManager"
                            },
                            checked = policy.allowContactsSearch,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowContactsSearch = v) } },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        SettingToggleRow(
                            title = stringResource(R.string.bridge_caller_id),
                            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                "Android 14+ PackagePolicy API"
                            } else {
                                "DevicePolicyManager"
                            },
                            checked = policy.allowCallerId,
                            onCheckedChange = { v -> onUpdateRule { it.copy(allowCallerId = v) } },
                        )
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && state.candidatePackages.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.bridge_cross_profile_packages),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    SectionCard {
                        Column {
                            state.candidatePackages.take(15).forEachIndexed { idx, app ->
                                if (idx > 0) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                }
                                SettingToggleRow(
                                    title = app.label,
                                    subtitle = app.packageName,
                                    checked = app.packageName in policy.crossProfilePackages,
                                    onCheckedChange = { onToggleCrossProfilePackage(app.packageName) },
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
