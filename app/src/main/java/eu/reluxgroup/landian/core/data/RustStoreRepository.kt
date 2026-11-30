package eu.reluxgroup.landian.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.reluxgroup.landian.core.data.db.TransferRecord
import eu.reluxgroup.landian.rust.EventLogRecord
import eu.reluxgroup.landian.rust.FilterDiagnosticRecord
import eu.reluxgroup.landian.rust.LandianStore
import eu.reluxgroup.landian.rust.TransferRecordModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kotlin repository wrapping Rust's `LandianStore` (rusqlite WAL SQLite), replacing Android Room.
 * Manages transfer history, local crash/event logs, and per-filter Bridge policy diagnostics.
 */
@Singleton
class RustStoreRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store: LandianStore by lazy {
        val dbFile = File(context.filesDir, "landian_core.db")
        LandianStore.open(dbFile.absolutePath)
    }

    private val transfersState = MutableStateFlow<List<TransferRecord>>(emptyList())

    init {
        runCatching { refreshTransfers() }
    }

    fun observeAll(): Flow<List<TransferRecord>> {
        refreshTransfers()
        return transfersState.asStateFlow()
    }

    fun refreshTransfers(limit: UInt = 200u): List<TransferRecord> {
        val list = runCatching {
            store.listTransfers(limit).map { it.toUiRecord() }
        }.getOrDefault(emptyList())
        transfersState.value = list
        return list
    }

    fun insert(record: TransferRecord): Long {
        val now = record.timestampMs
        val id = store.insertTransfer(
            TransferRecordModel(
                id = 0L,
                fileName = record.fileName,
                mimeType = record.mimeType,
                totalBytes = record.sizeBytes,
                transferredBytes = 0L,
                direction = record.direction,
                isMove = record.isMove,
                status = record.status,
                sourceUri = record.sourcePath,
                destinationPath = record.targetPath,
                blake3Hex = record.blake3Hex,
                errorMessage = record.errorMessage.orEmpty(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        refreshTransfers()
        return id
    }

    fun updateProgress(id: Long, transferredBytes: Long, status: String) {
        store.updateTransferProgress(id, transferredBytes, status, System.currentTimeMillis())
    }

    fun updateStatus(
        id: Long,
        status: String,
        targetPath: String,
        errorMessage: String? = null,
        blake3Hex: String = "",
        transferredBytes: Long = 0L,
    ) {
        store.finishTransfer(
            id = id,
            transferredBytes = transferredBytes,
            status = status,
            destinationPath = targetPath,
            blake3Hex = blake3Hex,
            errorMessage = errorMessage.orEmpty(),
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        refreshTransfers()
    }

    fun getLatest(): TransferRecord? =
        runCatching { store.listTransfers(1u).firstOrNull()?.toUiRecord() }.getOrNull()

    fun searchByFileName(query: String, limit: UInt = 50u): List<TransferRecord> =
        runCatching { store.searchTransfersByName(query, limit).map { it.toUiRecord() } }
            .getOrDefault(emptyList())

    fun countTransfers(): Long =
        runCatching { store.countTransfers().toLong() }.getOrDefault(0L)

    fun clearTransfers() {
        store.clearTransfers()
        refreshTransfers()
    }

    // --- Event / Crash Logs ---

    fun appendEventLog(level: String, tag: String, message: String, details: String = "") {
        runCatching {
            store.appendEventLog(
                timestampEpochMs = System.currentTimeMillis(),
                level = level,
                tag = tag,
                message = message,
                details = details,
            )
        }
    }

    fun listEventLogs(limit: UInt = 200u): List<EventLogRecord> =
        runCatching { store.listEventLogs(limit) }.getOrDefault(emptyList())

    fun exportEventLogsText(limit: UInt = 300u): String =
        runCatching { store.exportEventLogsText(limit) }.getOrDefault("")

    fun clearEventLogs() {
        runCatching { store.clearEventLogs() }
    }

    // --- Per-Filter Bridge Policy Diagnostics ---

    fun saveFilterDiagnostics(entries: List<FilterDiagnosticRecord>) {
        runCatching { store.saveFilterDiagnostics(entries) }
    }

    fun listFilterDiagnostics(): List<FilterDiagnosticRecord> =
        runCatching { store.listFilterDiagnostics() }.getOrDefault(emptyList())

    private fun TransferRecordModel.toUiRecord(): TransferRecord = TransferRecord(
        id = id,
        fileName = fileName,
        sourcePath = sourceUri,
        targetPath = destinationPath,
        mimeType = mimeType,
        sizeBytes = totalBytes.coerceAtLeast(transferredBytes),
        direction = direction,
        isMove = isMove,
        status = status,
        blake3Hex = blake3Hex,
        errorMessage = errorMessage.ifBlank { null },
        timestampMs = createdAtEpochMs,
    )

    companion object {
        @Volatile
        private var singletonInstance: RustStoreRepository? = null

        fun getInstance(context: Context): RustStoreRepository =
            singletonInstance ?: synchronized(this) {
                singletonInstance ?: RustStoreRepository(context.applicationContext).also {
                    singletonInstance = it
                }
            }
    }
}
