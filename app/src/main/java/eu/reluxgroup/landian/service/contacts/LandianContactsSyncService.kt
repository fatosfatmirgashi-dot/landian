package eu.reluxgroup.landian.service.contacts

import android.accounts.Account
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle
import android.os.IBinder

/**
 * Contacts SyncAdapter stub binding the local "Landian" account to `com.android.contacts`.
 * Actual contact mirroring is triggered locally via Landian's encrypted cross-profile Bridge.
 */
class LandianContactsSyncService : Service() {

    private lateinit var adapter: LandianContactsSyncAdapter

    override fun onCreate() {
        super.onCreate()
        synchronized(LOCK) {
            adapter = LandianContactsSyncAdapter(applicationContext)
        }
    }

    override fun onBind(intent: Intent?): IBinder = adapter.syncAdapterBinder

    private class LandianContactsSyncAdapter(context: Context) :
        AbstractThreadedSyncAdapter(context, true, false) {
        override fun onPerformSync(
            account: Account?,
            extras: Bundle?,
            authority: String?,
            provider: ContentProviderClient?,
            syncResult: SyncResult?,
        ) {
            // Strictly offline: sync updates arrive directly from Personal profile over the Bridge.
        }
    }

    companion object {
        private val LOCK = Any()
    }
}
