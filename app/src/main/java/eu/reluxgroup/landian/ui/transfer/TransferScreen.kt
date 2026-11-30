package eu.reluxgroup.landian.ui.transfer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.data.db.TransferRecord
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.ui.components.DripTransferOverlay
import eu.reluxgroup.landian.ui.components.LandianDropBadge
import eu.reluxgroup.landian.ui.components.LandianEmptyState
import eu.reluxgroup.landian.ui.components.SectionCard
import eu.reluxgroup.landian.ui.components.SettingToggleRow
import eu.reluxgroup.landian.ui.theme.LandianBlue
import eu.reluxgroup.landian.ui.theme.MidnightBlue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * File Shuttle 2.0 Transfer Screen:
 * - Tab 0: Dual-column Privat | Arbeit file browser with tap/drag Copy & Move, multi-select, progress & drip animation
 * - Tab 1: Sync & Auto-Mirror (Download/Landian FileObserver, Screenshots, Camera, Clipboard Sync)
 * - Tab 2: Transfer History with Resend & Open actions
 */
@Composable
fun TransferScreen(
    viewModel: TransferViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val safPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.transferPickedSafUri(uri) }

    TransferScreenContent(
        state = state,
        initialSubTab = 0,
        onRefresh = viewModel::refreshBoth,
        onPickSafFile = { safPicker.launch(arrayOf("*/*")) },
        onClearNote = viewModel::clearNote,
        onOpenPersonalDir = viewModel::openPersonalDirectory,
        onPersonalUp = viewModel::navigatePersonalUp,
        onOpenWorkDir = viewModel::openWorkDirectory,
        onWorkUp = viewModel::navigateWorkUp,
        onTogglePersonal = viewModel::toggleSelectPersonal,
        onToggleWork = viewModel::toggleSelectWork,
        onTransferSingle = viewModel::transferSingle,
        onTransferSelected = viewModel::transferSelected,
        onResend = viewModel::resendRecord,
        onOpenRecord = viewModel::openRecord,
        onUpdateSync = viewModel::updateSyncSettings,
    )
}

