package eu.reluxgroup.landian.ipc;

import eu.reluxgroup.landian.ipc.ILandianService;

oneway interface ILandianServiceCallback {
    void onConnected(ILandianService service);
}
