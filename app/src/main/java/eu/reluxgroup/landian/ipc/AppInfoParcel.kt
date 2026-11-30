package eu.reluxgroup.landian.ipc

import android.content.pm.ApplicationInfo
import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class AppInfoParcel(
    val packageName: String,
    val label: String,
    val sourceDir: String,
    val splitSourceDirs: List<String> = emptyList(),
    val isSystem: Boolean = false,
    val isHidden: Boolean = false,
    val isInstalled: Boolean = true,
) : Parcelable {
    companion object {
        fun from(
            info: ApplicationInfo,
            label: String,
            isHidden: Boolean,
        ): AppInfoParcel = AppInfoParcel(
            packageName = info.packageName,
            label = label,
            sourceDir = info.sourceDir.orEmpty(),
            splitSourceDirs = info.splitSourceDirs?.toList().orEmpty(),
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            isHidden = isHidden,
            isInstalled = (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0,
        )
    }
}
