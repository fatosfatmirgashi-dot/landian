package eu.reluxgroup.landian.service

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Size
import android.webkit.MimeTypeMap
import eu.reluxgroup.landian.LandianApplication
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.ipc.IFileShuttleService
import eu.reluxgroup.landian.provider.CrossProfileDocumentsProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * File Shuttle 2.0 AIDL Service.
 * Exposes read & write file access, thumbnails, Download/Landian folder creation,
 * clipboard exchange, and incoming transfer notifications across the profile boundary.
 */
class FileShuttleService : Service() {

    companion object {
        const val IDLE_TIMEOUT_MS = 20_000L
        const val LANDIAN_FOLDER_RELATIVE = "Download/Landian"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idleShutdown = Runnable {
        (application as? LandianApplication)?.unbindLocalFileShuttleService()
        stopSelf()
    }

    private val stub = object : IFileShuttleService.Stub() {
        override fun ping() {
            resetIdleTimer()
        }

        override fun listFiles(path: String?): MutableList<FileEntryParcel> {
            resetIdleTimer()
            val dir = File(resolvePath(path.orEmpty()))
            val children = dir.listFiles() ?: return mutableListOf()
            return children
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                .map { buildFileEntry(it) }
                .toMutableList()
        }

        override fun getFileMeta(path: String?): FileEntryParcel {
            resetIdleTimer()
            return buildFileEntry(File(resolvePath(path.orEmpty())))
        }

        override fun openFile(path: String?, mode: String?): ParcelFileDescriptor? {
            resetIdleTimer()
            val file = File(resolvePath(path.orEmpty()))
            val parsedMode = ParcelFileDescriptor.parseMode(mode ?: "r")
            return runCatching {
                if ((parsedMode and ParcelFileDescriptor.MODE_WRITE_ONLY) != 0) {
                    file.parentFile?.mkdirs()
                    ParcelFileDescriptor.open(file, parsedMode, mainHandler) {
                        scanMedia(file)
                    }
                } else {
                    ParcelFileDescriptor.open(file, parsedMode)
                }
            }.getOrNull()
        }

        override fun openThumbnail(path: String?, sizeHint: Point?): ParcelFileDescriptor? {
            resetIdleTimer()
            val file = File(resolvePath(path.orEmpty()))
            if (!file.exists() || file.isDirectory) return null
            val mime = guessMime(file)
            val width = (sizeHint?.x ?: 256).coerceIn(64, 512)
            val height = (sizeHint?.y ?: 256).coerceIn(64, 512)

            val bitmap: Bitmap = runCatching {
                when {
                    mime.startsWith("video/") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                        ThumbnailUtils.createVideoThumbnail(file, Size(width, height), null)
                    mime.startsWith("image/") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                        ThumbnailUtils.createImageThumbnail(file, Size(width, height), null)
                    mime.startsWith("image/") -> decodeSampled(file, width, height)
                    else -> null
                }
            }.getOrNull() ?: return null

            return bitmapToPipe(bitmap)
        }

        override fun createFile(parentPath: String?, mimeType: String?, displayName: String?): String? {
            resetIdleTimer()
            val baseParent = resolvePath(parentPath.orEmpty())
            val safeName = (displayName ?: "file").replace("/", "_")
            val isDir = DocumentsContract.Document.MIME_TYPE_DIR == mimeType
            var targetName = safeName
            if (!isDir && !mimeType.isNullOrBlank() && mimeType != "application/octet-stream" && !safeName.contains('.')) {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.let { ext ->
                    targetName = "$safeName.$ext"
                }
            }
            var target = File(baseParent, targetName)
            var counter = 1
            while (target.exists() && !isDir) {
                val dot = targetName.lastIndexOf('.')
                val numbered = if (dot > 0) {
                    "${targetName.substring(0, dot)} ($counter)${targetName.substring(dot)}"
                } else {
                    "$targetName ($counter)"
                }
                target = File(baseParent, numbered)
                counter++
            }

            val created = runCatching {
                if (isDir) target.mkdirs() else {
                    target.parentFile?.mkdirs()
                    target.createNewFile()
                }
            }.getOrDefault(false)

            if (!created) return null
            if (!isDir) scanMedia(target)
            return target.absolutePath
        }

        override fun deleteFile(path: String?): String? {
            resetIdleTimer()
            val file = File(resolvePath(path.orEmpty()))
            val parent = file.parentFile?.absolutePath
            if (file.isDirectory) file.deleteRecursively() else file.delete()
            return parent
        }

        override fun isChildOf(parentPath: String?, childPath: String?): Boolean {
            val parent = File(resolvePath(parentPath.orEmpty())).canonicalFile
            val child = File(resolvePath(childPath.orEmpty())).canonicalFile
            val p = parent.absolutePath.trimEnd('/') + "/"
            return parent.exists() && parent.isDirectory && child.exists() && child.absolutePath.startsWith(p)
        }

        override fun ensureLandianDownloadDir(): String {
            resetIdleTimer()
            return scopedLandianDir().absolutePath
        }

        override fun getClipboardText(): String? {
            resetIdleTimer()
            val cm = getSystemService(ClipboardManager::class.java) ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            return clip.getItemAt(0).coerceToText(this@FileShuttleService)?.toString()
        }

        override fun setClipboardText(text: String?) {
            resetIdleTimer()
            if (text == null) return
            mainHandler.post {
                val cm = getSystemService(ClipboardManager::class.java) ?: return@post
                cm.setPrimaryClip(ClipData.newPlainText("Landian", text))
            }
        }

        override fun notifyIncomingTransfer(fileName: String?, absolutePath: String?, mimeType: String?) {
            resetIdleTimer()
            val file = File(absolutePath ?: return)
            val resolvedName = fileName ?: file.name
            val resolvedMime = mimeType ?: guessMime(file)
            mirrorToMediaStoreDownloads(file, resolvedName, resolvedMime)
            scanMedia(file)
            CrossProfileIntentRouter.showIncomingTransferNotification(
                this@FileShuttleService,
                resolvedName,
                file,
                resolvedMime,
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        resetIdleTimer()
        return stub
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(idleShutdown)
        ioScope.cancel()
        super.onDestroy()
    }

    private fun resetIdleTimer() {
        mainHandler.removeCallbacks(idleShutdown)
        mainHandler.postDelayed(idleShutdown, IDLE_TIMEOUT_MS)
    }

    private fun scopedLandianDir(): File {
        val base = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        return File(base, "Landian").apply { mkdirs() }
    }

    /**
     * Publishes transferred files into public Download/Landian via MediaStore.Downloads (API 29+)
     * without requiring MANAGE_EXTERNAL_STORAGE.
     */
    private fun mirrorToMediaStoreDownloads(sourceFile: File, displayName: String, mimeType: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !sourceFile.exists() || !sourceFile.isFile) return
        ioScope.launch {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Landian")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@launch
                contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { inp -> inp.copyTo(out) }
                }
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                contentResolver.update(uri, done, null, null)
            }
        }
    }

