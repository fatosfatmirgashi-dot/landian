package eu.reluxgroup.landian.service.tiles

import android.content.ContentUris
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.RustStoreRepository
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.service.TransferWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Quick Settings Tile: "Letzte Datei rüberschicken"
 * Uses MediaStore (Images / Downloads) & app-scoped Landian folder under Scoped Storage
 * without requiring MANAGE_EXTERNAL_STORAGE.
 */
@AndroidEntryPoint
class SendLastFileTileService : TileService() {

    @Inject lateinit var storeRepository: RustStoreRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.tile_send_last_file_label)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val latest = stageNewestMediaStoreOrScopedFile()
            if (latest != null) {
                val (file, deleteAfterSend) = latest
                TransferWorker.enqueue(
                    context = applicationContext,
                    sourcePath = file.absolutePath,
                    direction = TransferDirection.PERSONAL_TO_WORK,
                    isMove = deleteAfterSend,
                )
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@SendLastFileTileService,
                        "${getString(R.string.share_to_other_profile)}: ${file.name}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } else {
                val lastRecord = storeRepository.getLatest()
                if (lastRecord != null && File(lastRecord.sourcePath).exists()) {
                    TransferWorker.enqueue(
                        context = applicationContext,
                        sourcePath = lastRecord.sourcePath,
                        direction = TransferDirection.PERSONAL_TO_WORK,
                        isMove = false,
                    )
                }
            }
        }
    }

    private fun stageNewestMediaStoreOrScopedFile(): Pair<File, Boolean>? {
        // 1) Query newest MediaStore Image (Screenshots / Camera) via Scoped Storage
        val mediaUris = buildList {
            add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
            }
        }
        var bestUri: android.net.Uri? = null
        var bestName: String? = null
        var bestAdded = -1L

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        for (collection in mediaUris) {
            runCatching {
                contentResolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.MediaColumns.DATE_ADDED} DESC",
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                        val name = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME))
                        val added = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED))
                        if (added > bestAdded && !name.isNullOrBlank()) {
                            bestAdded = added
                            bestName = name
                            bestUri = ContentUris.withAppendedId(collection, id)
                        }
                    }
                }
            }
        }

        val uri = bestUri
        val name = bestName
        if (uri != null && name != null) {
            val staged = File(cacheDir, name)
            val ok = runCatching {
                contentResolver.openInputStream(uri)?.use { inp ->
                    staged.outputStream().use { out -> inp.copyTo(out) }
                }
                staged.exists() && staged.length() > 0L
            }.getOrDefault(false)
            if (ok) return staged to true
        }

        // 2) Fallback: app-scoped Landian downloads folder
        val scopedDir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir, "Landian")
        val local = scopedDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.maxByOrNull { it.lastModified() }
        return local?.let { it to false }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
