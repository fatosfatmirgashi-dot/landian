package eu.reluxgroup.landian.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ui.components.LandianDropBadge
import eu.reluxgroup.landian.ui.components.LandianEmptyState
import eu.reluxgroup.landian.ui.components.SettingToggleRow
import eu.reluxgroup.landian.ui.theme.LandianBlue
import eu.reluxgroup.landian.ui.theme.MidnightBlue
import eu.reluxgroup.landian.ui.theme.modalBackdropBlur

@Composable
fun AppsScreen(
    onOpenMessengerPack: () -> Unit,
    viewModel: AppsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AppsScreenContent(
        state = state,
        initialTab = 0,
        onOpenMessengerPack = onOpenMessengerPack,
        onRefresh = viewModel::refresh,
        onSearchQuery = viewModel::setSearchQuery,
        onShowSystem = viewModel::setShowSystem,
        onCloneToWork = viewModel::cloneToWork,
        onUnfreezeLaunch = viewModel::unfreezeAndLaunch,
        onToggleFreeze = viewModel::toggleFreeze,
        onToggleAutoFreeze = viewModel::toggleAutoFreeze,
        onCreateShortcut = viewModel::createBadgedShortcut,
        onRename = viewModel::renameClonedApp,
        onUninstall = viewModel::uninstallWorkApp,
        onClearMessage = viewModel::clearMessage,
    )
}

