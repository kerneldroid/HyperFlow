package io.github.kerneldroid.hyperflow.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.kerneldroid.hyperflow.HyperFlowApp
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.AccessibilityServiceState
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

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val app = application as HyperFlowApp
        tileScope.launch {
            val current = app.preferences.configFlow.first()
            val a11yState = HyperOsDiagnostics.readAccessibilityState(applicationContext)
            val canToggleA11y = HyperOsDiagnostics.hasWriteSecureSettings(applicationContext) ||
                ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED

            // If Accessibility is off and we have no privilege to re-enable it, make the tile
            // an interactive shortcut straight into Accessibility Settings.
            if (a11yState == AccessibilityServiceState.DISABLED && !canToggleA11y) {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pending = PendingIntent.getActivity(
                        this@HyperFlowTileService,
                        2004,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    runCatching { startActivityAndCollapse(pending) }
                } else {
                    @Suppress("DEPRECATION")
                    runCatching { startActivityAndCollapse(intent) }
                }
                return@launch
            }

            val nextEnabled = !current.enabled
            app.preferences.setEnabled(nextEnabled)

            app.appScope.launch {
                if (current.tileBankingMode && canToggleA11y) {
                    HyperOsDiagnostics.setAccessibilityServiceEnabled(app, nextEnabled)
                } else if (nextEnabled && a11yState != AccessibilityServiceState.RUNNING && canToggleA11y) {
                    HyperOsDiagnostics.setAccessibilityServiceEnabled(app, true)
                }

                if (current.bypassMode == BypassMode.EDGE_GESTURES) {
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
                requestTileRefresh(app)
            }
            refreshTile()
        }
    }

    private fun refreshTile() {
        tileScope.launch {
            val prefs = (application as HyperFlowApp).preferences
            val cfg = prefs.configFlow.first()
            val a11yState = HyperOsDiagnostics.readAccessibilityState(applicationContext)
            val tile = qsTile ?: return@launch

            tile.label = getString(R.string.tile_label)
            if (a11yState == AccessibilityServiceState.DISABLED) {
                // Keep STATE_INACTIVE (clickable) so tapping opens Accessibility Settings or
                // re-enables the service when Banking Mode paused it.
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = if (cfg.tileBankingMode && !cfg.enabled) {
                        getString(R.string.tile_state_paused)
                    } else {
                        getString(R.string.tile_state_setup)
                    }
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

    companion object {
        fun requestTileRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, HyperFlowTileService::class.java)
                )
            }
        }
    }
}
