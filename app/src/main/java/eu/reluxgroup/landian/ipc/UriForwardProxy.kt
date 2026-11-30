package eu.reluxgroup.landian.ipc

import android.content.ContentResolver
import android.net.Uri
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.os.RemoteException
import java.io.FileNotFoundException

/**
 * Forwards a ContentResolver file descriptor across profile boundaries via AIDL Binder.
 * Modernized Kotlin port of Shelter's UriForwardProxy.
 */
class UriForwardProxy : Parcelable {
    private val opener: IUriOpener

    constructor(resolver: ContentResolver, uri: Uri) {
        this.opener = object : IUriOpener.Stub() {
            override fun open(mode: String): ParcelFileDescriptor? {
                return try {
                    resolver.openFileDescriptor(uri, mode)
                } catch (_: FileNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
        }
    }

    private constructor(parcel: Parcel) {
        opener = IUriOpener.Stub.asInterface(parcel.readStrongBinder())
    }

    fun open(mode: String): ParcelFileDescriptor? = try {
        opener.open(mode)
    } catch (_: RemoteException) {
        null
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeStrongBinder(opener.asBinder())
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<UriForwardProxy> = object : Parcelable.Creator<UriForwardProxy> {
            override fun createFromParcel(source: Parcel): UriForwardProxy = UriForwardProxy(source)
            override fun newArray(size: Int): Array<UriForwardProxy?> = arrayOfNulls(size)
        }
    }
}
