package eu.reluxgroup.landian.ipc;

import android.os.ParcelFileDescriptor;

interface IUriOpener {
    ParcelFileDescriptor open(String mode);
}
