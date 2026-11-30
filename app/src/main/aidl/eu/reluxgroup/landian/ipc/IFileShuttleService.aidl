package eu.reluxgroup.landian.ipc;

import android.graphics.Point;
import android.os.ParcelFileDescriptor;
import eu.reluxgroup.landian.ipc.FileEntryParcel;

interface IFileShuttleService {
    void ping();
    List<FileEntryParcel> listFiles(String path);
    FileEntryParcel getFileMeta(String path);
    ParcelFileDescriptor openFile(String path, String mode);
    ParcelFileDescriptor openThumbnail(String path, in Point sizeHint);
    String createFile(String parentPath, String mimeType, String displayName);
    String deleteFile(String path);
    boolean isChildOf(String parentPath, String childPath);
    String ensureLandianDownloadDir();
    String getClipboardText();
    void setClipboardText(String text);
    void notifyIncomingTransfer(String fileName, String absolutePath, String mimeType);
}
