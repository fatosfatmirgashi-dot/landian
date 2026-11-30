package eu.reluxgroup.landian.ui.navigation

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.security.BiometricGate
import eu.reluxgroup.landian.ui.apps.AppsScreen
import eu.reluxgroup.landian.ui.apps.MessengerPackScreen
import eu.reluxgroup.landian.ui.bridge.BridgeSettingsScreen
import eu.reluxgroup.landian.ui.contacts.ContactsSyncScreen
import eu.reluxgroup.landian.ui.home.HomeScreen
import eu.reluxgroup.landian.ui.onboarding.OnboardingScreen
import eu.reluxgroup.landian.ui.search.GlobalSearchScreen
import eu.reluxgroup.landian.ui.settings.AboutScreen
import eu.reluxgroup.landian.ui.settings.CrashLogScreen
import eu.reluxgroup.landian.ui.settings.DiagnosticsScreen
import eu.reluxgroup.landian.ui.settings.OemCheckScreen
import eu.reluxgroup.landian.ui.settings.SettingsScreen
import eu.reluxgroup.landian.ui.settings.WorkScheduleScreen
import eu.reluxgroup.landian.ui.transfer.TransferScreen

object Routes {
    const val HOME = "home"
    const val APPS = "apps"
    const val TRANSFER = "transfer"
    const val SETTINGS = "settings"
    const val BRIDGE_SETTINGS = "bridge_settings"
    const val MESSENGER_PACK = "messenger_pack"
    const val GLOBAL_SEARCH = "global_search"
    const val WORK_SCHEDULE = "work_schedule"
    const val CONTACTS_SYNC = "contacts_sync"
    const val OEM_CHECK = "oem_check"
    const val DIAGNOSTICS = "diagnostics"
    const val CRASH_LOG = "crash_log"
    const val ONBOARDING = "onboarding"
    const val ABOUT = "about"
}

private data class TopTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

@Composable
fun LandianNavRoot(
    activity: FragmentActivity,
    startDestination: String,
    biometricTransferLock: Boolean,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    var transferUnlocked by remember { mutableStateOf(!biometricTransferLock) }

    LaunchedEffect(biometricTransferLock) {
        if (!biometricTransferLock) transferUnlocked = true
    }

    val topTabs = listOf(
        TopTab(Routes.HOME, R.string.nav_home, Icons.Rounded.WaterDrop),
        TopTab(Routes.APPS, R.string.nav_apps, Icons.Rounded.Apps),
        TopTab(Routes.TRANSFER, R.string.nav_transfer, Icons.Rounded.SwapHoriz),
        TopTab(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings),
    )
    val showBottomBar = currentRoute in topTabs.map { it.route }

    SharedTransitionLayout {
        Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        topTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    if (tab.route == Routes.TRANSFER && biometricTransferLock && !transferUnlocked) {
                                        BiometricGate.authenticate(
                                            activity = activity,
                                            onSuccess = {
                                                transferUnlocked = true
                                                navController.navigate(Routes.TRANSFER) {
                                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            onFailure = {},
                                        )
                                    } else {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                label = { Text(stringResource(tab.labelRes)) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                ) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            onOpenBridgeSettings = { navController.navigate(Routes.BRIDGE_SETTINGS) },
                            onOpenMessengerPack = { navController.navigate(Routes.MESSENGER_PACK) },
                            onOpenGlobalSearch = { navController.navigate(Routes.GLOBAL_SEARCH) },
                            onOpenTransfer = { navController.navigate(Routes.TRANSFER) },
                            onOpenOnboarding = { navController.navigate(Routes.ONBOARDING) },
                        )
                    }
                    composable(Routes.APPS) {
                        AppsScreen(
                            onOpenMessengerPack = { navController.navigate(Routes.MESSENGER_PACK) },
                        )
                    }
                    composable(Routes.TRANSFER) {
                        TransferScreen()
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            onOpenBridgeSettings = { navController.navigate(Routes.BRIDGE_SETTINGS) },
                            onOpenWorkSchedule = { navController.navigate(Routes.WORK_SCHEDULE) },
                            onOpenContactsSync = { navController.navigate(Routes.CONTACTS_SYNC) },
                            onOpenOemCheck = { navController.navigate(Routes.OEM_CHECK) },
                            onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                            onOpenCrashLog = { navController.navigate(Routes.CRASH_LOG) },
                            onOpenOnboarding = { navController.navigate(Routes.ONBOARDING) },
                            onOpenAbout = { navController.navigate(Routes.ABOUT) },
                        )
                    }
                    composable(Routes.BRIDGE_SETTINGS) {
                        BridgeSettingsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.MESSENGER_PACK) {
                        MessengerPackScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.GLOBAL_SEARCH) {
                        GlobalSearchScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.WORK_SCHEDULE) {
                        WorkScheduleScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.CONTACTS_SYNC) {
                        ContactsSyncScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.OEM_CHECK) {
                        OemCheckScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.DIAGNOSTICS) {
                        DiagnosticsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.CRASH_LOG) {
                        CrashLogScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.ABOUT) {
                        AboutScreen(onBack = { navController.popBackStack() })
                    }
                    composable(Routes.ONBOARDING) {
                        OnboardingScreen(
                            onFinished = {
                                navController.navigate(Routes.HOME) {
                                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
