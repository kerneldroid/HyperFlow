package io.github.kerneldroid.hyperflow.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.kerneldroid.hyperflow.HyperFlowApp
import io.github.kerneldroid.hyperflow.MainActivity
import io.github.kerneldroid.hyperflow.R
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.RecentAppTracker
import io.github.kerneldroid.hyperflow.system.StockHomeFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class HyperFlowAccessibilityService : AccessibilityService() {

    private data class OverlayLayoutSignature(
        val active: Boolean,
        val navHideStrategy: NavHideStrategy,
        val edgeLeftBack: Boolean,
        val edgeRightBack: Boolean,
        val edgeBottomNav: Boolean,
        val edgeVisualPill: Boolean,
        val showBottomPill: Boolean,
        val showTouchZonesDebug: Boolean,
        val edgeCornerAssistant: Boolean,
        val circleToSearchEnabled: Boolean,
        val circleToSearchBinding: CircleToSearchBinding,
        val edgeWidthDp: Int,
        val sideBottomOffsetDp: Int,
        val bottomHeightDp: Int
    )

    private data class NavGuardSignature(
        val active: Boolean,
        val navHideStrategy: NavHideStrategy,
        val hideGestureLine: Boolean
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var overlayManager: EdgeGestureOverlayManager
    private lateinit var recentAppTracker: RecentAppTracker

    @Volatile
    private var config: HyperFlowConfig = HyperFlowConfig()

    private var lastOverlaySignature: OverlayLayoutSignature? = null
    private var lastNavGuardSignature: NavGuardSignature? = null
    private var lastOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var lastScreenWidthDp: Int = 0
    private var lastScreenHeightDp: Int = 0
    private var foregroundActive = false
    private var pendingRedirectRunnable: Runnable? = null
    private var lastRedirectTimeMs = 0L

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val current = config
            when (action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (::overlayManager.isInitialized) {
                        overlayManager.detachAll()
                        lastOverlaySignature = null
                    }
                    cancelPendingRedirect()
                }
                Intent.ACTION_SCREEN_ON -> {
                    val unlocked = isDeviceAwakeAndUnlocked()
                    if (::overlayManager.isInitialized) {
                        val edgeActive = current.enabled &&
                            current.bypassMode == BypassMode.EDGE_GESTURES &&
                            unlocked
                        syncOverlay(current, edgeActive, forceRebuild = false)
                    }
                    if (current.enabled &&
                        current.bypassMode == BypassMode.EDGE_GESTURES &&
                        current.navGuardAutoRecover
                    ) {
                        serviceScope.launch(Dispatchers.IO) {
                            NavBarGuard.applyFullScreenGestures(
                                applicationContext,
                                current.navHideStrategy,
                                current.hideGestureLine
                            )
                        }
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (!current.enabled) return
                    when (current.bypassMode) {
                        BypassMode.NATIVE_BRIDGE -> {
                            if (current.redirectOnUnlock && current.targetLauncherPackage.isNotBlank()) {
                                scheduleHomeRedirect(current.targetLauncherPackage, delayMs = 80L)
                            }
                        }
                        BypassMode.EDGE_GESTURES -> {
                            if (::overlayManager.isInitialized) {
                                syncOverlay(current, active = true, forceRebuild = false)
                            }
                            if (current.navGuardAutoRecover) {
                                serviceScope.launch(Dispatchers.IO) {
                                    NavBarGuard.applyFullScreenGestures(
                                        applicationContext,
                                        current.navHideStrategy,
                                        current.hideGestureLine
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        lastOrientation = resources.configuration.orientation
        lastScreenWidthDp = resources.configuration.screenWidthDp
        lastScreenHeightDp = resources.configuration.screenHeightDp
        recentAppTracker = RecentAppTracker(selfPackage = packageName)
        overlayManager = EdgeGestureOverlayManager(
            service = this,
            serviceScope = serviceScope,
            onDirectionalAppSwitch = ::handleDirectionalAppSwitch
        )

        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        val prefs = (application as HyperFlowApp).preferences
        serviceScope.launch {
            prefs.configFlow.collectLatest { updated ->
                config = updated
                applyModeState(updated)
            }
        }
    }

    private fun handleDirectionalAppSwitch(direction: RecentAppTracker.SwitchDirection): Boolean {
        if (!::recentAppTracker.isInitialized) return false
        val targetPkg = recentAppTracker.resolveSwitchTarget(
            direction = direction,
            nowMs = SystemClock.elapsedRealtime()
        ) ?: return false

        val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
            )
        }
        if (launchIntent != null) {
            val started = runCatching {
                startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (started) return true
        }

        if (ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
            serviceScope.launch(Dispatchers.IO) {
                ShizukuNavController.runShellExitCode(
                    applicationContext,
                    "monkey -p $targetPkg -c android.intent.category.LAUNCHER 1"
                )
            }
            return true
        }
        return false
    }

    private fun updateForegroundKeepAlive(shouldRun: Boolean) {
        if (shouldRun && !foregroundActive) {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pending = PendingIntent.getActivity(
                this,
                1002,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(this, HyperFlowApp.CHANNEL_KEEPALIVE)
                .setSmallIcon(R.drawable.ic_tile_gestures)
                .setContentTitle(getString(R.string.notification_keepalive_title))
                .setContentText(getString(R.string.notification_keepalive_body))
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setContentIntent(pending)
                .build()
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            val started = runCatching {
                ServiceCompat.startForeground(this, NOTIF_ID_KEEPALIVE, notification, fgsType)
                true
            }.getOrDefault(false)
            if (started) {
                foregroundActive = true
            }
        } else if (!shouldRun && foregroundActive) {
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            foregroundActive = false
        }
    }

    private fun syncOverlay(cfg: HyperFlowConfig, active: Boolean, forceRebuild: Boolean) {
        val signature = OverlayLayoutSignature(
            active = active,
            navHideStrategy = cfg.navHideStrategy,
            edgeLeftBack = cfg.edgeLeftBack,
            edgeRightBack = cfg.edgeRightBack,
            edgeBottomNav = cfg.edgeBottomNav,
            edgeVisualPill = cfg.edgeVisualPill,
            showBottomPill = cfg.showBottomPill,
            showTouchZonesDebug = cfg.showTouchZonesDebug,
            edgeCornerAssistant = cfg.edgeCornerAssistant,
            circleToSearchEnabled = cfg.circleToSearchEnabled,
            circleToSearchBinding = cfg.circleToSearchBinding,
            edgeWidthDp = cfg.edgeWidthDp,
            sideBottomOffsetDp = cfg.sideBottomOffsetDp,
            bottomHeightDp = cfg.bottomHeightDp
        )
        if (!forceRebuild && signature == lastOverlaySignature && (!active || overlayManager.hasAttachedOverlays())) {
            overlayManager.updateRuntimeConfig(cfg)
            return
        }
        lastOverlaySignature = signature
        overlayManager.update(cfg, active = active)
    }

    private fun applyModeState(cfg: HyperFlowConfig) {
        updateForegroundKeepAlive(cfg.enabled)

        val edgeActive = cfg.enabled &&
            cfg.bypassMode == BypassMode.EDGE_GESTURES &&
            isDeviceAwakeAndUnlocked()
        val redirectActive = cfg.enabled && cfg.bypassMode == BypassMode.NATIVE_BRIDGE
        val trackRecentApps = cfg.enabled &&
            cfg.bypassMode == BypassMode.EDGE_GESTURES &&
            cfg.edgeBottomNav &&
            cfg.edgeQuickSwitch

        runCatching {
            serviceInfo?.let { info ->
                val desiredEvents = if (redirectActive || trackRecentApps) {
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                } else {
                    0
                }
                if (info.eventTypes != desiredEvents) {
                    info.eventTypes = desiredEvents
                    serviceInfo = info
                }
            }
        }

        syncOverlay(cfg, active = edgeActive, forceRebuild = false)

        val navGuardActive = cfg.enabled && cfg.bypassMode == BypassMode.EDGE_GESTURES && cfg.navGuardAutoRecover
        val navGuardSignature = NavGuardSignature(
            active = navGuardActive,
            navHideStrategy = cfg.navHideStrategy,
            hideGestureLine = cfg.hideGestureLine
        )
        if (navGuardSignature != lastNavGuardSignature) {
            lastNavGuardSignature = navGuardSignature
            if (navGuardActive) {
                NavBarGuard.startWatchdogGuard(
                    applicationContext,
                    serviceScope,
                    cfg.navHideStrategy,
                    cfg.hideGestureLine
                )
                serviceScope.launch(Dispatchers.IO) {
                    NavBarGuard.applyFullScreenGestures(
                        applicationContext,
                        cfg.navHideStrategy,
                        cfg.hideGestureLine
                    )
                }
            } else {
                NavBarGuard.stopWatchdogGuard(applicationContext)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val current = config
        if (!current.enabled) return

        val pkg = event.packageName?.toString() ?: return

        if (current.bypassMode == BypassMode.EDGE_GESTURES) {
            if (current.edgeQuickSwitch && ::recentAppTracker.isInitialized) {
                recentAppTracker.recordForegroundPackage(
                    packageName = pkg,
                    targetLauncherPackage = current.targetLauncherPackage,
                    nowMs = SystemClock.elapsedRealtime()
                )
            }
            return
        }

        if (current.bypassMode != BypassMode.NATIVE_BRIDGE) return

        val targetPkg = current.targetLauncherPackage
        if (targetPkg.isBlank()) return

        val cls = event.className?.toString().orEmpty()

        if (!StockHomeFilter.isStockHyperOsLauncher(pkg)) {
            cancelPendingRedirect()
            return
        }

        val labels = buildList {
            event.contentDescription?.toString()?.let { add(it) }
            event.text.forEach { charSeq -> charSeq?.toString()?.let { add(it) } }
        }

        if (!StockHomeFilter.shouldRedirectToTarget(pkg, cls, labels, current.smartRecentsGuard)) {
            cancelPendingRedirect()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastRedirectTimeMs < 350L) return

        scheduleHomeRedirect(targetPkg, delayMs = current.redirectDelayMs.toLong())
    }

    private fun scheduleHomeRedirect(targetPkg: String, delayMs: Long) {
        cancelPendingRedirect()
        val runnable = Runnable {
            lastRedirectTimeMs = System.currentTimeMillis()
            HyperOsDiagnostics.launchTargetLauncher(applicationContext, targetPkg)
        }
        pendingRedirectRunnable = runnable
        if (delayMs <= 0L) {
            mainHandler.post(runnable)
        } else {
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    private fun cancelPendingRedirect() {
        pendingRedirectRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRedirectRunnable = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Only rebuild gesture overlays when orientation or display dimensions actually change.
        // Harmless configuration updates during app switches or closures must not tear down overlays.
        val geometryChanged = newConfig.orientation != lastOrientation ||
            newConfig.screenWidthDp != lastScreenWidthDp ||
            newConfig.screenHeightDp != lastScreenHeightDp
        if (!geometryChanged) return

        lastOrientation = newConfig.orientation
        lastScreenWidthDp = newConfig.screenWidthDp
        lastScreenHeightDp = newConfig.screenHeightDp

        if (::overlayManager.isInitialized) {
            val edgeActive = config.enabled &&
                config.bypassMode == BypassMode.EDGE_GESTURES &&
                isDeviceAwakeAndUnlocked()
            syncOverlay(config, active = edgeActive, forceRebuild = true)
        }
    }

    override fun onInterrupt() {
        cancelPendingRedirect()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (config.enabled && HyperOsDiagnostics.hasWriteSecureSettings(applicationContext)) {
            HyperOsDiagnostics.tryRestoreAccessibilityService(applicationContext)
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        updateForegroundKeepAlive(false)
        cancelPendingRedirect()
        runCatching { unregisterReceiver(screenReceiver) }
        if (::overlayManager.isInitialized) {
            overlayManager.detachAll()
            lastOverlaySignature = null
        }
        if (::recentAppTracker.isInitialized) {
            recentAppTracker.clear()
        }
        NavBarGuard.stopWatchdogGuard(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID_KEEPALIVE = 1002

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
