package eu.reluxgroup.landian.ipc

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class FileEntryParcel(
    val documentId: String,
    val displayName: String,
    val absolutePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isDirectory: Boolean,
    val flags: Int,
) : Parcelable
