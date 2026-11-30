package eu.reluxgroup.landian.ui.settings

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.FilterChip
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
import eu.reluxgroup.landian.core.policy.WorkScheduleEvaluator
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.components.SettingToggleRow
import eu.reluxgroup.landian.ui.theme.LandianBlue

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkScheduleScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val schedule = state.settings.workSchedule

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
            Text(stringResource(R.string.settings_work_schedule), style = MaterialTheme.typography.titleLarge)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionCard {
                    SettingToggleRow(
                        title = stringResource(R.string.settings_work_schedule),
                        subtitle = stringResource(R.string.settings_work_schedule_desc),
                        checked = schedule.enabled,
                        onCheckedChange = { viewModel.updateWorkSchedule(schedule.copy(enabled = it)) },
                    )
                }
            }

            item {
                SectionCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TimeStepperRow(
                            label = "Start",
                            hour = schedule.startHour,
                            minute = schedule.startMinute,
                            onChange = { h, m -> viewModel.updateWorkSchedule(schedule.copy(startHour = h, startMinute = m)) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        TimeStepperRow(
                            label = "Ende",
                            hour = schedule.endHour,
                            minute = schedule.endMinute,
                            onChange = { h, m -> viewModel.updateWorkSchedule(schedule.copy(endHour = h, endMinute = m)) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..7).forEach { isoDay ->
                                val selected = isoDay in schedule.activeDaysIso
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val next = schedule.activeDaysIso.toMutableSet()
                                        if (!next.add(isoDay)) next.remove(isoDay)
                                        viewModel.updateWorkSchedule(schedule.copy(activeDaysIso = next))
                                    },
                                    label = { Text(WorkScheduleEvaluator.formatDayShort(isoDay)) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = LandianBlue.copy(alpha = 0.14f),
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = LandianBlue)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.settings_work_schedule_note),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.workApps.isNotEmpty()) {
                item {
                    Text("Ausnahmen (nie einfrieren)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SectionCard {
                        Column {
                            state.workApps.forEachIndexed { idx, app ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                SettingToggleRow(
                                    title = app.label,
                                    subtitle = app.packageName,
                                    checked = app.packageName in schedule.exemptPackages,
                                    onCheckedChange = {
                                        val next = schedule.exemptPackages.toMutableSet()
                                        if (!next.add(app.packageName)) next.remove(app.packageName)
                                        viewModel.updateWorkSchedule(schedule.copy(exemptPackages = next))
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeStepperRow(
    label: String,
    hour: Int,
    minute: Int,
    onChange: (Int, Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        IconButton(onClick = {
            val total = ((hour * 60 + minute - 30) + 1440) % 1440
            onChange(total / 60, total % 60)
        }) {
            Icon(Icons.Rounded.Remove, contentDescription = null)
        }
        Text(
            text = "%02d:%02d".format(hour, minute),
            style = MaterialTheme.typography.titleMedium,
            color = LandianBlue,
        )
        IconButton(onClick = {
            val total = (hour * 60 + minute + 30) % 1440
            onChange(total / 60, total % 60)
        }) {
            Icon(Icons.Rounded.Add, contentDescription = null)
        }
    }
}
