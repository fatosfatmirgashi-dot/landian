package eu.reluxgroup.landian.ui.contacts

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.theme.LandianBlue
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContactsSyncScreen(
    onBack: () -> Unit,
    viewModel: ContactsSyncViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissionAndLabels()
    }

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
                text = stringResource(R.string.contacts_sync_title),
                style = MaterialTheme.typography.titleLarge,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Privat -> Arbeit (local "Landian" account mirror)
            item {
                SectionCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Contacts, contentDescription = null, tint = LandianBlue)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.contacts_p2w_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = stringResource(R.string.contacts_p2w_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        // Mode selector: Off / One-Time / Auto
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                ContactSyncMode.OFF to stringResource(R.string.contacts_mode_off),
                                ContactSyncMode.ONE_TIME to stringResource(R.string.contacts_mode_onetime),
                                ContactSyncMode.AUTO to stringResource(R.string.contacts_mode_auto),
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = state.settings.contactSyncMode == mode,
                                    onClick = { viewModel.setMode(mode) },
                                    label = { Text(label) },
                                )
                            }
                        }

                        // Permission row
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (state.hasReadContactsPermission) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.WarningAmber
                                },
                                contentDescription = null,
                                tint = if (state.hasReadContactsPermission) Color(0xFF22C55E) else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (state.hasReadContactsPermission) {
                                        R.string.contacts_perm_granted
                                    } else {
                                        R.string.contacts_perm_missing
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (!state.hasReadContactsPermission) {
                                OutlinedButton(
                                    onClick = { permLauncher.launch(Manifest.permission.READ_CONTACTS) },
                                ) {
                                    Text(stringResource(R.string.contacts_perm_grant_btn))
                                }
                            }
                        }

                        // Sync now button
                        Button(
                            onClick = viewModel::syncNow,
                            enabled = state.hasReadContactsPermission && !state.isSyncing,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LandianBlue,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(Icons.Rounded.Sync, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.contacts_sync_now))
                        }

                        state.lastSummary?.let { s ->
                            if (s.error.isNotBlank()) {
                                Text(
                                    text = s.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        R.string.contacts_sync_result_fmt,
                                        s.inserted,
                                        s.updated,
                                        s.deleted,
                                        s.unchanged,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LandianBlue,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        if (state.settings.contactSyncLastEpochMs > 0L) {
                            val formatted = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(state.settings.contactSyncLastEpochMs))
                            Text(
                                text = stringResource(R.string.contacts_last_sync, formatted),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Optional Label filter
            item {
                SectionCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.contacts_labels_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.contacts_labels_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = state.settings.contactSyncAllowedLabels.isEmpty(),
                                onClick = viewModel::clearLabelFilter,
                                label = { Text(stringResource(R.string.contacts_labels_all)) },
                            )
                            state.availableLabels.forEach { label ->
                                FilterChip(
                                    selected = label in state.settings.contactSyncAllowedLabels,
                                    onClick = { viewModel.toggleLabel(label) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            }

            // Arbeit -> Privat system toggle explanation + direct link
            item {
                SectionCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.contacts_w2p_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.contacts_w2p_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                val candidates = listOf(
                                    Intent("android.settings.MANAGED_PROFILE_SETTINGS"),
                                    Intent(Settings.ACTION_SYNC_SETTINGS),
                                    Intent(Settings.ACTION_SETTINGS),
                                )
                                for (i in candidates) {
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    if (runCatching { context.startActivity(i); true }.getOrDefault(false)) break
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.contacts_open_work_settings))
                        }
                    }
                }
            }
        }
    }
}
