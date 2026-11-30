package eu.reluxgroup.landian.core.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.core.data.RustStoreRepository
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Strictly local, offline crash & event logger backed by Rust's `LandianStore` SQLite table.
 * Exports a shareable text file inside `cache/crash_logs/` on demand with zero network permissions.
 */
object LocalCrashLogger {
    private const val LOG_DIR = "crash_logs"
    private const val LOG_FILE = "landian_crash.log"

    fun installUncaughtHandler(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                recordException(appContext, "UNCAUGHT [${thread.name}]", throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun recordException(context: Context, tag: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val header = deviceHeader()
        val message = throwable.message ?: throwable.javaClass.simpleName
        RustStoreRepository.getInstance(context).appendEventLog(
            level = "ERROR",
            tag = tag,
            message = message,
            details = "$header\n${sw.toString().trimEnd()}",
        )
    }

    fun recordWarning(context: Context, tag: String, message: String) {
        RustStoreRepository.getInstance(context).appendEventLog(
            level = "WARN",
            tag = tag,
            message = message,
            details = deviceHeader(),
        )
    }

    fun recordInfo(context: Context, tag: String, message: String) {
        RustStoreRepository.getInstance(context).appendEventLog(
            level = "INFO",
            tag = tag,
            message = message,
            details = "",
        )
    }

    fun readLogs(context: Context): String =
        RustStoreRepository.getInstance(context).exportEventLogsText(300u)

    fun clearLogs(context: Context) {
        RustStoreRepository.getInstance(context).clearEventLogs()
        runCatching {
            val file = getExportFile(context)
            if (file.exists()) file.delete()
        }
    }

    fun buildShareIntent(context: Context): Intent {
        val file = getExportFile(context)
        file.parentFile?.mkdirs()
        val text = readLogs(context).ifBlank { "Landian Crash & Event Log — empty\n" }
        file.writeText(text)
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.files",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Landian Crash Log (${BuildConfig.VERSION_NAME})")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun deviceHeader(): String =
        "App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) | " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | " +
            "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun getExportFile(context: Context): File =
        File(File(context.cacheDir, LOG_DIR), LOG_FILE)
}