@Composable
internal fun TransferScreenContent(
    state: TransferUiState,
    initialSubTab: Int = 0,
    onRefresh: () -> Unit = {},
    onPickSafFile: () -> Unit = {},
    onClearNote: () -> Unit = {},
    onOpenPersonalDir: (String) -> Unit = {},
    onPersonalUp: () -> Unit = {},
    onOpenWorkDir: (String) -> Unit = {},
    onWorkUp: () -> Unit = {},
    onTogglePersonal: (String) -> Unit = {},
    onToggleWork: (String) -> Unit = {},
    onTransferSingle: (FileEntryParcel, TransferDirection, Boolean) -> Unit = { _, _, _ -> },
    onTransferSelected: (TransferDirection, Boolean) -> Unit = { _, _ -> },
    onResend: (TransferRecord) -> Unit = {},
    onOpenRecord: (TransferRecord) -> Unit = {},
    onUpdateSync: (Boolean?, MirrorDirection?, MirrorDirection?, Boolean?, Boolean?) -> Unit = { _, _, _, _, _ -> },
) {
    var subTab by remember { mutableIntStateOf(initialSubTab) } // 0 = Dual Pane, 1 = Sync, 2 = History
    val haptics = LocalHapticFeedback.current

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.transfer_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onPickSafFile) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = "SAF")
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                }
            }

            state.activeProgress?.let { pct ->
                LinearProgressIndicator(
                    progress = { pct.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = LandianBlue,
                )
            }

            // Sub-tab selector: Dual Browser | Sync & Mirror | Verlauf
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
                    "${stringResource(R.string.profile_personal)} | ${stringResource(R.string.profile_work)}",
                    "Sync",
                    stringResource(R.string.transfer_history),
                ).forEachIndexed { idx, label ->
                    val active = subTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) LandianBlue else Color.Transparent)
                            .clickable { subTab = idx }
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (!state.statusNote.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = LandianBlue.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clickable(onClick = onClearNote),
                ) {
                    Text(
                        text = state.statusNote.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when (subTab) {
                0 -> DualPaneBrowser(
                    state = state,
                    onOpenPersonalDir = onOpenPersonalDir,
                    onPersonalUp = onPersonalUp,
                    onOpenWorkDir = onOpenWorkDir,
                    onWorkUp = onWorkUp,
                    onTogglePersonal = onTogglePersonal,
                    onToggleWork = onToggleWork,
                    onDragSendPersonalToWork = { entry ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTransferSingle(entry, TransferDirection.PERSONAL_TO_WORK, false)
                    },
                    onDragSendWorkToPersonal = { entry ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTransferSingle(entry, TransferDirection.WORK_TO_PERSONAL, false)
                    },
                    onTransferSelected = { dir, move ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTransferSelected(dir, move)
                    },
                )
                1 -> SyncOptionsTab(state = state, onUpdateSync = onUpdateSync)
                2 -> TransferHistoryTab(
                    history = state.history,
                    onResend = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onResend(it)
                    },
                    onOpen = onOpenRecord,
                )
            }
        }

        // Expressive "file drips across" overlay centered between columns
        DripTransferOverlay(
            triggerKey = state.dripTriggerKey,
            leftToRight = state.dripLeftToRight,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

@Composable
private fun DualPaneBrowser(
    state: TransferUiState,
    onOpenPersonalDir: (String) -> Unit,
    onPersonalUp: () -> Unit,
    onOpenWorkDir: (String) -> Unit,
    onWorkUp: () -> Unit,
    onTogglePersonal: (String) -> Unit,
    onToggleWork: (String) -> Unit,
    onDragSendPersonalToWork: (FileEntryParcel) -> Unit,
    onDragSendWorkToPersonal: (FileEntryParcel) -> Unit,
    onTransferSelected: (TransferDirection, Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Multi-select transfer action bar
        val pSel = state.selectedPersonalPaths.size
        val wSel = state.selectedWorkPaths.size
        if (pSel > 0 || wSel > 0) {
            val dir = if (pSel >= wSel) TransferDirection.PERSONAL_TO_WORK else TransferDirection.WORK_TO_PERSONAL
            val count = if (dir == TransferDirection.PERSONAL_TO_WORK) pSel else wSel
            val arrow = if (dir == TransferDirection.PERSONAL_TO_WORK) "→ ${stringResource(R.string.profile_work)}" else "→ ${stringResource(R.string.profile_personal)}"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onTransferSelected(dir, false) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${stringResource(R.string.transfer_copy)} ($count) $arrow", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onTransferSelected(dir, true) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${stringResource(R.string.transfer_move)} ($count)", maxLines = 1)
                }
            }
        }

        // Two-column browser: Privat (left) | Arbeit (right)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 10.dp),
        ) {
            // Left Column: Privat
            FilePaneColumn(
                title = stringResource(R.string.profile_personal),
                path = state.personalPath,
                files = state.personalFiles,
                selectedPaths = state.selectedPersonalPaths,
                isWorkPane = false,
                onUp = onPersonalUp,
                onOpenDir = onOpenPersonalDir,
                onToggleSelect = onTogglePersonal,
                onSwipeAcross = onDragSendPersonalToWork,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            VerticalDivider(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .fillMaxHeight(),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // Right Column: Arbeit
            FilePaneColumn(
                title = stringResource(R.string.profile_work),
                path = state.workPath,
                files = state.workFiles,
                selectedPaths = state.selectedWorkPaths,
                isWorkPane = true,
                onUp = onWorkUp,
                onOpenDir = onOpenWorkDir,
                onToggleSelect = onToggleWork,
                onSwipeAcross = onDragSendWorkToPersonal,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun FilePaneColumn(
    title: String,
    path: String,
    files: List<FileEntryParcel>,
    selectedPaths: Set<String>,
    isWorkPane: Boolean,
    onUp: () -> Unit,
    onOpenDir: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSwipeAcross: (FileEntryParcel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isWorkPane) MidnightBlue else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onUp, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = if (isWorkPane) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isWorkPane) Color.White else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = path.substringAfterLast('/').ifBlank { "/" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isWorkPane) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (isWorkPane) LandianDropBadge(size = 16.dp)
            }
        }

        Spacer(Modifier.height(6.dp))

        if (files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.transfer_empty_dir),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(files, key = { "${isWorkPane}_${it.absolutePath}" }) { entry ->
                    val isSelected = entry.absolutePath in selectedPaths
                    var dragSum = 0f
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) LandianBlue.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(entry.absolutePath) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        val crossed = if (!isWorkPane) dragSum > 70f else dragSum < -70f
                                        if (crossed && !entry.isDirectory) {
                                            onSwipeAcross(entry)
                                        }
                                        dragSum = 0f
                                    },
                                    onHorizontalDrag = { _, dragAmount -> dragSum += dragAmount },
                                )
                            }
                            .clickable {
                                if (entry.isDirectory) onOpenDir(entry.absolutePath)
                                else onToggleSelect(entry.absolutePath)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = when {
                                    isSelected -> Icons.Rounded.CheckCircle
                                    entry.isDirectory -> Icons.Rounded.Folder
                                    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                                },
                                contentDescription = null,
                                tint = if (isSelected || entry.isDirectory) LandianBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = entry.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncOptionsTab(
    state: TransferUiState,
    onUpdateSync: (Boolean?, MirrorDirection?, MirrorDirection?, Boolean?, Boolean?) -> Unit,
) {
    val cfg = state.settings
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionCard {
                SettingToggleRow(
                    title = stringResource(R.string.transfer_sync_folder),
                    subtitle = stringResource(R.string.transfer_sync_folder_desc),
                    checked = cfg.syncLandianFolderEnabled,
                    onCheckedChange = { onUpdateSync(it, null, null, null, null) },
                )
            }
        }

        item {
            SectionCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.transfer_auto_mirror_screenshots), style = MaterialTheme.typography.titleSmall)
                    DirectionChipRow(
                        selected = cfg.mirrorScreenshots,
                        onSelect = { onUpdateSync(null, it, null, null, null) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Text(stringResource(R.string.transfer_auto_mirror_camera), style = MaterialTheme.typography.titleSmall)
                    DirectionChipRow(
                        selected = cfg.mirrorCamera,
                        onSelect = { onUpdateSync(null, null, it, null, null) },
                    )
                }
            }
        }

        item {
            SectionCard {
                Column {
                    SettingToggleRow(
                        title = stringResource(R.string.transfer_clipboard_sync),
                        checked = cfg.clipboardSyncEnabled,
                        onCheckedChange = { onUpdateSync(null, null, null, it, null) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    SettingToggleRow(
                        title = stringResource(R.string.transfer_clipboard_text_only),
                        checked = cfg.clipboardTextOnly,
                        onCheckedChange = { onUpdateSync(null, null, null, null, it) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DirectionChipRow(
    selected: MirrorDirection,
    onSelect: (MirrorDirection) -> Unit,
) {
    val options = listOf(
        MirrorDirection.OFF to "Off",
        MirrorDirection.PERSONAL_TO_WORK to stringResource(R.string.transfer_direction_p_to_w),
        MirrorDirection.WORK_TO_PERSONAL to stringResource(R.string.transfer_direction_w_to_p),
        MirrorDirection.BOTH to stringResource(R.string.transfer_direction_both),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.take(2).forEach { (dir, label) ->
                FilterChip(
                    selected = selected == dir,
                    onClick = { onSelect(dir) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.drop(2).forEach { (dir, label) ->
                FilterChip(
                    selected = selected == dir,
                    onClick = { onSelect(dir) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
}

@Composable
private fun TransferHistoryTab(
    history: List<TransferRecord>,
    onResend: (TransferRecord) -> Unit,
    onOpen: (TransferRecord) -> Unit,
) {
    if (history.isEmpty()) {
        LandianEmptyState(title = stringResource(R.string.transfer_empty_history))
        return
    }
    val fmt = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault()) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(history, key = { it.id }) { item ->
            val dirArrow = if (item.direction == TransferDirection.PERSONAL_TO_WORK.name) {
                "${stringResource(R.string.profile_personal)} → ${stringResource(R.string.profile_work)}"
            } else {
                "${stringResource(R.string.profile_work)} → ${stringResource(R.string.profile_personal)}"
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LandianDropBadge(size = 20.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.fileName,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "$dirArrow · ${fmt.format(Date(item.timestampMs))} · ${item.status}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onResend(item) }) {
                        Icon(Icons.Rounded.Replay, contentDescription = stringResource(R.string.transfer_resend), tint = LandianBlue)
                    }
                    IconButton(onClick = { onOpen(item) }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.transfer_open))
                    }
                }
            }
        }
    }
}
