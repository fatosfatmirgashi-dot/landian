package eu.reluxgroup.landian.ipc;

import android.graphics.Bitmap;

interface ILoadIconCallback {
    void onIconLoaded(in Bitmap icon);
}
