package eu.reluxgroup.landian.ipc;

import android.os.ParcelFileDescriptor;
import eu.reluxgroup.landian.ipc.AppInfoParcel;
import eu.reluxgroup.landian.ipc.IAppInstallCallback;
import eu.reluxgroup.landian.ipc.IGetAppsCallback;
import eu.reluxgroup.landian.ipc.ILoadIconCallback;
import eu.reluxgroup.landian.ipc.IStartActivityProxy;
import eu.reluxgroup.landian.ipc.UriForwardProxy;

interface ILandianService {
    void ping();
    void stopService(boolean killProcess);
    void getApps(IGetAppsCallback callback, boolean showAll);
    void loadIcon(in AppInfoParcel app, ILoadIconCallback callback);
    void cloneOrInstallApp(in AppInfoParcel app, IAppInstallCallback callback);
    void installApk(in UriForwardProxy uriForwarder, IAppInstallCallback callback);
    void uninstallApp(in AppInfoParcel app, IAppInstallCallback callback);
    void freezeApp(String packageName);
    void unfreezeApp(String packageName);
    void freezeApps(in List<String> packageNames);
    void unfreezeApps(in List<String> packageNames);
    void applyBridgePolicyJson(String policyJson);
    String collectDiagnosticsReport();
    String getFilterDiagnosticsJson();
    String runCrossProfileSelfTestJson();
    String syncContactsFromPfd(in ParcelFileDescriptor contactsPfd, in List<String> allowedLabels);
    void triggerPanicLockdown();
    List<String> getCrossProfilePackages();
    void setCrossProfilePackages(in List<String> packages);
    boolean hasUsageStatsPermission();
    void setStartActivityProxy(IStartActivityProxy proxy);
}
