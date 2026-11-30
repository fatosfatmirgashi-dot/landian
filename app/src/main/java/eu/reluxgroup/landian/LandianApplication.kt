package eu.reluxgroup.landian

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.StrictMode
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.service.FileShuttleService
import eu.reluxgroup.landian.service.LandianProfileService
import javax.inject.Inject

@HiltAndroidApp
class LandianApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    private var profileServiceConn: ServiceConnection? = null
    private var fileShuttleConn: ServiceConnection? = null

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        LocalCrashLogger.installUncaughtHandler(this)

        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectActivityLeaks()
                    .detectLeakedRegistrationObjects()
                    .penaltyLog()
                    .build(),
            )
        }
    }

    @Synchronized
    fun bindLocalProfileService(conn: ServiceConnection, foreground: Boolean) {
        unbindLocalProfileService()
        val intent = Intent(this, LandianProfileService::class.java).apply {
            putExtra(LandianProfileService.EXTRA_FOREGROUND, foreground)
        }
        profileServiceConn = conn
        bindService(intent, conn, BIND_AUTO_CREATE)
    }

    @Synchronized
    fun unbindLocalProfileService() {
        profileServiceConn?.let {
            runCatching { unbindService(it) }
            profileServiceConn = null
        }
    }

    @Synchronized
    fun bindLocalFileShuttleService(conn: ServiceConnection) {
        unbindLocalFileShuttleService()
        val intent = Intent(this, FileShuttleService::class.java)
        fileShuttleConn = conn
        bindService(intent, conn, BIND_AUTO_CREATE)
    }

    @Synchronized
    fun unbindLocalFileShuttleService() {
        fileShuttleConn?.let {
            runCatching { unbindService(it) }
            fileShuttleConn = null
        }
    }

    companion object {
        fun componentNameOf(app: Application, cls: Class<*>): ComponentName =
            ComponentName(app, cls)
    }
}
