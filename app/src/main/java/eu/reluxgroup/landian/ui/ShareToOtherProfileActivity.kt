package eu.reluxgroup.landian.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.db.TransferDirection
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.service.TransferWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

/**
 * Share-Target "Ins andere Profil senden" (File Shuttle 2.0):
 * Accepts ACTION_SEND / ACTION_SEND_MULTIPLE from any app in either profile,
 * stages the shared file(s) safely into cache, and enqueues TransferWorker to place them
 * directly inside Download/Landian of the opposite profile.
 */
@AndroidEntryPoint
class ShareToOtherProfileActivity : ComponentActivity() {

    @Inject lateinit var policyManager: BridgePolicyManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent ?: run { finish(); return }
        val uris = extractUris(incoming)
        if (uris.isEmpty()) {
            finish()
            return
        }

        val direction = if (policyManager.isProfileOwner()) {
            TransferDirection.WORK_TO_PERSONAL
        } else {
            TransferDirection.PERSONAL_TO_WORK
        }

        CoroutineScope(Dispatchers.IO).launch {
            var count = 0
            val stagingDir = File(cacheDir, "share_staging").apply { mkdirs() }
            for (uri in uris) {
                runCatching {
                    val displayName = resolveDisplayName(uri) ?: "landian_${System.currentTimeMillis()}"
                    val staged = File(stagingDir, displayName)
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(staged).use { out ->
                            CrossProfileIntentRouter.pipeStreams(input, out)
                        }
                    }
                    TransferWorker.enqueue(
                        context = applicationContext,
                        sourcePath = staged.absolutePath,
                        targetDir = "",
                        direction = direction,
                        isMove = true, // Clean up staging copy once transferred
                    )
                    count++
                }.onFailure {
                    LocalCrashLogger.recordException(this@ShareToOtherProfileActivity, "ShareToOtherProfile", it)
                }
            }
            runOnUiThread {
                if (count > 0) {
                    Toast.makeText(
                        this@ShareToOtherProfileActivity,
                        getString(R.string.share_to_other_profile) + " ($count)",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                finish()
            }
        }
    }

    private fun extractUris(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> {
            @Suppress("DEPRECATION")
            listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM))
        }
        Intent.ACTION_SEND_MULTIPLE -> {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
        else -> emptyList()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
