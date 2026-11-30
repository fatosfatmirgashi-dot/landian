package eu.reluxgroup.landian.core.data.db

enum class TransferDirection {
    PERSONAL_TO_WORK,
    WORK_TO_PERSONAL,
}

enum class TransferStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED,
}

/**
 * Plain UI/domain model for transfer records backed by Rust's `LandianStore` (rusqlite SQLite).
 */
data class TransferRecord(
    val id: Long = 0,
    val fileName: String,
    val sourcePath: String,
    val targetPath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val direction: String,
    val isMove: Boolean,
    val status: String,
    val blake3Hex: String = "",
    val errorMessage: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)
