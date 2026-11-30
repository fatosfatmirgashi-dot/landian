package eu.reluxgroup.landian.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.oem.OemCompatibilityChecker
import eu.reluxgroup.landian.ui.components.ExpressivePresetBar
import eu.reluxgroup.landian.ui.theme.LandianBlue

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val provisionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.completeOnboarding()
    }
    OnboardingScreenContent(
        state = state,
        initialStep = 0,
        onExportWorkApps = viewModel::exportExistingWorkApps,
        onRecloneApps = viewModel::recloneMigratedApps,
        onSelectPreset = viewModel::selectInitialPreset,
        onProvisionNow = {
            runCatching { provisionLauncher.launch(viewModel.createProvisioningIntent()) }
        },
        onComplete = {
            viewModel.completeOnboarding()
            onFinished()
        },
    )
}

@Composable
internal fun OnboardingScreenContent(
    state: OnboardingUiState,
    initialStep: Int = 0,
    onExportWorkApps: () -> Unit = {},
    onRecloneApps: () -> Unit = {},
    onSelectPreset: (eu.reluxgroup.landian.core.policy.BridgePreset) -> Unit = {},
    onProvisionNow: () -> Unit = {},
    onComplete: () -> Unit = {},
) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(initialStep) } // 0 = Welcome, 1 = Migration & 1-Profile Rule, 2 = Provision & Bridge

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(12.dp))

            val illusRes = when (step) {
                0 -> R.drawable.illus_onboarding_profiles
                1 -> R.drawable.illus_onboarding_migration
                else -> R.drawable.illus_onboarding_bridge
            }

            Image(
                painter = painterResource(id = illusRes),
                contentDescription = null,
                modifier = Modifier.size(220.dp),
                contentScale = ContentScale.Fit,
            )

            when (step) {
                0 -> {
                    Text(
                        text = stringResource(R.string.onboarding_step1_title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.onboarding_step1_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                1 -> {
                    Text(
                        text = stringResource(R.string.onboarding_step2_title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.onboarding_step2_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.onboarding_migration_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            FilledTonalButton(
                                onClick = onExportWorkApps,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.onboarding_migration_export))
                            }
                            if (state.hasExistingWorkProfile && !state.isLandianActive) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(OemCompatibilityChecker.buildWorkProfileSettingsIntent(context))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.onboarding_migration_remove_old))
                                }
                            }
                            if (state.migratedPackages.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = onRecloneApps,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("${stringResource(R.string.onboarding_migration_reclone)} (${state.migratedPackages.size})")
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = stringResource(R.string.bridge_settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                    )
                    ExpressivePresetBar(
                        selected = state.selectedPreset,
                        onSelect = onSelectPreset,
                    )
                    Button(
                        onClick = onProvisionNow,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(stringResource(R.string.onboarding_provision_now))
                    }
                }
            }

            if (!state.statusMessage.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = LandianBlue.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) {
                TextButton(onClick = { step -= 1 }) {
                    Text(stringResource(R.string.common_cancel))
                }
            } else {
                Spacer(Modifier.size(1.dp))
            }
            Button(
                onClick = {
                    if (step < 2) {
                        step += 1
                    } else {
                        onComplete()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
            ) {
                Text(stringResource(if (step < 2) R.string.onboarding_next else R.string.onboarding_done))
            }
        }
    }
}
