package eu.reluxgroup.landian

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.ipc.AppInfoParcel
import eu.reluxgroup.landian.ipc.FileEntryParcel
import eu.reluxgroup.landian.ui.apps.AppsScreenContent
import eu.reluxgroup.landian.ui.apps.AppsUiState
import eu.reluxgroup.landian.ui.apps.MessengerItem
import eu.reluxgroup.landian.ui.bridge.BridgeSettingsContent
import eu.reluxgroup.landian.ui.bridge.BridgeSettingsUiState
import eu.reluxgroup.landian.ui.home.HomeScreenContent
import eu.reluxgroup.landian.ui.home.HomeUiState
import eu.reluxgroup.landian.ui.onboarding.OnboardingScreenContent
import eu.reluxgroup.landian.ui.onboarding.OnboardingUiState
import eu.reluxgroup.landian.ui.settings.SettingsScreenContent
import eu.reluxgroup.landian.ui.settings.SettingsUiState
import eu.reluxgroup.landian.ui.theme.LandianTheme
import eu.reluxgroup.landian.ui.transfer.TransferScreenContent
import eu.reluxgroup.landian.ui.transfer.TransferUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream

/**
 * Renders genuine pixel-accurate Jetpack Compose screenshots of all Landian main screens
 * using Robolectric Native Graphics (Skia Canvas) into /design/screenshots and Fastlane metadata.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "de-rDE-w411dp-h891dp-xxhdpi")
class MainScreensScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun saveScreen(
        fileName: String,
        theme: ThemePreference = ThemePreference.DARK,
        alsoFastlane: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            LandianTheme(themePreference = theme, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    content()
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(320L)
        ShadowLooper.idleMainLooper()

        lateinit var bitmap: Bitmap
        composeRule.runOnUiThread {
            val root = composeRule.activity.window.decorView
            val w = root.width.coerceAtLeast(1080)
            val h = root.height.coerceAtLeast(2340)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            root.draw(canvas)
        }

        val repoRoot = File(System.getProperty("user.dir") ?: ".").let { cwd ->
            if (cwd.name == "app") cwd.parentFile!! else cwd
        }
        val designOut = File(repoRoot, "design/screenshots/$fileName").apply { parentFile?.mkdirs() }
        FileOutputStream(designOut).use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
        assertTrue("Screenshot written: ${designOut.absolutePath}", designOut.exists() && designOut.length() > 10_000L)

        if (alsoFastlane) {
            listOf("de-DE", "en-US", "sq-AL").forEach { locale ->
                val fl = File(repoRoot, "fastlane/metadata/android/$locale/images/phoneScreenshots/$fileName")
                fl.parentFile?.mkdirs()
                designOut.copyTo(fl, overwrite = true)
            }
        }
    }

    @Test
    fun renderHomeDark() {
        val sample = HomeUiState(
            settings = LandianSettingsSnapshot(bridgePolicy = BridgePolicyConfig.fromPreset(BridgePreset.OPEN)),
            isWorkProfileActive = true,
            isWorkPaused = false,
            personalAppCount = 42,
            workAppCount = 11,
        )
        saveScreen("01_home_dark.png", theme = ThemePreference.DARK) {
            HomeScreenContent(
                state = sample,
                onSelectPreset = {},
                onToggleWorkPaused = {},
                onTriggerPanic = {},
                onClearMessage = {},
                onOpenBridgeSettings = {},
                onOpenMessengerPack = {},
                onOpenGlobalSearch = {},
                onOpenTransfer = {},
                onOpenOnboarding = {},
            )
        }
    }

    @Test
    fun renderHomeLight() {
        val sample = HomeUiState(
            settings = LandianSettingsSnapshot(
                theme = ThemePreference.LIGHT,
                bridgePolicy = BridgePolicyConfig.fromPreset(BridgePreset.FILES_ONLY),
            ),
            isWorkProfileActive = true,
            isWorkPaused = false,
            personalAppCount = 42,
            workAppCount = 11,
        )
        saveScreen("02_home_light.png", theme = ThemePreference.LIGHT) {
            HomeScreenContent(
                state = sample,
                onSelectPreset = {},
                onToggleWorkPaused = {},
                onTriggerPanic = {},
                onClearMessage = {},
                onOpenBridgeSettings = {},
                onOpenMessengerPack = {},
                onOpenGlobalSearch = {},
                onOpenTransfer = {},
                onOpenOnboarding = {},
            )
        }
    }

    @Test
    fun renderBridgeSettings() {
        saveScreen("03_bridge_settings.png", theme = ThemePreference.DARK) {
            BridgeSettingsContent(
                state = BridgeSettingsUiState(
                    policy = BridgePolicyConfig.fromPreset(BridgePreset.OPEN),
                    candidatePackages = listOf(
                        AppInfoParcel("com.whatsapp", "WhatsApp", ""),
                        AppInfoParcel("org.telegram.messenger", "Telegram", ""),
                    ),
                ),
                onBack = {},
                onApplyPreset = {},
                onUpdateRule = {},
                onToggleCrossProfilePackage = {},
            )
        }
    }

    @Test
    fun renderAppsWorkTab() {
        val workApps = listOf(
            AppInfoParcel("com.whatsapp", "WhatsApp Business", "", isHidden = false),
            AppInfoParcel("org.telegram.messenger", "Telegram", "", isHidden = false),
            AppInfoParcel("org.thoughtcrime.securesms", "Signal", "", isHidden = false),
            AppInfoParcel("com.microsoft.teams", "Microsoft Teams", "", isHidden = true),
            AppInfoParcel("com.slack", "Slack", "", isHidden = true),
        )
        saveScreen("04_apps_work.png", theme = ThemePreference.DARK) {
            AppsScreenContent(
                state = AppsUiState(
                    personalApps = workApps,
                    workApps = workApps,
                    autoFreezePackages = setOf("com.microsoft.teams", "com.slack"),
                    customLabels = mapOf("com.whatsapp" to "WhatsApp Arbeit"),
                    messengers = listOf(
                        MessengerItem("com.whatsapp", "WhatsApp", true, true, workApps.first()),
                    ),
                ),
                initialTab = 1,
            )
        }
    }

    @Test
    fun renderTransferDualPane() {
        val personalFiles = listOf(
            FileEntryParcel("/p/1", "Landian", "/p/1", "vnd.android.document/directory", 0, 0, true, 0),
            FileEntryParcel("/p/2", "IMG_2026_1130.jpg", "/p/2", "image/jpeg", 2_450_000, 0, false, 0),
            FileEntryParcel("/p/3", "Vertrag_2026.pdf", "/p/3", "application/pdf", 512_000, 0, false, 0),
            FileEntryParcel("/p/4", "Notizen.txt", "/p/4", "text/plain", 4_200, 0, false, 0),
        )
        val workFiles = listOf(
            FileEntryParcel("/w/1", "Landian", "/w/1", "vnd.android.document/directory", 0, 0, true, 0),
            FileEntryParcel("/w/2", "Rechnung_Q4.pdf", "/w/2", "application/pdf", 820_000, 0, false, 0),
            FileEntryParcel("/w/3", "Präsentation.pptx", "/w/3", "application/octet-stream", 4_120_000, 0, false, 0),
        )
        saveScreen("05_transfer_dual.png", theme = ThemePreference.DARK) {
            TransferScreenContent(
                state = TransferUiState(
                    personalPath = "/storage/emulated/0/Download",
                    workPath = "/storage/emulated/10/Download",
                    personalFiles = personalFiles,
                    workFiles = workFiles,
                    selectedPersonalPaths = setOf("/p/3"),
                ),
                initialSubTab = 0,
            )
        }
    }

    @Test
    fun renderSettings() {
        saveScreen("06_settings.png", theme = ThemePreference.DARK) {
            SettingsScreenContent(
                state = SettingsUiState(
                    settings = LandianSettingsSnapshot(
                        theme = ThemePreference.DARK,
                        languageTag = "de",
                        autoFreezeEnabled = true,
                        autoFreezeDelaySeconds = 30,
                        biometricTransferLock = true,
                    ),
                ),
            )
        }
    }

    @Test
    fun renderOnboarding() {
        saveScreen("07_onboarding.png", theme = ThemePreference.DARK, alsoFastlane = false) {
            OnboardingScreenContent(
                state = OnboardingUiState(
                    hasExistingWorkProfile = true,
                    isShelterInstalled = true,
                    migratedPackages = listOf("com.whatsapp", "org.telegram.messenger", "org.thoughtcrime.securesms"),
                ),
                initialStep = 0,
            )
        }
    }
}
