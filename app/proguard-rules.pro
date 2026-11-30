# Landian (eu.reluxgroup.landian) — R8 / ProGuard rules

# Preserve AIDL cross-profile IPC interfaces and Parcelables
-keep class eu.reluxgroup.landian.ipc.** { *; }
-keep interface eu.reluxgroup.landian.ipc.** { *; }
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# Preserve DeviceAdminReceiver, Providers, Services, QS Tiles, Glance Widgets
-keep public class * extends android.app.admin.DeviceAdminReceiver
-keep public class * extends android.provider.DocumentsProvider
-keep public class * extends android.service.quicksettings.TileService
-keep public class * extends androidx.glance.appwidget.GlanceAppWidget
-keep public class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
-keep public class * extends androidx.glance.appwidget.action.ActionCallback

# Preserve kotlinx.serialization models (SettingsBackup & Migration manifest)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class eu.reluxgroup.landian.core.data.**$$serializer { *; }
-keepclassmembers class eu.reluxgroup.landian.core.data.** {
    *** Companion;
}

# Preserve UniFFI Rust bindings & JNA runtime
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class eu.reluxgroup.landian.rust.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# Keep WorkManager Hilt Workers
-keep public class * extends androidx.work.CoroutineWorker {
    public <init>(...);
}

# Clean up debug logging in release while keeping local crash stacktraces readable
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
