package eu.reluxgroup.landian.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import eu.reluxgroup.landian.ui.CrossProfileProxyActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Profile Owner / Device Policy Controller receiver for Landian.
 * Imports the 256-bit IPC key from EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE into Android Keystore
 * and delegates finalization safely to CrossProfileProxyActivity.
 */
class LandianDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        val paired = CrossProfileAuth.consumeProvisioningAdminExtras(context.applicationContext, intent)
        if (paired) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { LandianPreferences(context.applicationContext).setIpcPaired(true) }
            }
        }
        LocalCrashLogger.recordInfo(
            context,
            "LandianDeviceAdminReceiver",
            "onProfileProvisioningComplete received (keystorePaired=$paired); delegating to FinalizeProvision.",
        )
        runCatching {
            val finalizeIntent = Intent(context.applicationContext, CrossProfileProxyActivity::class.java).apply {
                action = CrossProfileProxyActivity.ACTION_FINALIZE_PROVISION
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(finalizeIntent)
        }
    }
}
