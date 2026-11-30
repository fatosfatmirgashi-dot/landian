package eu.reluxgroup.landian.ipc

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import java.io.File
import java.io.InputStream
import java.io.OutputStream

object CrossProfileIntentRouter {
    const val CHANNEL_SERVICE = "landian_service"
    const val CHANNEL_TRANSFERS = "landian_transfers"

    /**
     * Resolves an Intent to the counterpart Landian component in the OTHER profile and signs it
     * using the Android Keystore IPC key (Action + Extras + Timestamp + Nonce).
     * Returns false when profiles are not yet paired (zero TOFU).
     */
    fun routeSigned(context: Context, intent: Intent): Boolean {
        if (!routeUnsigned(context, intent)) return false
        return CrossProfileAuth.signIntent(context, intent)
    }

    /**
     * Resolves an Intent to Android's cross-profile IntentForwarderActivity (different packageName from self).
     */
    fun routeUnsigned(context: Context, intent: Intent): Boolean {
        val matches = runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
        }.getOrDefault(emptyList())
        val target = matches.firstOrNull { it.activityInfo.packageName != context.packageName }
            ?: return false
        intent.component = ComponentName(target.activityInfo.packageName, target.activityInfo.name)
        return true
    }

    fun hasUsageStatsPermission(context: Context): Boolean =
        checkAppOp(context, AppOpsManager.OPSTR_GET_USAGE_STATS)

    private fun checkAppOp(context: Context, op: String): Boolean = runCatching {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        val mode = appOps.checkOpNoThrow(op, Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_SERVICE) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_SERVICE,
                    context.getString(R.string.app_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                },
            )
        }
        if (nm.getNotificationChannel(CHANNEL_TRANSFERS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_TRANSFERS,
                    context.getString(R.string.transfer_title),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    enableVibration(true)
                },
            )
        }
    }

    fun buildServiceNotification(
        context: Context,
        title: String,
        body: String,
        actionLabel: String? = null,
        actionIntent: PendingIntent? = null,
    ): Notification {
        ensureChannels(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_landian)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (actionLabel != null && actionIntent != null) {
            builder.addAction(0, actionLabel, actionIntent)
        }
        return builder.build()
    }

    fun showIncomingTransferNotification(
        context: Context,
        fileName: String,
        file: File,
        mimeType: String,
    ) {
        ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val contentUri: Uri? = runCatching {
            FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", file)
        }.getOrNull()

        val builder = NotificationCompat.Builder(context, CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_landian)
            .setContentTitle(context.getString(R.string.transfer_incoming_title))
            .setContentText(context.getString(R.string.transfer_incoming_body, fileName))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (contentUri != null) {
            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val openPi = PendingIntent.getActivity(
                context,
                fileName.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.setContentIntent(openPi)
            builder.addAction(0, context.getString(R.string.transfer_open), openPi)

            val shareIntent = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                fileName,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val sharePi = PendingIntent.getActivity(
                context,
                fileName.hashCode() + 17,
                shareIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, context.getString(R.string.transfer_share), sharePi)
        }

        nm.notify((System.currentTimeMillis() and 0xFFFFFF).toInt(), builder.build())
    }

    fun pipeStreams(
        input: InputStream,
        output: OutputStream,
        onBytesCopied: ((Long) -> Unit)? = null,
    ): Long = pipeStreamsWithBlake3(input, output, onBytesCopied).first

    /**
     * Streams chunks (256 KiB) while incrementally hashing every byte via Rust's `StreamingBlake3Hasher`.
     */
    fun pipeStreamsWithBlake3(
        input: InputStream,
        output: OutputStream,
        onBytesCopied: ((Long) -> Unit)? = null,
    ): Pair<Long, String> {
        val hasher = eu.reluxgroup.landian.rust.StreamingBlake3Hasher()
        val buf = ByteArray(256 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            output.write(buf, 0, read)
            hasher.update(if (read == buf.size) buf.copyOf() else buf.copyOfRange(0, read))
            total += read
            onBytesCopied?.invoke(total)
        }
        output.flush()
        val blake3Hex = hasher.finalizeHex()
        hasher.close()
        return total to blake3Hex
    }
}
