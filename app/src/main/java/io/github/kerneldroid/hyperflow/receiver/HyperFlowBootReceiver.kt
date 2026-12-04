package io.github.kerneldroid.hyperflow.receiver

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import io.github.kerneldroid.hyperflow.HyperFlowApp
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.service.HyperFlowAccessibilityService
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.system.HomeLauncherState
import io.github.kerneldroid.hyperflow.system.HyperFlowSafetyGuard
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.StockHomeFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class HyperFlowBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val app = context.applicationContext as? HyperFlowApp ?: return
        val pendingResult = goAsync()
        app.appScope.launch {
            try {
                // On in-place APK update, cleanly tear down any stale Shizuku UserService
                // and zombie overlay reference before re-initializing.
                if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    HyperFlowAccessibilityService.detachStaleOverlays()
                    ShizukuNavController.terminateStaleService()
                }

                if (HyperFlowSafetyGuard.isSafeModeTripped(app)) {
                    return@launch
                }

                val cfg = app.preferences.configFlow.first()
                if (!cfg.enabled) return@launch

                if (!HyperOsDiagnostics.isAccessibilityServiceEnabled(app) &&
                    HyperOsDiagnostics.hasWriteSecureSettings(app)
                ) {
                    HyperOsDiagnostics.tryRestoreAccessibilityService(app)
                }

                val stockCompanion = cfg.autoAdaptStockLauncher &&
                    StockHomeFilter.detectDefaultHomeState(app) == HomeLauncherState.STOCK_OEM

                if (!stockCompanion && cfg.bypassMode == BypassMode.EDGE_GESTURES && cfg.navGuardAutoRecover) {
                    NavBarGuard.applyFullScreenGestures(
                        app,
                        cfg.navHideStrategy,
                        cfg.effectiveHideSystemGestureLine,
                        force = true
                    )
                }

                if (!HyperOsDiagnostics.isAccessibilityServiceEnabled(app)) {
                    postAccessibilityDisabledNotification(app)
                }
            } catch (_: Throwable) {
                // Ignore boot/update transient errors so the broadcast finishes cleanly.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postAccessibilityDisabledNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1001,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, HyperFlowApp.CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_tile_gestures)
            .setContentTitle(context.getString(R.string.notification_accessibility_off_title))
            .setContentText(context.getString(R.string.notification_accessibility_off_body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.notify(1001, notification)
    }
}
