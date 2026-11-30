package eu.reluxgroup.landian.ipc;

import eu.reluxgroup.landian.ipc.IFileShuttleService;

interface IFileShuttleCallback {
    void onConnected(IFileShuttleService service);
}
