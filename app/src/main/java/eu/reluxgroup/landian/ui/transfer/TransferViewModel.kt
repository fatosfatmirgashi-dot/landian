package eu.reluxgroup.landian.ui.transfer

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.data.db.TransferRecord
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.provider.CrossProfileDocumentsProvider
import eu.reluxgroup.landian.service.LandianSyncService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class TransferUiState(
    val settings: LandianSettingsSnapshot = LandianSettingsSnapshot(),
    val personalPath: String = Environment.getExternalStorageDirectory().absolutePath,
    val workPath: String = CrossProfileDocumentsProvider.DUMMY_ROOT,
    val personalFiles: List<FileEntryParcel> = emptyList(),
    val workFiles: List<FileEntryParcel> = emptyList(),
    val selectedPersonalPaths: Set<String> = emptySet(),
    val selectedWorkPaths: Set<String> = emptySet(),
    val history: List<TransferRecord> = emptyList(),
    val activeProgress: Float? = null,
    val dripTriggerKey: Int = 0,
    val dripLeftToRight: Boolean = true,
    val statusNote: String? = null,
)

@HiltViewModel
class TransferViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LandianPreferences,
    private val bridgeClient: CrossProfileBridgeClient,
    private val storeRepository: RustStoreRepository,
) : ViewModel() {

    private fun defaultPersonalRoot(): String {
        val ext = Environment.getExternalStorageDirectory()
        return if (!ext.listFiles().isNullOrEmpty()) {
            ext.absolutePath
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "Landian")
                .apply { mkdirs() }
                .absolutePath
        }
    }

    private val personalPath = MutableStateFlow(defaultPersonalRoot())
    private val workPath = MutableStateFlow(CrossProfileDocumentsProvider.DUMMY_ROOT)
    private val personalFiles = MutableStateFlow<List<FileEntryParcel>>(emptyList())
    private val workFiles = MutableStateFlow<List<FileEntryParcel>>(emptyList())
    private val selectedPersonal = MutableStateFlow<Set<String>>(emptySet())
    private val selectedWork = MutableStateFlow<Set<String>>(emptySet())
    private val progress = MutableStateFlow<Float?>(null)
    private val dripState = MutableStateFlow(0 to true)
    private val note = MutableStateFlow<String?>(null)

    val uiState: StateFlow<TransferUiState> = combine(
        prefs.settingsFlow,
        personalPath,
        workPath,
        personalFiles,
        workFiles,
        selectedPersonal,
        selectedWork,
        storeRepository.observeAll(),
        progress,
        dripState,
        note,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        TransferUiState(
            settings = values[0] as LandianSettingsSnapshot,
            personalPath = values[1] as String,
            workPath = values[2] as String,
            personalFiles = values[3] as List<FileEntryParcel>,
            workFiles = values[4] as List<FileEntryParcel>,
            selectedPersonalPaths = values[5] as Set<String>,
            selectedWorkPaths = values[6] as Set<String>,
            history = values[7] as List<TransferRecord>,
            activeProgress = values[8] as Float?,
            dripTriggerKey = (values[9] as Pair<Int, Boolean>).first,
            dripLeftToRight = (values[9] as Pair<Int, Boolean>).second,
            statusNote = values[10] as String?,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransferUiState())

    init {
        refreshBoth()
    }

    fun refreshBoth() {
        viewModelScope.launch {
            personalFiles.value = bridgeClient.listLocalFiles(personalPath.value)
            workFiles.value = bridgeClient.listRemoteFiles(workPath.value)
        }
    }

    fun openPersonalDirectory(path: String) {
        personalPath.value = path
        selectedPersonal.value = emptySet()
        refreshBoth()
    }

    fun navigatePersonalUp() {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val parent = File(personalPath.value).parentFile?.absolutePath ?: root
        if (parent.length >= root.length) {
            openPersonalDirectory(parent)
        }
    }

    fun openWorkDirectory(path: String) {
        workPath.value = path
        selectedWork.value = emptySet()
        refreshBoth()
    }

    fun navigateWorkUp() {
        val current = workPath.value
        if (current == CrossProfileDocumentsProvider.DUMMY_ROOT) return
        val parent = File(current).parentFile?.absolutePath ?: CrossProfileDocumentsProvider.DUMMY_ROOT
        openWorkDirectory(parent)
    }

    fun toggleSelectPersonal(path: String) {
        val next = selectedPersonal.value.toMutableSet()
        if (!next.add(path)) next.remove(path)
        selectedPersonal.value = next
    }

    fun toggleSelectWork(path: String) {
        val next = selectedWork.value.toMutableSet()
        if (!next.add(path)) next.remove(path)
        selectedWork.value = next
    }

    fun transferSingle(entry: FileEntryParcel, direction: TransferDirection, isMove: Boolean) {
        if (entry.isDirectory) return
        transferPaths(listOf(entry.absolutePath), direction, isMove)
    }

    fun transferSelected(direction: TransferDirection, isMove: Boolean) {
        val paths = if (direction == TransferDirection.PERSONAL_TO_WORK) {
            selectedPersonal.value.toList()
        } else {
            selectedWork.value.toList()
        }
        if (paths.isEmpty()) return
        transferPaths(paths, direction, isMove)
    }

    private fun transferPaths(paths: List<String>, direction: TransferDirection, isMove: Boolean) {
        viewModelScope.launch {
            dripState.value = (dripState.value.first + 1) to (direction == TransferDirection.PERSONAL_TO_WORK)
            val targetDir = if (direction == TransferDirection.PERSONAL_TO_WORK) {
                workPath.value.takeUnless { it == CrossProfileDocumentsProvider.DUMMY_ROOT }.orEmpty()
            } else {
                personalPath.value
            }
            var okCount = 0
            paths.forEachIndexed { index, source ->
                progress.value = index.toFloat() / paths.size.coerceAtLeast(1)
                val res = bridgeClient.transferFile(
                    sourcePath = source,
                    targetDirPath = targetDir,
                    direction = direction,
                    isMove = isMove,
                    onProgress = { pct ->
                        progress.value = (index + pct) / paths.size.coerceAtLeast(1)
                    },
                )
                if (res.isSuccess) okCount++
                else note.value = res.exceptionOrNull()?.message
            }
            progress.value = null
            selectedPersonal.value = emptySet()
            selectedWork.value = emptySet()
            if (okCount > 0) {
                note.value = "$okCount / ${paths.size} ✓"
            }
            refreshBoth()
        }
    }

    fun resendRecord(record: TransferRecord) {
        val dir = runCatching { TransferDirection.valueOf(record.direction) }
            .getOrDefault(TransferDirection.PERSONAL_TO_WORK)
        transferPaths(listOf(record.sourcePath), dir, isMove = false)
    }

    fun openRecord(record: TransferRecord) {
        val file = File(record.targetPath).takeIf { it.exists() } ?: File(record.sourcePath)
        if (!file.exists()) {
            note.value = "File not accessible in current profile"
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, record.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            note.value = it.message
        }
    }

    fun updateSyncSettings(
        syncLandianFolder: Boolean? = null,
        mirrorScreenshots: MirrorDirection? = null,
        mirrorCamera: MirrorDirection? = null,
        clipboardSync: Boolean? = null,
        clipboardTextOnly: Boolean? = null,
    ) {
        viewModelScope.launch {
            val cur = prefs.current()
            val nextFolder = syncLandianFolder ?: cur.syncLandianFolderEnabled
            val nextShots = mirrorScreenshots ?: cur.mirrorScreenshots
            val nextCam = mirrorCamera ?: cur.mirrorCamera
            val nextClip = clipboardSync ?: cur.clipboardSyncEnabled
            val nextClipText = clipboardTextOnly ?: cur.clipboardTextOnly

            prefs.setSyncOptions(nextFolder, nextShots, nextCam, nextClip, nextClipText)

            val shouldRun = nextFolder || nextShots != MirrorDirection.OFF || nextCam != MirrorDirection.OFF || nextClip
            val svcIntent = Intent(context, LandianSyncService::class.java)
            if (shouldRun) {
                runCatching { ContextCompat.startForegroundService(context, svcIntent) }
            } else {
                runCatching { context.stopService(svcIntent) }
            }
        }
    }

    fun clearNote() {
        note.value = null
    }

    /**
     * Stages a file picked via SAF (ACTION_OPEN_DOCUMENT) and transfers it to Work
     * without requiring MANAGE_EXTERNAL_STORAGE.
     */
    fun transferPickedSafUri(uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val fileName = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "landian_${System.currentTimeMillis()}"
            val staged = File(context.cacheDir, fileName)
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    staged.outputStream().use { out -> inp.copyTo(out) }
                }
                staged.exists() && staged.length() > 0L
            }.getOrDefault(false)
            if (copied) {
                transferPaths(listOf(staged.absolutePath), TransferDirection.PERSONAL_TO_WORK, isMove = true)
            } else {
                note.value = "SAF read failed"
            }
        }
    }
}