@Composable
internal fun AppsScreenContent(
    state: AppsUiState,
    initialTab: Int = 0,
    onOpenMessengerPack: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSearchQuery: (String) -> Unit = {},
    onShowSystem: (Boolean) -> Unit = {},
    onCloneToWork: (AppInfoParcel) -> Unit = {},
    onUnfreezeLaunch: (AppInfoParcel) -> Unit = {},
    onToggleFreeze: (AppInfoParcel) -> Unit = {},
    onToggleAutoFreeze: (String) -> Unit = {},
    onCreateShortcut: (AppInfoParcel, String?) -> Unit = { _, _ -> },
    onRename: (String, String) -> Unit = { _, _ -> },
    onUninstall: (AppInfoParcel) -> Unit = {},
    onClearMessage: () -> Unit = {},
) {
    var selectedTab by remember { mutableIntStateOf(initialTab) } // 0 = Privat, 1 = Arbeit
    var selectedApp by remember { mutableStateOf<AppInfoParcel?>(null) }
    var renameTarget by remember { mutableStateOf<AppInfoParcel?>(null) }
    var renameInput by remember { mutableStateOf("") }

    val activeList = if (selectedTab == 0) state.personalApps else state.workApps

    Column(
        modifier = Modifier
            .fillMaxSize()
            .modalBackdropBlur(selectedApp != null || renameTarget != null),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.nav_apps),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
            }
        }

        if (state.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = LandianBlue,
            )
        }

        // Segmented Privat | Arbeit selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                stringResource(R.string.profile_personal) to state.personalApps.size,
                stringResource(R.string.profile_work) to state.workApps.size,
            ).forEachIndexed { index, (label, count) ->
                val active = selectedTab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (active) LandianBlue else Color.Transparent)
                        .clickable { selectedTab = index }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$label ($count)",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search & Show System toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQuery,
                placeholder = { Text(stringResource(R.string.apps_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = state.showSystem,
                onClick = { onShowSystem(!state.showSystem) },
                label = { Text("Sys") },
            )
        }

        if (!state.message.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = LandianBlue.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clickable(onClick = onClearMessage),
            ) {
                Text(
                    text = state.message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Messenger Pack shortcut banner
            item(key = "messenger_banner") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MidnightBlue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenMessengerPack),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(LandianBlue.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, tint = LandianBlue)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.messenger_pack_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                            )
                            Text(
                                text = stringResource(R.string.messenger_pack_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 2,
                            )
                        }
                        LandianDropBadge(size = 20.dp)
                    }
                }
            }

            // APK Sharing & Update hint
            item(key = "update_note") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.apps_update_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (activeList.isEmpty()) {
                item(key = "empty") {
                    LandianEmptyState(
                        title = if (selectedTab == 1) stringResource(R.string.profile_not_setup) else stringResource(R.string.apps_search_hint),
                    )
                }
            } else {
                items(activeList, key = { "${selectedTab}_${it.packageName}" }) { app ->
                    val displayName = state.customLabels[app.packageName] ?: app.label
                    val isAutoFreeze = app.packageName in state.autoFreezePackages
                    AppRowCard(
                        app = app,
                        displayLabel = displayName,
                        isWorkTab = selectedTab == 1,
                        isAutoFreeze = isAutoFreeze,
                        onClick = { selectedApp = app },
                    )
                }
            }
        }
    }

    // Per-app Expressive Modal Bottom Sheet
    selectedApp?.let { app ->
        val customLabel = state.customLabels[app.packageName]
        ModalBottomSheet(onDismissRequest = { selectedApp = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = customLabel ?: app.label,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (selectedTab == 1) LandianDropBadge(size = 22.dp)
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))

                if (selectedTab == 0) {
                    SheetActionItem(
                        icon = Icons.Rounded.ContentCopy,
                        title = stringResource(R.string.apps_clone_to_work),
                        onClick = {
                            onCloneToWork(app)
                            selectedApp = null
                        },
                    )
                } else {
                    SheetActionItem(
                        icon = Icons.Rounded.PlayArrow,
                        title = stringResource(R.string.apps_unfreeze_launch),
                        onClick = {
                            onUnfreezeLaunch(app)
                            selectedApp = null
                        },
                    )
                    SheetActionItem(
                        icon = if (app.isHidden) Icons.Rounded.WbSunny else Icons.Rounded.AcUnit,
                        title = stringResource(if (app.isHidden) R.string.apps_unfreeze else R.string.apps_freeze),
                        onClick = {
                            onToggleFreeze(app)
                            selectedApp = null
                        },
                    )
                    SettingToggleRow(
                        title = stringResource(R.string.apps_auto_freeze),
                        checked = app.packageName in state.autoFreezePackages,
                        onCheckedChange = { onToggleAutoFreeze(app.packageName) },
                    )
                    SheetActionItem(
                        icon = Icons.Rounded.PlayArrow,
                        title = stringResource(R.string.apps_create_shortcut),
                        onClick = {
                            onCreateShortcut(app, customLabel)
                            selectedApp = null
                        },
                    )
                    SheetActionItem(
                        icon = Icons.Rounded.Edit,
                        title = stringResource(R.string.apps_rename_clone),
                        onClick = {
                            renameInput = customLabel ?: app.label
                            renameTarget = app
                            selectedApp = null
                        },
                    )
                    SheetActionItem(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.apps_uninstall),
                        onClick = {
                            onUninstall(app)
                            selectedApp = null
                        },
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // Rename dialog for cloned apps
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.apps_rename_clone)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    onRename(target.packageName, renameInput)
                    renameTarget = null
                }) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun AppRowCard(
    app: AppInfoParcel,
    displayLabel: String,
    isWorkTab: Boolean,
    isAutoFreeze: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isWorkTab) MidnightBlue else LandianBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = displayLabel.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isWorkTab) Color.White else LandianBlue,
                )
                if (isWorkTab) {
                    LandianDropBadge(
                        size = 14.dp,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isWorkTab && app.isHidden) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = LandianBlue.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = stringResource(R.string.apps_frozen_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = LandianBlue,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            } else if (isWorkTab && isAutoFreeze) {
                Icon(
                    Icons.Rounded.AcUnit,
                    contentDescription = null,
                    tint = LandianBlue,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetActionItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = LandianBlue)
        Spacer(Modifier.width(14.dp))
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
    }
}
