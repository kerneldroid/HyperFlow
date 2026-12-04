package io.github.kerneldroid.hyperflow.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.kerneldroid.hyperflow.HyperFlowApp
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HyperFlowTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as HyperFlowApp
        tileScope.launch {
            val current = app.preferences.configFlow.first()
            val nextEnabled = !current.enabled
            app.preferences.setEnabled(nextEnabled)

            if (current.bypassMode == BypassMode.EDGE_GESTURES) {
                app.appScope.launch {
                    if (nextEnabled) {
                        NavBarGuard.applyFullScreenGestures(
                            app,
                            current.navHideStrategy,
                            current.effectiveHideSystemGestureLine,
                            force = true
                        )
                    } else {
                        NavBarGuard.restoreThreeButtonBar(app)
                    }
                }
            }
            refreshTile()
        }
    }

    private fun refreshTile() {
        tileScope.launch {
            val prefs = (application as HyperFlowApp).preferences
            val cfg = prefs.configFlow.first()
            val accessibilityReady = HyperOsDiagnostics.isAccessibilityServiceEnabled(applicationContext)
            val tile = qsTile ?: return@launch

            tile.label = getString(R.string.tile_label)
            if (!accessibilityReady) {
                tile.state = Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_state_setup)
                }
            } else if (cfg.enabled) {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_state_active)
                }
            } else {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = getString(R.string.tile_state_paused)
                }
            }
            tile.updateTile()
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }
}
