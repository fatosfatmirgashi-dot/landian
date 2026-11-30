package eu.reluxgroup.landian.service

import android.app.Service
import android.content.ClipboardManager
import android.content.Intent
import android.database.ContentObserver
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.provider.MediaStore
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.contacts.PersonalContactsReader
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.ContactSyncMode
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.service.contacts.ContactsSyncWorker
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.rust.ConflictPolicy
import eu.reluxgroup.landian.rust.SyncActionKind
import eu.reluxgroup.landian.rust.SyncFileEntry
import eu.reluxgroup.landian.rust.computeFolderSyncPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import java.util.Collections
import javax.inject.Inject

/**
 * File Shuttle 2.0 background Sync Service:
 * 1) Watches Download/Landian via FileObserver so dropped files mirror automatically to the other profile.
 * 2) Auto-mirrors Screenshots (Pictures/Screenshots) & Camera photos (DCIM/Camera) per configured direction.
 * 3) Optional Clipboard Sync with "text only" guard and echo-loop suppression.
 */
@AndroidEntryPoint
class LandianSyncService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 0x4A03
    }

    @Inject lateinit var prefs: LandianPreferences
    @Inject lateinit var bridgeClient: CrossProfileBridgeClient
    @Inject lateinit var policyManager: BridgePolicyManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observers = mutableListOf<FileObserver>()
    private val recentlyMirrored = Collections.synchronizedSet(HashSet<String>())
    private var lastSyncedClip: String? = null
    private var clipboardListenerRegistered = false
    private var contactsObserverRegistered = false
    private var mediaObserverRegistered = false
    private var lastMediaObservedSec: Long = System.currentTimeMillis() / 1000L

    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            scope.launch { inspectRecentMediaStoreItems() }
        }
    }

    private val contactsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            ContactsSyncWorker.enqueueDebounced(applicationContext)
        }
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        scope.launch {
            val cfg = prefs.current()
            if (!cfg.clipboardSyncEnabled) return@launch
            val cm = getSystemService(ClipboardManager::class.java) ?: return@launch
            val clip = cm.primaryClip ?: return@launch
            if (clip.itemCount == 0) return@launch
            val item = clip.getItemAt(0)
            if (cfg.clipboardTextOnly && item.text == null) return@launch
            val text = item.coerceToText(this@LandianSyncService)?.toString() ?: return@launch
            if (text.isBlank() || text == lastSyncedClip) return@launch
            lastSyncedClip = text
            bridgeClient.pushClipboardToOtherProfile(text)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(
            NOTIFICATION_ID,
            CrossProfileIntentRouter.buildServiceNotification(
                this,
                getString(R.string.service_sync_title),
                getString(R.string.service_sync_desc),
            ),
        )

        scope.launch {
            prefs.settingsFlow.collectLatest { settings ->
                stopObservers()
                val isWork = policyManager.isProfileOwner()
                val outgoingDirection = if (isWork) {
                    TransferDirection.WORK_TO_PERSONAL
                } else {
                    TransferDirection.PERSONAL_TO_WORK
                }

                val baseDownloads = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                if (settings.syncLandianFolderEnabled) {
                    val landianDir = File(baseDownloads, "Landian").apply { mkdirs() }
                    watchDirectory(landianDir, outgoingDirection)
                    if (!isWork) {
                        scope.launch { reconcileLandianFolderWithRust(landianDir) }
                    }
                }

                val watchMedia = shouldWatchDirection(settings.mirrorScreenshots, isWork) ||
                    shouldWatchDirection(settings.mirrorCamera, isWork)
                updateMediaStoreObserver(watchMedia)

                updateClipboardListener(settings.clipboardSyncEnabled)
                val autoContacts = !isWork && settings.contactSyncMode == ContactSyncMode.AUTO
                updateContactsObserver(autoContacts)

                val nothingActive = !settings.syncLandianFolderEnabled &&
                    settings.mirrorScreenshots == MirrorDirection.OFF &&
                    settings.mirrorCamera == MirrorDirection.OFF &&
                    !settings.clipboardSyncEnabled &&
                    !autoContacts
                if (nothingActive) stopSelf()
            }
        }
    }

    private fun shouldWatchDirection(dir: MirrorDirection, isWorkProfile: Boolean): Boolean = when (dir) {
        MirrorDirection.OFF -> false
        MirrorDirection.BOTH -> true
        MirrorDirection.PERSONAL_TO_WORK -> !isWorkProfile
        MirrorDirection.WORK_TO_PERSONAL -> isWorkProfile
    }

    private fun watchDirectory(directory: File, direction: TransferDirection) {
        val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO
        val observer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(directory, mask) {
                override fun onEvent(event: Int, path: String?) {
                    handleFileCreated(directory, path, direction)
                }
            }
        } else {
            @Suppress("DEPRECATION")
            object : FileObserver(directory.absolutePath, mask) {
                override fun onEvent(event: Int, path: String?) {
                    handleFileCreated(directory, path, direction)
                }
            }
        }
        runCatching {
            observer.startWatching()
            observers.add(observer)
        }
    }

    private fun handleFileCreated(directory: File, relativeName: String?, direction: TransferDirection) {
        val name = relativeName ?: return
        if (name.startsWith(".") || name.endsWith(".tmp")) return
        val file = File(directory, name)
        if (!file.exists() || !file.isFile) return
        val key = "${file.name}:${file.length()}"
        if (!recentlyMirrored.add(key)) return

        scope.launch {
            delay(450) // Allow write flush before streaming across profile boundary
            TransferWorker.enqueue(
                context = applicationContext,
                sourcePath = file.absolutePath,
                targetDir = "",
                direction = direction,
                isMove = false,
            )
            delay(15_000)
            recentlyMirrored.remove(key)
        }
    }

    /**
     * Runs Rust's 3-way folder sync diff (`computeFolderSyncPlan`) between Personal and Work
     * `Download/Landian` directories and enqueues missing/newer files off the main thread.
     */
    private suspend fun reconcileLandianFolderWithRust(personalDir: File) {
        val localEntries = personalDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".landian.part") }
            ?.map { f ->
                SyncFileEntry(
                    relativePath = f.name,
                    sizeBytes = f.length().toULong(),
                    modifiedEpochMs = f.lastModified(),
                    contentHash = null,
                )
            }
            .orEmpty()

        val remoteDirPath = runCatching {
            bridgeClient.getRemoteFileShuttle()?.ensureLandianDownloadDir()
        }.getOrNull() ?: return

        val remoteEntries = bridgeClient.listRemoteFiles(remoteDirPath)
            .filter { !it.isDirectory && !it.displayName.startsWith(".") && !it.displayName.endsWith(".landian.part") }
            .map { r ->
                SyncFileEntry(
                    relativePath = r.displayName,
                    sizeBytes = r.sizeBytes.toULong(),
                    modifiedEpochMs = r.lastModified,
                    contentHash = null,
                )
            }

        val plan = computeFolderSyncPlan(
            personalEntries = localEntries,
            workEntries = remoteEntries,
            lastSyncedBaseline = emptyList(),
            conflictPolicy = ConflictPolicy.NEWEST_WINS,
        )

        for (item in plan) {
            when (item.action) {
                SyncActionKind.COPY_PERSONAL_TO_WORK -> {
                    val src = File(personalDir, item.relativePath)
                    if (src.exists()) {
                        TransferWorker.enqueue(
                            context = applicationContext,
                            sourcePath = src.absolutePath,
                            targetDir = remoteDirPath,
                            direction = TransferDirection.PERSONAL_TO_WORK,
                            isMove = false,
                        )
                    }
                }
                SyncActionKind.COPY_WORK_TO_PERSONAL -> {
                    val remoteSrc = "$remoteDirPath/${item.relativePath}"
                    TransferWorker.enqueue(
                        context = applicationContext,
                        sourcePath = remoteSrc,
                        targetDir = personalDir.absolutePath,
                        direction = TransferDirection.WORK_TO_PERSONAL,
                        isMove = false,
                    )
                }
                else -> Unit
            }
        }
    }

    private fun updateClipboardListener(enabled: Boolean) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        if (enabled && !clipboardListenerRegistered) {
            cm.addPrimaryClipChangedListener(clipListener)
            clipboardListenerRegistered = true
        } else if (!enabled && clipboardListenerRegistered) {
            cm.removePrimaryClipChangedListener(clipListener)
            clipboardListenerRegistered = false
        }
    }

    private fun updateMediaStoreObserver(enabled: Boolean) {
        if (enabled && !mediaObserverRegistered) {
            runCatching {
                contentResolver.registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    true,
                    mediaObserver,
                )
                contentResolver.registerContentObserver(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    true,
                    mediaObserver,
                )
                mediaObserverRegistered = true
            }
        } else if (!enabled && mediaObserverRegistered) {
            runCatching { contentResolver.unregisterContentObserver(mediaObserver) }
            mediaObserverRegistered = false
        }
    }

    /**
     * Scoped-Storage MediaStore watcher for Screenshots and Camera auto-mirroring
     * (replaces raw filesystem access / MANAGE_EXTERNAL_STORAGE).
     */
    private suspend fun inspectRecentMediaStoreItems() {
        val settings = prefs.current()
        val isWork = policyManager.isProfileOwner()
        val watchShots = shouldWatchDirection(settings.mirrorScreenshots, isWork)
        val watchCam = shouldWatchDirection(settings.mirrorCamera, isWork)
        if (!watchShots && !watchCam) return

        val direction = if (isWork) TransferDirection.WORK_TO_PERSONAL else TransferDirection.PERSONAL_TO_WORK
        val sinceSec = lastMediaObservedSec
        lastMediaObservedSec = System.currentTimeMillis() / 1000L

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATE_ADDED,
        )
        runCatching {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.MediaColumns.DATE_ADDED} >= ?",
                arrayOf(sinceSec.toString()),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val name = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: continue
                    val relPath = cursor.getString(relIdx).orEmpty()
                    val isShot = relPath.contains("Screenshots", ignoreCase = true)
                    val isCam = relPath.contains("DCIM/Camera", ignoreCase = true)
                    if ((watchShots && isShot) || (watchCam && isCam)) {
                        val key = "ms:$id:$name"
                        if (!recentlyMirrored.add(key)) continue
                        val uri = android.content.ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id,
                        )
                        val staged = File(cacheDir, "landian_media_${id}_$name")
                        val copied = runCatching {
                            contentResolver.openInputStream(uri)?.use { inp ->
                                staged.outputStream().use { out -> inp.copyTo(out) }
                            }
                            staged.exists() && staged.length() > 0L
                        }.getOrDefault(false)
                        if (copied) {
                            TransferWorker.enqueue(
                                context = applicationContext,
                                sourcePath = staged.absolutePath,
                                targetDir = "",
                                direction = direction,
                                isMove = true,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun updateContactsObserver(enabled: Boolean) {
        if (enabled && !contactsObserverRegistered && PersonalContactsReader.hasReadPermission(this)) {
            runCatching {
                contentResolver.registerContentObserver(
                    ContactsContract.Contacts.CONTENT_URI,
                    true,
                    contactsObserver,
                )
                contactsObserverRegistered = true
                ContactsSyncWorker.schedulePeriodic(applicationContext)
                ContactsSyncWorker.scheduleContentUriTrigger(applicationContext)
            }
        } else if (!enabled && contactsObserverRegistered) {
            runCatching { contentResolver.unregisterContentObserver(contactsObserver) }
            contactsObserverRegistered = false
        }
    }

    private fun stopObservers() {
        observers.forEach { runCatching { it.stopWatching() } }
        observers.clear()
    }

    override fun onDestroy() {
        stopObservers()
        updateClipboardListener(false)
        updateContactsObserver(false)
        updateMediaStoreObserver(false)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
