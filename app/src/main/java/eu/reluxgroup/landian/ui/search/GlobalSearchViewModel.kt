package eu.reluxgroup.landian.ui.search

import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.service.FileShuttleService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class GlobalSearchUiState(
    val query: String = "",
    val personalApps: List<AppInfoParcel> = emptyList(),
    val workApps: List<AppInfoParcel> = emptyList(),
    val matchingFiles: List<FileEntryParcel> = emptyList(),
    val isSearching: Boolean = false,
)

@HiltViewModel
class GlobalSearchViewModel @Inject constructor(
    private val bridgeClient: CrossProfileBridgeClient,
    private val storeRepository: RustStoreRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(GlobalSearchUiState())
    val uiState: StateFlow<GlobalSearchUiState> = _state.asStateFlow()

    private var cachedPersonalApps: List<AppInfoParcel> = emptyList()
    private var cachedWorkApps: List<AppInfoParcel> = emptyList()

    init {
        viewModelScope.launch {
            cachedPersonalApps = bridgeClient.loadPersonalApps(showSystem = false)
            cachedWorkApps = bridgeClient.loadWorkApps(showSystem = false)
        }
    }

    fun updateQuery(text: String) {
        _state.value = _state.value.copy(query = text, isSearching = true)
        viewModelScope.launch {
            val needle = text.trim().lowercase()
            if (needle.isBlank()) {
                _state.value = GlobalSearchUiState(query = text)
                return@launch
            }
            val pApps = cachedPersonalApps.filter {
                it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle)
            }
            val wApps = cachedWorkApps.filter {
                it.label.lowercase().contains(needle) || it.packageName.lowercase().contains(needle)
            }
            val files = searchFilesAcrossProfiles(needle)
            _state.value = GlobalSearchUiState(
                query = text,
                personalApps = pApps,
                workApps = wApps,
                matchingFiles = files,
                isSearching = false,
            )
        }
    }

    private suspend fun searchFilesAcrossProfiles(needle: String): List<FileEntryParcel> = withContext(Dispatchers.IO) {
        val results = mutableListOf<FileEntryParcel>()
        val ext = Environment.getExternalStorageDirectory()
        val scanDirs = listOf(
            File(ext, "Download"),
            File(ext, FileShuttleService.LANDIAN_FOLDER_RELATIVE),
            File(ext, "Documents"),
            File(ext, "Pictures"),
        )
        scanDirs.forEach { dir ->
            bridgeClient.listLocalFiles(dir.absolutePath)
                .filter { it.displayName.lowercase().contains(needle) }
                .forEach { results.add(it) }
        }
        bridgeClient.listRemoteFiles("")
            .filter { it.displayName.lowercase().contains(needle) }
            .forEach { results.add(it) }

        storeRepository.searchByFileName(needle).forEach { rec ->
            if (results.none { it.absolutePath == rec.targetPath }) {
                results.add(
                    FileEntryParcel(
                        documentId = rec.targetPath,
                        displayName = rec.fileName,
                        absolutePath = rec.targetPath,
                        mimeType = rec.mimeType,
                        sizeBytes = rec.sizeBytes,
                        lastModified = rec.timestampMs,
                        isDirectory = false,
                        flags = 0,
                    ),
                )
            }
        }
        results.distinctBy { it.absolutePath }.take(40)
    }

    fun launchWorkApp(pkg: String) = bridgeClient.launchUnfreezeWorkApp(pkg)
}