    private fun resolvePath(raw: String): String {
        val scopedRoot = scopedLandianDir().absolutePath
        val extDir = Environment.getExternalStorageDirectory()
        val canReadExtRoot = extDir.listFiles() != null
        val rootPath = if (canReadExtRoot) extDir.absolutePath else scopedRoot
        if (raw.isBlank() || raw == CrossProfileDocumentsProvider.DUMMY_ROOT) {
            return rootPath
        }
        return if (raw.startsWith(CrossProfileDocumentsProvider.DUMMY_ROOT)) {
            rootPath + "/" + raw.removePrefix(CrossProfileDocumentsProvider.DUMMY_ROOT)
        } else {
            raw
        }
    }

    private fun buildFileEntry(file: File): FileEntryParcel {
        val extRoot = Environment.getExternalStorageDirectory()
        val displayName = if (file == extRoot) getString(R.string.app_name) else file.name
        return if (file.isDirectory) {
            FileEntryParcel(
                documentId = file.absolutePath,
                displayName = displayName,
                absolutePath = file.absolutePath,
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                sizeBytes = 0L,
                lastModified = file.lastModified(),
                isDirectory = true,
                flags = DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE or
                    DocumentsContract.Document.FLAG_SUPPORTS_DELETE,
            )
        } else {
            val mime = guessMime(file)
            var flags = DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_WRITE
            if (mime.startsWith("image/") || mime.startsWith("video/")) {
                flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
            }
            FileEntryParcel(
                documentId = file.absolutePath,
                displayName = displayName,
                absolutePath = file.absolutePath,
                mimeType = mime,
                sizeBytes = file.length(),
                lastModified = file.lastModified(),
                isDirectory = false,
                flags = flags,
            )
        }
    }

    private fun guessMime(file: File): String {
        val ext = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun scanMedia(file: File) {
        val mime = guessMime(file)
        runCatching {
            MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf(mime), null)
        }
    }

    private fun decodeSampled(file: File, reqW: Int, reqH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while ((opts.outHeight / 2) / sample >= reqH && (opts.outWidth / 2) / sample >= reqW) {
            sample *= 2
        }
        opts.inSampleSize = sample
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun bitmapToPipe(bitmap: Bitmap): ParcelFileDescriptor? {
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return null
        ioScope.launch {
            runCatching {
                FileOutputStream(pipe[1].fileDescriptor).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
                    out.flush()
                }
            }
            runCatching { pipe[1].close() }
            bitmap.recycle()
        }
        return pipe[0]
    }
}
