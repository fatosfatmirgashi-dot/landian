package eu.reluxgroup.landian.service.tiles

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dagger.hilt.android.AndroidEntryPoint
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.ipc.CrossProfileBridgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings Tile: "Arbeit pausieren" — pauses/resumes Work profile (or freezes/unfreezes as fallback).
 */
@AndroidEntryPoint
class PauseWorkTileService : TileService() {

    @Inject lateinit var policyManager: BridgePolicyManager
    @Inject lateinit var bridgeClient: CrossProfileBridgeClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val paused = policyManager.isWorkProfileQuietModeEnabled()
            if (paused) {
                bridgeClient.resumeWorkOrUnfreezeFallback()
            } else {
                bridgeClient.pauseWorkOrFreezeFallback()
            }
            refreshTile()
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val hasWork = policyManager.hasAnyWorkProfile()
        val paused = policyManager.isWorkProfileQuietModeEnabled()
        tile.state = when {
            !hasWork -> Tile.STATE_UNAVAILABLE
            paused -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.label = getString(R.string.tile_pause_work_label)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (paused) getString(R.string.profile_paused) else getString(R.string.profile_active)
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
