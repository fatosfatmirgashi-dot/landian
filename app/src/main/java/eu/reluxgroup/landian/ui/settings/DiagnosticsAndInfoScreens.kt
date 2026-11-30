package eu.reluxgroup.landian.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.oem.OemCompatibilityChecker
import eu.reluxgroup.landian.core.policy.SelfTestTrafficLight
import eu.reluxgroup.landian.ui.components.LandianDropBadge
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.theme.LandianBlue

@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val selfTest = state.selfTest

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
                text = stringResource(R.string.settings_diagnostics),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = viewModel::refreshDiagnostics) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
            }
            IconButton(onClick = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, state.diagnosticsText)
                }
                context.startActivity(Intent.createChooser(share, null))
            }) {
                Icon(Icons.Rounded.Share, contentDescription = null)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1) Cross-Profile Self-Test Ampel Card + "Policies neu anwenden" Button
            item {
                val ampColor = when (selfTest?.trafficLight) {
                    SelfTestTrafficLight.GREEN -> Color(0xFF22C55E)
                    SelfTestTrafficLight.AMBER -> Color(0xFFF59E0B)
                    SelfTestTrafficLight.RED, null -> Color(0xFFEF4444)
                }
                val ampLabel = when (selfTest?.trafficLight) {
                    SelfTestTrafficLight.GREEN -> stringResource(R.string.diag_ampel_green)
                    SelfTestTrafficLight.AMBER -> stringResource(R.string.diag_ampel_amber)
                    SelfTestTrafficLight.RED -> stringResource(R.string.diag_ampel_red)
                    null -> "…"
                }
                SectionCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(ampColor),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.diag_selftest_title),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = ampLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ampColor,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        if (selfTest != null) {
                            val probes = selfTest.personalProbes + selfTest.workProbes
                            probes.forEach { probe ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (probe.forwarderFound) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.Cancel
                                        },
                                        contentDescription = null,
                                        tint = if (probe.forwarderFound) Color(0xFF22C55E) else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${probe.profile} · ${probe.action} (${probe.mimeType})",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (probe.forwarderFound) {
                                            stringResource(R.string.diag_probe_ok)
                                        } else {
                                            stringResource(R.string.diag_probe_missing)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (probe.forwarderFound) LandianBlue else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            if (!selfTest.workProfileReachable) {
                                Text(
                                    text = stringResource(R.string.diag_work_unreachable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Button(
                            onClick = viewModel::reapplyBridgePolicies,
                            enabled = !state.isReapplyingPolicies,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LandianBlue,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (state.isReapplyingPolicies) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(Icons.Rounded.Sync, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.diag_reapply_policies))
                        }

                        if (!state.message.isNullOrBlank()) {
                            Text(
                                text = state.message.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = LandianBlue,
                            )
                        }
                    }
                }
            }

            // 2) Per-Filter Active / Failed Status Card
            if (selfTest != null && selfTest.filterDiagnostics.isNotEmpty()) {
                item {
                    SectionCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.diag_filter_status_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            selfTest.filterDiagnostics.forEachIndexed { idx, filter ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (filter.active) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = if (filter.active) Color(0xFF22C55E) else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = filter.ruleId,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        if (!filter.active && filter.reason.isNotBlank()) {
                                            Text(
                                                text = filter.reason,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(
                                            if (filter.active) R.string.diag_filter_active else R.string.diag_filter_failed,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (filter.active) LandianBlue else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2b) Contacts Visibility (Arbeit -> Privat) System Toggle Guidance + Direct Link
            item {
                val contactsAllowed = state.settings.bridgePolicy.allowContactsSearch
                val callerIdAllowed = state.settings.bridgePolicy.allowCallerId
                SectionCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Contacts, contentDescription = null, tint = LandianBlue)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.contacts_w2p_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.diag_contacts_policy_status,
                                if (contactsAllowed) stringResource(R.string.diag_filter_active) else stringResource(R.string.contacts_mode_off),
                                if (callerIdAllowed) stringResource(R.string.diag_filter_active) else stringResource(R.string.contacts_mode_off),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = LandianBlue,
                            fontWeight = FontWeight.Medium,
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

            // 3) Full Monospace Policy Readout
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = state.diagnosticsText.ifBlank { "…" },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CrashLogScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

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
                text = stringResource(R.string.settings_crash_log),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = viewModel::clearCrashLog) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.settings_crash_clear))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    val shareIntent = LocalCrashLogger.buildShareIntent(context)
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.settings_crash_share)))
                },
                colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_crash_share))
            }
        }

        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            SelectionContainer {
                Text(
                    text = state.crashLogText.ifBlank { stringResource(R.string.settings_crash_empty) },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                )
            }
        }
    }
}

@Composable
fun OemCheckScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val info = state.oemInfo ?: OemCompatibilityChecker.inspect(LocalContext.current)
    val context = LocalContext.current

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
            Text(stringResource(R.string.settings_oem_check), style = MaterialTheme.typography.titleLarge)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(info.romSummary, style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (info.isBatteryOptimizationIgnored) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (info.isBatteryOptimizationIgnored) LandianBlue else MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (info.isBatteryOptimizationIgnored) R.string.oem_battery_ok else R.string.oem_battery_restricted,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(OemCompatibilityChecker.buildBatteryOptimizationIntent(context))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
                        ) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.oem_open_battery_settings))
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(OemCompatibilityChecker.buildVendorAutostartIntent(context, info.vendor))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.oem_open_autostart))
                        }
                    }
                }
            }

            item {
                SectionCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        info.knownLimitations.forEach { limit ->
                            Text("• $limit", style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(6.dp))
                        info.recommendedSteps.forEach { step ->
                            Text("→ $step", style = MaterialTheme.typography.bodySmall, color = LandianBlue)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(
    onBack: () -> Unit,
) {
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
            Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleLarge)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        LandianDropBadge(size = 56.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "${stringResource(R.string.app_name)} (蓝点)",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} · ${BuildConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.about_privacy_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = LandianBlue,
                        )
                    }
                }
            }

            item {
                SectionCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.about_credits_title), style = MaterialTheme.typography.titleSmall, color = LandianBlue)
                        Text(stringResource(R.string.about_credits_body), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            item {
                SectionCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.about_badge_note_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = stringResource(R.string.about_badge_note_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
