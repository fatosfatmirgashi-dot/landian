package eu.reluxgroup.landian.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receives android.app.action.PROVISIONING_SUCCESSFUL upon Work Profile creation.
 * Imports the 256-bit IPC key exclusively from EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
 * into Work's Android Keystore and delegates finalization cleanly to CrossProfileProxyActivity.
 */
class FinalizeProvisionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val paired = CrossProfileAuth.consumeProvisioningAdminExtras(applicationContext, intent)
        if (paired) {
            LocalCrashLogger.recordInfo(
                applicationContext,
                "FinalizeProvision",
                "Imported IPC pairing key into Android Keystore from provisioning admin extras.",
            )
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { LandianPreferences(applicationContext).setIpcPaired(true) }
            }
        }
        val i = Intent(applicationContext, CrossProfileProxyActivity::class.java).apply {
            action = CrossProfileProxyActivity.ACTION_FINALIZE_PROVISION
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(i)
        finish()
    }
}
