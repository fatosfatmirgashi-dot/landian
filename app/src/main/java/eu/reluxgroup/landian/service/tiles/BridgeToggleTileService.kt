package eu.reluxgroup.landian.service.tiles

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.BridgeVisualState
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings Tile: "Bridge an/aus" — toggles between Open and Isolated cleanly.
 */
@AndroidEntryPoint
class BridgeToggleTileService : TileService() {

    @Inject lateinit var prefs: LandianPreferences
    @Inject lateinit var bridgeClient: CrossProfileBridgeClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { refreshTile() }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val current = prefs.current().bridgePolicy
            val nextPreset = if (current.visualState() == BridgeVisualState.SEALED) {
                BridgePreset.OPEN
            } else {
                BridgePreset.ISOLATED
            }
            bridgeClient.applyBridgePolicy(
                BridgePolicyConfig.fromPreset(nextPreset, current.crossProfilePackages),
            )
            refreshTile()
        }
    }

    private suspend fun refreshTile() {
        val tile = qsTile ?: return
        val state = prefs.current().bridgePolicy.visualState()
        tile.state = if (state == BridgeVisualState.SEALED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = getString(R.string.tile_bridge_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (state) {
                BridgeVisualState.FLOWING -> getString(R.string.bridge_preset_open)
                BridgeVisualState.DRIPPING -> getString(R.string.bridge_preset_files_only)
                BridgeVisualState.SEALED -> getString(R.string.bridge_preset_isolated)
            }
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
