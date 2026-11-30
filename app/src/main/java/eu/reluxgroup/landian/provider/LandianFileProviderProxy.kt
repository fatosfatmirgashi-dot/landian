package eu.reluxgroup.landian.provider

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import eu.reluxgroup.landian.BuildConfig
import eu.reluxgroup.landian.ipc.UriForwardProxy
import java.io.FileNotFoundException

/**
 * FileProvider that also proxies cross-profile ParcelFileDescriptors via UriForwardProxy.
 */
class LandianFileProviderProxy : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val path = uri.path.orEmpty()
        if (path.startsWith(FORWARD_PATH_PREFIX)) {
            val proxy = activeProxy ?: throw FileNotFoundException("No active UriForwardProxy")
            return proxy.open(mode) ?: throw FileNotFoundException("Remote FD unavailable")
        }
        return super.openFile(uri, mode)
    }

    companion object {
        const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.files"
        private const val FORWARD_PATH_PREFIX = "/forward/"

        @Volatile
        private var activeProxy: UriForwardProxy? = null

        fun registerForwardProxy(proxy: UriForwardProxy, suffix: String): Uri {
            activeProxy = proxy
            return Uri.parse("content://$AUTHORITY${FORWARD_PATH_PREFIX}temp.$suffix")
        }

        fun clearForwardProxy() {
            activeProxy = null
        }
    }
}
