package eu.reluxgroup.landian.core.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class OemVendor {
    SAMSUNG,
    XIAOMI_HYPEROS,
    HUAWEI,
    GRAPHENE_OS,
    PIXEL_AOSP,
    OTHER,
}

data class OemDiagnosticInfo(
    val vendor: OemVendor,
    val manufacturerDisplay: String,
    val romSummary: String,
    val isBatteryOptimizationIgnored: Boolean,
    val knownLimitations: List<String>,
    val recommendedSteps: List<String>,
)

/**
 * Detects OEM ROM quirks (Samsung One UI, Xiaomi MIUI/HyperOS, Huawei EMUI/HarmonyOS, GrapheneOS)
 * and builds safe direct settings intents without ever crashing on missing vendor activities.
 */
object OemCompatibilityChecker {

    fun detectVendor(
        manufacturer: String = Build.MANUFACTURER,
        brand: String = Build.BRAND,
        display: String = Build.DISPLAY,
        fingerprint: String = Build.FINGERPRINT,
    ): OemVendor {
        val m = manufacturer.lowercase()
        val b = brand.lowercase()
        val d = display.lowercase()
        val f = fingerprint.lowercase()

        return when {
            d.contains("graphene") || f.contains("graphene") -> OemVendor.GRAPHENE_OS
            m.contains("samsung") || b.contains("samsung") -> OemVendor.SAMSUNG
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ||
                b.contains("xiaomi") || b.contains("redmi") || b.contains("poco") -> OemVendor.XIAOMI_HYPEROS
            m.contains("huawei") || m.contains("honor") || b.contains("huawei") -> OemVendor.HUAWEI
            m.contains("google") || b.contains("google") -> OemVendor.PIXEL_AOSP
            else -> OemVendor.OTHER
        }
    }

    fun inspect(context: Context): OemDiagnosticInfo {
        val vendor = detectVendor()
        val pm = context.getSystemService(PowerManager::class.java)
        val batteryIgnored = runCatching {
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)

        val (summary, limitations, steps) = when (vendor) {
            OemVendor.SAMSUNG -> Triple(
                "Samsung One UI (${Build.MODEL})",
                listOf(
                    "Samsung „Sicherer Ordner“ nutzt intern das einzige Android-Arbeitsprofil. Ist der Sichere Ordner aktiv, kann Landian kein zweites Profil anlegen.",
                    "„Standby-Apps“ / Adaptive Battery kann Auto-Freeze und den Landian-Ordner-Sync verzögern.",
                ),
                listOf(
                    "Landian unter Akku → „Nicht eingeschränkt“ setzen.",
                    "Falls ein Konflikt beim Provisioning auftritt, Sicherer Ordner vorher deaktivieren.",
                ),
            )
            OemVendor.XIAOMI_HYPEROS -> Triple(
                "Xiaomi MIUI / HyperOS (${Build.MODEL})",
                listOf(
                    "MIUI-/HyperOS-Dual-Apps nutzen eigene Nutzerprofile und können das Android-Arbeitsprofil blockieren.",
                    "Strenges Hintergrund-Management beendet FileObserver und Auto-Freeze ohne Autostart-Freigabe.",
                ),
                listOf(
                    "Dual-Apps deaktivieren, bevor das Landian-Arbeitsprofil erstellt wird.",
                    "In den App-Infos „Autostart“ aktivieren und Energiesparmodus auf „Keine Beschränkungen“ stellen.",
                ),
            )
            OemVendor.HUAWEI -> Triple(
                "Huawei EMUI / HarmonyOS (${Build.MODEL})",
                listOf(
                    "App-Start-Verwaltung beendet Hintergrunddienste beim Sperren des Displays.",
                    "Einige EMUI-Versionen blenden Work-Profile-Provisioning-Dialoge aus oder erfordern manuelles Aktivieren.",
                ),
                listOf(
                    "Unter Akku → App-Start Landian auf „Manuell verwalten“ (Auto-Start, Sekundärstart, Hintergrund) stellen.",
                ),
            )
            OemVendor.GRAPHENE_OS -> Triple(
                "GrapheneOS (${Build.MODEL})",
                listOf(
                    "GrapheneOS unterstützt Arbeitsprofile sehr sauber. Beachte ggf. Storage Scopes für File Shuttle 2.0.",
                    "Zusätzliche Benutzerprofile („Private Space“ / sekundäre Nutzer) sind getrennt vom Arbeitsprofil.",
                ),
                listOf(
                    "Dateizugriff („Alle Dateien“ oder Storage Scopes für Download/Landian) in beiden Profilen freigeben.",
                ),
            )
            OemVendor.PIXEL_AOSP -> Triple(
                "Pixel / AOSP (${Build.MODEL})",
                listOf(
                    "Vollständige Unterstützung für Android Enterprise Profile-Owner-APIs inkl. Android 14+ Contacts/Caller-ID-Policies.",
                ),
                listOf(
                    "Akku-Optimierung für Landian auf „Uneingeschränkt“ stellen für sofortigen Auto-Freeze und Ordner-Sync.",
                ),
            )
            OemVendor.OTHER -> Triple(
                "${Build.MANUFACTURER} ${Build.MODEL}",
                listOf(
                    "Hersteller-spezifische Akku-Optimierungen können Hintergrund-Sync und Auto-Freeze verzögern.",
                ),
                listOf(
                    "Akku-Optimierung für Landian deaktivieren und Benachrichtigungen zulassen.",
                ),
            )
        }

        return OemDiagnosticInfo(
            vendor = vendor,
            manufacturerDisplay = "${Build.MANUFACTURER} ${Build.MODEL}",
            romSummary = summary,
            isBatteryOptimizationIgnored = batteryIgnored,
            knownLimitations = limitations,
            recommendedSteps = steps,
        )
    }

    fun buildBatteryOptimizationIntent(context: Context): Intent {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        return if (direct.resolveActivity(context.packageManager) != null) {
            direct
        } else {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun buildVendorAutostartIntent(context: Context, vendor: OemVendor): Intent {
        val candidates = when (vendor) {
            OemVendor.XIAOMI_HYPEROS -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            )
            OemVendor.HUAWEI -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            )
            OemVendor.SAMSUNG -> listOf(
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                ComponentName("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            )
            else -> emptyList()
        }

        for (cn in candidates) {
            val intent = Intent().setComponent(cn)
            if (intent.resolveActivity(context.packageManager) != null) {
                return intent
            }
        }
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    fun buildWorkProfileSettingsIntent(context: Context): Intent {
        val accountIntent = Intent(Settings.ACTION_SYNC_SETTINGS)
        return if (accountIntent.resolveActivity(context.packageManager) != null) {
            accountIntent
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }
}
