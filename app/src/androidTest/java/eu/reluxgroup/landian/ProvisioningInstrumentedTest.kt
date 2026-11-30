package eu.reluxgroup.landian

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.receiver.LandianDeviceAdminReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProvisioningInstrumentedTest {

    @Test
    fun provisioningIntentTargetsLandianDeviceAdminReceiver() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = BridgePolicyManager(context)
        val intent = manager.createProvisioningIntent()

        assertEquals(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE, intent.action)
        @Suppress("DEPRECATION")
        val admin = intent.getParcelableExtra<ComponentName>(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
        )
        assertEquals(LandianDeviceAdminReceiver::class.java.name, admin?.className)
    }

    @Test
    fun manifestContainsZeroNetworkPermissions() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = info.requestedPermissions?.toSet().orEmpty()
        assertFalse("INTERNET must never be requested", android.Manifest.permission.INTERNET in perms)
        assertFalse("ACCESS_NETWORK_STATE must never be requested", android.Manifest.permission.ACCESS_NETWORK_STATE in perms)
    }

    @Test
    fun localCrashLoggerPersistsOfflineAndBuildsShareIntent() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        LocalCrashLogger.clearLogs(context)
        LocalCrashLogger.recordWarning(context, "ProvisioningTest", "Synthetic diagnostic warning")
        val content = LocalCrashLogger.readLogs(context)
        assertTrue(content.contains("Synthetic diagnostic warning"))

        val shareIntent = LocalCrashLogger.buildShareIntent(context)
        assertEquals(android.content.Intent.ACTION_SEND, shareIntent.action)
    }
}
