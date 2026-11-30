package eu.reluxgroup.landian.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.security.BiometricGate
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import eu.reluxgroup.landian.ipc.CrossProfileIntentRouter
import eu.reluxgroup.landian.ipc.ILandianService
import eu.reluxgroup.landian.ipc.IStartActivityProxy
import eu.reluxgroup.landian.ui.components.LandianDropBadge
import eu.reluxgroup.landian.ui.navigation.LandianNavRoot
import eu.reluxgroup.landian.ui.navigation.Routes
import eu.reluxgroup.landian.ui.theme.LandianBlue
import eu.reluxgroup.landian.ui.theme.LandianTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_START_TAB = "start_tab"
    }

    @Inject lateinit var prefs: LandianPreferences
    @Inject lateinit var bridgeClient: CrossProfileBridgeClient

    private val bindRemoteServiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val binder = result.data?.getBundleExtra("extra")?.getBinder("service")
            val remote = ILandianService.Stub.asInterface(binder)
            if (remote != null) {
                runCatching {
                    remote.setStartActivityProxy(
                        object : IStartActivityProxy.Stub() {
                            override fun startActivity(intent: Intent?) {
                                if (intent != null) {
                                    CrossProfileIntentRouter.routeUnsigned(this@MainActivity, intent)
                                    runCatching { this@MainActivity.startActivity(intent) }
                                }
                            }
                        },
                    )
                }
                bridgeClient.setRemoteProfileService(remote)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Opportunistically bind Work profile ILandianService if Work profile already exists
        attemptBindWorkService()

        val requestedTab = intent?.getStringExtra(EXTRA_START_TAB)

        setContent {
            val settings by prefs.settingsFlow.collectAsStateWithLifecycle(
                initialValue = LandianSettingsSnapshot(),
            )
            var appUnlocked by remember(settings.biometricAppLock) {
                mutableStateOf(!settings.biometricAppLock)
            }

            LaunchedEffect(settings.ipcPaired) {
                if (settings.ipcPaired && !bridgeClient.isRemoteProfileServiceAlive()) {
                    attemptBindWorkService()
                }
            }

            LaunchedEffect(settings.biometricAppLock) {
                if (settings.biometricAppLock && !appUnlocked) {
                    BiometricGate.authenticate(
                        activity = this@MainActivity,
                        onSuccess = { appUnlocked = true },
                        onFailure = {},
                    )
                }
            }

            LandianTheme(
                themePreference = settings.theme,
                dynamicColor = settings.dynamicColor,
            ) {
                if (!appUnlocked) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LandianDropBadge(size = 64.dp)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.biometric_prompt_title),
                                style = MaterialTheme.typography.headlineMedium,
                            )
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onClick = {
                                    BiometricGate.authenticate(
                                        activity = this@MainActivity,
                                        onSuccess = { appUnlocked = true },
                                        onFailure = {},
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = LandianBlue, contentColor = Color.White),
                            ) {
                                Text(stringResource(R.string.biometric_prompt_title))
                            }
                        }
                    }
                } else {
                    val startDest = when (requestedTab) {
                        "transfer" -> Routes.TRANSFER
                        else -> Routes.HOME
                    }
                    LandianNavRoot(
                        activity = this@MainActivity,
                        startDestination = startDest,
                        biometricTransferLock = settings.biometricTransferLock,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!bridgeClient.isRemoteProfileServiceAlive()) {
            attemptBindWorkService()
        }
    }

    fun attemptBindWorkService() {
        val intent = Intent(CrossProfileProxyActivity.ACTION_START_SERVICE)
        if (CrossProfileIntentRouter.routeSigned(this, intent)) {
            runCatching { bindRemoteServiceLauncher.launch(intent) }
        }
    }
}
