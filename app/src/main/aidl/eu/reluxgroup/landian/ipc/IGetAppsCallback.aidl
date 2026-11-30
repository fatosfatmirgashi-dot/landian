package eu.reluxgroup.landian.ipc;

import eu.reluxgroup.landian.ipc.AppInfoParcel;

interface IGetAppsCallback {
    void onAppsLoaded(in List<AppInfoParcel> apps);
}
