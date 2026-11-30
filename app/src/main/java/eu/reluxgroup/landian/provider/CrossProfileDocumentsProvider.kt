package eu.reluxgroup.landian.provider

import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.ipc.IFileShuttleCallback
import eu.reluxgroup.landian.ipc.IFileShuttleService
import eu.reluxgroup.landian.service.FileShuttleService
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Bidirectional Cross-Profile DocumentsProvider (File Shuttle 2.0).
 * Active in BOTH Privat and Arbeit profiles so file managers and apps in either profile can
 * read, write, create, and delete files in the counterpart profile's storage seamlessly.
 */
class CrossProfileDocumentsProvider : DocumentsProvider() {
    companion object {
        const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.documents"
        const val DUMMY_ROOT = "/landian_storage_root/"
        private const val BIND_TIMEOUT_SECONDS = 5L

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_ICON,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_FLAGS,
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }

    @Volatile
    private var remoteService: IFileShuttleService? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val releaseTask = Runnable { remoteService = null }

    override fun onCreate(): Boolean = true

    private fun ensureService(): IFileShuttleService? {
        val current = remoteService
        if (current != null) {
            val alive = runCatching { current.ping(); true }.getOrDefault(false)
            if (alive) {
                scheduleIdleRelease()
                return current
            }
            remoteService = null
        }

        val ctx = context ?: return null
        val latch = CountDownLatch(1)
        val callback = object : IFileShuttleCallback.Stub() {
            override fun onConnected(service: IFileShuttleService?) {
                remoteService = service
                latch.countDown()
            }
        }

        val bundle = Bundle().apply { putBinder("callback", callback.asBinder()) }
        val intent = Intent(CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE).apply {
            putExtra("extra", bundle)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val routed = CrossProfileIntentRouter.routeSigned(ctx, intent) || run {
            intent.action = CrossProfileProxyActivity.ACTION_START_FILE_SHUTTLE_2
            CrossProfileIntentRouter.routeSigned(ctx, intent)
        }
        if (!routed) return null

        runCatching {
            ctx.startActivity(intent)
            latch.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }.onFailure {
            LocalCrashLogger.recordException(ctx, "DocumentsProvider.bind", it)
        }

        if (remoteService != null) scheduleIdleRelease()
        return remoteService
    }

    private fun scheduleIdleRelease() {
        mainHandler.removeCallbacks(releaseTask)
        mainHandler.postDelayed(releaseTask, FileShuttleService.IDLE_TIMEOUT_MS / 2)
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val ctx = context!!
        val isWork = BridgePolicyManager(ctx).isProfileOwner()
        val targetProfileTitle = if (isWork) {
            ctx.getString(R.string.profile_personal)
        } else {
            ctx.getString(R.string.profile_work)
        }
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        result.newRow().apply {
            add(DocumentsContract.Root.COLUMN_ROOT_ID, DUMMY_ROOT)
            add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, DUMMY_ROOT)
            add(DocumentsContract.Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(DocumentsContract.Root.COLUMN_TITLE, "${ctx.getString(R.string.app_name)} · $targetProfileTitle")
            add(DocumentsContract.Root.COLUMN_SUMMARY, targetProfileTitle)
            add(
                DocumentsContract.Root.COLUMN_FLAGS,
                DocumentsContract.Root.FLAG_SUPPORTS_CREATE or
                    DocumentsContract.Root.FLAG_LOCAL_ONLY or
                    DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD,
            )
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val service = ensureService() ?: return result
        val entry = runCatching { service.getFileMeta(documentId) }.getOrNull() ?: return result
        includeEntry(result, entry)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val service = ensureService() ?: return result
        val entries = runCatching { service.listFiles(parentDocumentId) }.getOrDefault(emptyList())
        context?.contentResolver?.let { cr ->
            result.setNotificationUri(cr, DocumentsContract.buildDocumentUri(AUTHORITY, parentDocumentId))
        }
        for (entry in entries) {
            includeEntry(result, entry)
        }
        return result
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        val service = ensureService() ?: throw FileNotFoundException("Other profile unavailable")
        return runCatching { service.openFile(documentId, mode) }.getOrNull()
            ?: throw FileNotFoundException("Cannot open $documentId in mode $mode")
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?,
    ): AssetFileDescriptor {
        val service = ensureService() ?: throw FileNotFoundException("Other profile unavailable")
        val fd = runCatching { service.openThumbnail(documentId, sizeHint) }.getOrNull()
            ?: throw FileNotFoundException("No thumbnail for $documentId")
        return AssetFileDescriptor(fd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String,
    ): String {
        val service = ensureService() ?: throw FileNotFoundException("Other profile unavailable")
        val created = runCatching { service.createFile(parentDocumentId, mimeType, displayName) }.getOrNull()
            ?: throw FileNotFoundException("Failed to create $displayName")
        context?.contentResolver?.notifyChange(
            DocumentsContract.buildDocumentUri(AUTHORITY, parentDocumentId),
            null,
        )
        return created
    }

    override fun deleteDocument(documentId: String) {
        val service = ensureService() ?: throw FileNotFoundException("Other profile unavailable")
        val parent = runCatching { service.deleteFile(documentId) }.getOrNull()
        if (parent != null) {
            context?.contentResolver?.notifyChange(
                DocumentsContract.buildDocumentUri(AUTHORITY, parent),
                null,
            )
        }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val service = ensureService() ?: return false
        return runCatching { service.isChildOf(parentDocumentId, documentId) }.getOrDefault(false)
    }

    private fun includeEntry(cursor: MatrixCursor, entry: FileEntryParcel) {
        cursor.newRow().apply {
            add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, entry.documentId)
            add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, entry.displayName)
            add(DocumentsContract.Document.COLUMN_FLAGS, entry.flags)
            add(DocumentsContract.Document.COLUMN_MIME_TYPE, entry.mimeType)
            add(DocumentsContract.Document.COLUMN_SIZE, entry.sizeBytes)
            add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, entry.lastModified)
        }
    }
}
