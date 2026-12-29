package io.github.kerneldroid.hyperflow.service

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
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
import io.github.kerneldroid.hyperflow.system.HomeLauncherState
import io.github.kerneldroid.hyperflow.system.HyperFlowSafetyGuard
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.IconBoundsTracker
import io.github.kerneldroid.hyperflow.system.LauncherIconIndexer
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.RecentAppTracker
import io.github.kerneldroid.hyperflow.system.StockHomeFilter
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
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
        val reserveBottomCenter: Boolean,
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
    private lateinit var iconBoundsTracker: IconBoundsTracker
    private lateinit var launcherIconIndexer: LauncherIconIndexer
    private val homeTransitionInFlight = AtomicBoolean(false)

    @Volatile
    private var config: HyperFlowConfig = HyperFlowConfig()

    private var lastOverlaySignature: OverlayLayoutSignature? = null
    private var lastNavGuardSignature: NavGuardSignature? = null
    private var lastOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var lastScreenWidthDp: Int = 0
    private var lastScreenHeightDp: Int = 0
    private var lastDisplayRotation: Int = -1
    private var allHomePackages: Set<String> = emptySet()
    private var displayListener: DisplayManager.DisplayListener? = null
    private var foregroundActive = false
    private var pendingRedirectRunnable: Runnable? = null
    private var lastRedirectTimeMs = 0L
    private val postUnlockCheckRunnables = mutableListOf<Runnable>()

    private fun isDeviceAwakeAndUnlocked(): Boolean {
        val pm = getSystemService(PowerManager::class.java)
        val km = getSystemService(KeyguardManager::class.java)
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    private fun cancelPostUnlockChecks() {
        postUnlockCheckRunnables.forEach { mainHandler.removeCallbacks(it) }
        postUnlockCheckRunnables.clear()
    }

    private fun schedulePostUnlockSelfHeal() {
        cancelPostUnlockChecks()
        val delays = longArrayOf(300L, 900L)
        for (delay in delays) {
            val r = Runnable {
                val current = config
                if (!current.enabled || current.bypassMode != BypassMode.EDGE_GESTURES) return@Runnable
                if (!::overlayManager.isInitialized) return@Runnable
                val eff = effectiveConfigForCurrentLauncher(current)
                val unlocked = isDeviceAwakeAndUnlocked()
                if (unlocked && !overlayManager.hasAttachedOverlays()) {
                    syncOverlay(eff, active = true, forceRebuild = true)
                } else if (!unlocked && overlayManager.hasAttachedOverlays()) {
                    overlayManager.detachAll()
                    lastOverlaySignature = null
                }
            }
            postUnlockCheckRunnables.add(r)
            mainHandler.postDelayed(r, delay)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val current = config
            val eff = effectiveConfigForCurrentLauncher(current)
            val stockCompanion = isStockCompanionMode(current)
            when (action) {
                Intent.ACTION_SCREEN_OFF -> {
                    cancelPostUnlockChecks()
                    if (::overlayManager.isInitialized) {
                        overlayManager.detachAll()
                        lastOverlaySignature = null
                    }
                    cancelPendingRedirect()
                }
                Intent.ACTION_SCREEN_ON -> {
                    val unlocked = isDeviceAwakeAndUnlocked()
                    if (::overlayManager.isInitialized) {
                        val edgeActive = eff.enabled &&
                            eff.bypassMode == BypassMode.EDGE_GESTURES &&
                            unlocked
                        syncOverlay(eff, edgeActive, forceRebuild = edgeActive && !overlayManager.hasAttachedOverlays())
                    }
                    if (unlocked && eff.enabled &&
                        !stockCompanion &&
                        eff.bypassMode == BypassMode.EDGE_GESTURES &&
                        eff.navGuardAutoRecover
                    ) {
                        serviceScope.launch(Dispatchers.IO) {
                            NavBarGuard.applyFullScreenGestures(
                                applicationContext,
                                eff.navHideStrategy,
                                eff.effectiveHideSystemGestureLine
                            )
                        }
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    if (!eff.enabled) return
                    when (eff.bypassMode) {
                        BypassMode.NATIVE_BRIDGE -> {
                            if (!stockCompanion && eff.redirectOnUnlock && eff.targetLauncherPackage.isNotBlank()) {
                                scheduleHomeRedirect(eff.targetLauncherPackage, delayMs = 80L)
                            }
                        }
                        BypassMode.EDGE_GESTURES -> {
                            if (::overlayManager.isInitialized && isDeviceAwakeAndUnlocked()) {
                                syncOverlay(eff, active = true, forceRebuild = true)
                                schedulePostUnlockSelfHeal()
                            }
                            if (!stockCompanion && eff.navGuardAutoRecover) {
                                serviceScope.launch(Dispatchers.IO) {
                                    NavBarGuard.applyFullScreenGestures(
                                        applicationContext,
                                        eff.navHideStrategy,
                                        eff.effectiveHideSystemGestureLine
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
        // Tear down any lingering overlay from a prior service session (e.g., in-place APK update).
        detachStaleOverlays()
        activeInstanceRef = WeakReference(this)
        isRunning = true
        lastOrientation = resources.configuration.orientation
        lastScreenWidthDp = resources.configuration.screenWidthDp
        lastScreenHeightDp = resources.configuration.screenHeightDp
        allHomePackages = HyperOsDiagnostics.getAllInstalledHomePackages(applicationContext)
        recentAppTracker = RecentAppTracker(selfPackage = packageName)
        iconBoundsTracker = IconBoundsTracker(selfPackage = packageName)
        launcherIconIndexer = LauncherIconIndexer(service = this, scope = serviceScope)
        launcherIconIndexer.rebuildPackageLabels(applicationContext)
        overlayManager = EdgeGestureOverlayManager(
            service = this,
            serviceScope = serviceScope,
            onDirectionalAppSwitch = ::handleDirectionalAppSwitch,
            onHomeGesture = ::handleHomeGesture,
            onRecentsGesture = ::handleRecentsGesture
        )
        HyperFlowSafetyGuard.registerEmergencyDetach {
            if (::overlayManager.isInitialized) {
                runCatching { overlayManager.detachAll() }
            }
        }
        registerDisplayRotationListener()
        HyperFlowTileService.requestTileRefresh(applicationContext)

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

    private fun registerDisplayRotationListener() {
        val dm = getSystemService(DisplayManager::class.java) ?: return
        lastDisplayRotation = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: -1
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val rot = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: return
                if (rot != lastDisplayRotation) {
                    lastDisplayRotation = rot
                    if (::overlayManager.isInitialized) {
                        val eff = effectiveConfigForCurrentLauncher(config)
                        val edgeActive = eff.enabled &&
                            eff.bypassMode == BypassMode.EDGE_GESTURES &&
                            isDeviceAwakeAndUnlocked()
                        syncOverlay(eff, active = edgeActive, forceRebuild = true)
                    }
                }
            }
        }
        displayListener = listener
        dm.registerDisplayListener(listener, mainHandler)
    }

    private fun handleRecentsGesture() {
        val am = getSystemService(ActivityManager::class.java)
        val pinned = am?.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_PINNED
        if (pinned) {
            val exitLocked = runCatching {
                Settings.Secure.getInt(contentResolver, "lock_to_app_exit_locked", 0)
            }.getOrDefault(0) == 1
            if (!exitLocked && ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
                serviceScope.launch(Dispatchers.IO) {
                    val unpinned = ShizukuNavController.stopLockTaskMode(applicationContext)
                    if (!unpinned) {
                        mainHandler.post {
                            if (::overlayManager.isInitialized) {
                                overlayManager.temporarilyDisableBottomTouchForUnpin(4000L)
                            }
                        }
                    }
                }
            } else if (::overlayManager.isInitialized) {
                // Temporarily yield bottom touch so the user can perform the system unpin gesture.
                overlayManager.temporarilyDisableBottomTouchForUnpin(4000L)
            }
            return
        }
        performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    private fun handleHomeGesture(releaseX: Float, releaseY: Float): Boolean {
        val current = config
        if (!current.shellAnimationsEnabled || !current.animHomeCloseEnabled) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (ShizukuNavController.getStatus() != ShizukuStatus.AUTHORIZED) return false

        // Never run Home-close RemoteTransition when already on Home (prevents infinite
        // re-trigger loop and prevents rounding the launcher window itself).
        if (::iconBoundsTracker.isInitialized &&
            iconBoundsTracker.isOnLauncher(current.targetLauncherPackage)
        ) {
            return false
        }

        // Ignore rapid re-swipes while a Home-close transition is already animating.
        if (!homeTransitionInFlight.compareAndSet(false, true)) {
            return true
        }

        val density = resources.displayMetrics.density
        val currentPkg = if (::iconBoundsTracker.isInitialized) {
            iconBoundsTracker.getCurrentForegroundPackage()
        } else {
            null
        }
        // Priority: 1) Pre-indexed exact Home icon rect -> 2) Click-correlated LRU rect -> 3) Release point
        val iconTarget = if (current.animIconReturnEnabled) {
            val indexed = if (::launcherIconIndexer.isInitialized) {
                launcherIconIndexer.resolveIconForPackage(currentPkg)
            } else {
                null
            }
            indexed ?: if (::iconBoundsTracker.isInitialized) {
                iconBoundsTracker.getCurrentForegroundTarget()
            } else {
                null
            }
        } else {
            null
        }
        val targetX = iconTarget?.centerX ?: releaseX
        val targetY = iconTarget?.centerY ?: releaseY
        val targetW = iconTarget?.width ?: 0f
        val targetH = iconTarget?.height ?: 0f
        val cornerPx = current.animCornerRadiusDp * density
        val launcherPkg = current.targetLauncherPackage
        val durationMs = current.animDurationMs
        val styleId = current.animStyle.engineId

        mainHandler.postDelayed({ homeTransitionInFlight.set(false) }, durationMs.toLong() + 120L)

        serviceScope.launch(Dispatchers.IO) {
            val ok = ShizukuNavController.launchHomeWithTransition(
                context = applicationContext,
                targetLauncherPackage = launcherPkg,
                targetX = targetX,
                targetY = targetY,
                targetW = targetW,
                targetH = targetH,
                durationMs = durationMs,
                cornerRadiusPx = cornerPx,
                styleId = styleId
            )
            if (!ok) {
                homeTransitionInFlight.set(false)
                val err = ShizukuNavController.getLastRemoteTransitionError(applicationContext)
                if (err.isNotBlank()) {
                    HyperFlowSafetyGuard.recordRemoteTransitionFailure(applicationContext, err)
                    if (!ShizukuNavController.supportsRemoteTransitions(applicationContext)) {
                        (application as? HyperFlowApp)?.preferences?.setShellAnimationsEnabled(false)
                    }
                }
                mainHandler.post {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
        }
        return true
    }

    private fun handleDirectionalAppSwitch(direction: RecentAppTracker.SwitchDirection): Boolean {
        if (!::recentAppTracker.isInitialized) return false
        val targetPkg = recentAppTracker.resolveSwitchTarget(
            direction = direction,
            nowMs = SystemClock.elapsedRealtime()
        ) ?: return false

        val current = config
        if (current.shellAnimationsEnabled &&
            current.animQuickSwitchEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        ) {
            val slideDir = if (direction == RecentAppTracker.SwitchDirection.OLDER) 1 else -1
            val cornerPx = current.animCornerRadiusDp * resources.displayMetrics.density
            serviceScope.launch(Dispatchers.IO) {
                val ok = ShizukuNavController.launchPackageWithTransition(
                    context = applicationContext,
                    packageName = targetPkg,
                    slideDirection = slideDir,
                    durationMs = current.animDurationMs,
                    cornerRadiusPx = cornerPx,
                    styleId = current.animStyle.engineId
                )
                if (!ok) {
                    mainHandler.post { launchPackageFallback(targetPkg) }
                }
            }
            return true
        }

        return launchPackageFallback(targetPkg)
    }

    private fun launchPackageFallback(targetPkg: String): Boolean {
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

        if (ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED &&
            isSafePackageName(targetPkg)
        ) {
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
            reserveBottomCenter = cfg.reserveBottomCenter,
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
        overlayManager.update(cfg, active = active)
        lastOverlaySignature = if (!active || overlayManager.hasAttachedOverlays()) signature else null
    }

    private fun isStockCompanionMode(cfg: HyperFlowConfig): Boolean {
        if (!cfg.autoAdaptStockLauncher) return false
        return StockHomeFilter.detectDefaultHomeState(applicationContext) == HomeLauncherState.STOCK_OEM
    }

    private fun effectiveConfigForCurrentLauncher(cfg: HyperFlowConfig): HyperFlowConfig {
        if (!isStockCompanionMode(cfg)) return cfg
        // On a stock OEM launcher, native full-screen gestures already work without hacks.
        // Adapt HyperFlow into a clean companion (no duplicate bottom pill, no nav bar hacks).
        return cfg.copy(
            showBottomPill = false,
            edgeBottomNav = cfg.edgeCornerAssistant || cfg.circleToSearchEnabled,
            navGuardAutoRecover = false
        )
    }

    private fun applyModeState(cfg: HyperFlowConfig) {
        if (HyperFlowSafetyGuard.isSafeModeTripped(applicationContext)) {
            updateForegroundKeepAlive(false)
            syncOverlay(cfg, active = false, forceRebuild = true)
            NavBarGuard.stopWatchdogGuard(applicationContext)
            return
        }

        val effectiveCfg = effectiveConfigForCurrentLauncher(cfg)
        val stockCompanion = isStockCompanionMode(cfg)

        updateForegroundKeepAlive(effectiveCfg.enabled)

        val edgeMode = effectiveCfg.enabled && effectiveCfg.bypassMode == BypassMode.EDGE_GESTURES
        val edgeActive = edgeMode && isDeviceAwakeAndUnlocked()
        val redirectActive = effectiveCfg.enabled && !stockCompanion && effectiveCfg.bypassMode == BypassMode.NATIVE_BRIDGE
        val trackIconReturn = edgeMode &&
            !stockCompanion &&
            effectiveCfg.shellAnimationsEnabled &&
            effectiveCfg.animHomeCloseEnabled &&
            effectiveCfg.animIconReturnEnabled

        runCatching {
            serviceInfo?.let { info ->
                var desiredEvents = 0
                // Keep TYPE_WINDOW_STATE_CHANGED active in Edge Gestures mode so overlays
                // self-heal immediately after unlock even if Doze drops ACTION_USER_PRESENT.
                // Intentionally omit TYPE_WINDOW_CONTENT_CHANGED to eliminate background wakeups.
                if (redirectActive || edgeMode) {
                    desiredEvents = desiredEvents or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                }
                if (trackIconReturn) {
                    desiredEvents = desiredEvents or
                        AccessibilityEvent.TYPE_VIEW_CLICKED or
                        AccessibilityEvent.TYPE_VIEW_SCROLLED
                }
                if (info.eventTypes != desiredEvents) {
                    info.eventTypes = desiredEvents
                    serviceInfo = info
                }
            }
        }

        syncOverlay(effectiveCfg, active = edgeActive, forceRebuild = false)

        val navGuardActive = effectiveCfg.enabled &&
            !stockCompanion &&
            effectiveCfg.bypassMode == BypassMode.EDGE_GESTURES &&
            effectiveCfg.navGuardAutoRecover
        val effectiveHideLine = effectiveCfg.effectiveHideSystemGestureLine
        val navGuardSignature = NavGuardSignature(
            active = navGuardActive,
            navHideStrategy = effectiveCfg.navHideStrategy,
            hideGestureLine = effectiveHideLine
        )
        if (navGuardSignature != lastNavGuardSignature) {
            lastNavGuardSignature = navGuardSignature
            if (navGuardActive) {
                NavBarGuard.startWatchdogGuard(
                    applicationContext,
                    serviceScope,
                    effectiveCfg.navHideStrategy,
                    effectiveHideLine
                )
                serviceScope.launch(Dispatchers.IO) {
                    NavBarGuard.applyFullScreenGestures(
                        applicationContext,
                        effectiveCfg.navHideStrategy,
                        effectiveHideLine
                    )
                    // Re-sync overlay after system hide_gesture_line updates so custom pill appears cleanly.
                    mainHandler.post {
                        if (::overlayManager.isInitialized) {
                            val currentCfg = effectiveConfigForCurrentLauncher(config)
                            val activeNow = currentCfg.enabled &&
                                currentCfg.bypassMode == BypassMode.EDGE_GESTURES &&
                                isDeviceAwakeAndUnlocked()
                            syncOverlay(currentCfg, active = activeNow, forceRebuild = true)
                        }
                    }
                }
            } else {
                NavBarGuard.stopWatchdogGuard(applicationContext)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val current = config
        if (!current.enabled) return

        val pkg = event.packageName?.toString() ?: return

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (current.bypassMode == BypassMode.EDGE_GESTURES &&
                current.shellAnimationsEnabled &&
                current.animIconReturnEnabled &&
                ::iconBoundsTracker.isInitialized &&
                current.targetLauncherPackage.isNotBlank() &&
                pkg == current.targetLauncherPackage
            ) {
                val src = event.source
                if (src != null) {
                    try {
                        val rect = Rect()
                        src.getBoundsInScreen(rect)
                        val density = resources.displayMetrics.density
                        val minPx = 24f * density
                        val maxPx = 190f * density
                        val w = rect.width().toFloat()
                        val h = rect.height().toFloat()
                        if (w in minPx..maxPx && h in minPx..maxPx) {
                            iconBoundsTracker.recordLauncherIconClick(
                                centerX = rect.exactCenterX(),
                                centerY = rect.exactCenterY(),
                                width = w,
                                height = h,
                                nowMs = SystemClock.elapsedRealtime()
                            )
                        }
                    } finally {
                        @Suppress("DEPRECATION")
                        runCatching { src.recycle() }
                    }
                }
            }
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            if (current.bypassMode == BypassMode.EDGE_GESTURES &&
                current.shellAnimationsEnabled &&
                current.animIconReturnEnabled &&
                ::launcherIconIndexer.isInitialized &&
                current.targetLauncherPackage.isNotBlank() &&
                pkg == current.targetLauncherPackage
            ) {
                launcherIconIndexer.onLauncherVisibleOrChanged(
                    launcherPkg = pkg,
                    eventType = event.eventType,
                    contentChangeTypes = event.contentChangeTypes
                )
            }
            return
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        if (current.bypassMode == BypassMode.EDGE_GESTURES) {
            val eff = effectiveConfigForCurrentLauncher(current)
            // Self-healing lock-state guard: keep overlays strictly off on keyguard/sleep,
            // and automatically revive them on the very first window event after unlock.
            if (::overlayManager.isInitialized) {
                val unlocked = isDeviceAwakeAndUnlocked()
                if (!unlocked) {
                    if (overlayManager.hasAttachedOverlays()) {
                        overlayManager.detachAll()
                        lastOverlaySignature = null
                    }
                    return
                } else if (!overlayManager.hasAttachedOverlays()) {
                    syncOverlay(eff, active = true, forceRebuild = true)
                }
            }

            val nowMs = SystemClock.elapsedRealtime()
            if (eff.edgeQuickSwitch && ::recentAppTracker.isInitialized) {
                recentAppTracker.recordForegroundPackage(
                    packageName = pkg,
                    targetLauncherPackage = eff.targetLauncherPackage,
                    nowMs = nowMs,
                    excludedLaunchers = allHomePackages
                )
                if (ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
                    serviceScope.launch(Dispatchers.IO) {
                        val visible = ShizukuNavController.getVisibleRecentPackages(applicationContext, 10)
                        if (visible.isNotEmpty()) {
                            recentAppTracker.syncFromVisibleTasks(
                                visiblePackages = visible,
                                targetLauncherPackage = eff.targetLauncherPackage,
                                excludedLaunchers = allHomePackages
                            )
                        }
                    }
                }
            }
            if (::iconBoundsTracker.isInitialized) {
                iconBoundsTracker.onForegroundPackageChanged(
                    packageName = pkg,
                    targetLauncherPackage = current.targetLauncherPackage,
                    nowMs = nowMs
                )
            }
            if (current.shellAnimationsEnabled &&
                current.animIconReturnEnabled &&
                ::launcherIconIndexer.isInitialized &&
                current.targetLauncherPackage.isNotBlank()
            ) {
                if (pkg == current.targetLauncherPackage) {
                    launcherIconIndexer.onLauncherVisibleOrChanged(
                        launcherPkg = pkg,
                        eventType = event.eventType,
                        contentChangeTypes = 0
                    )
                } else {
                    launcherIconIndexer.onLeftLauncher()
                }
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
            val eff = effectiveConfigForCurrentLauncher(config)
            val edgeActive = eff.enabled &&
                eff.bypassMode == BypassMode.EDGE_GESTURES &&
                isDeviceAwakeAndUnlocked()
            syncOverlay(eff, active = edgeActive, forceRebuild = true)
        }
    }

    override fun onInterrupt() {
        cancelPendingRedirect()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Synchronously remove all TYPE_ACCESSIBILITY_OVERLAY views on unbind so an in-place
        // APK update or rapid rebind can NEVER leave a zombie gesture bar on screen.
        if (::overlayManager.isInitialized) {
            overlayManager.detachAll()
            lastOverlaySignature = null
        }
        val cfg = config
        if (cfg.enabled &&
            !HyperFlowSafetyGuard.isSafeModeTripped(applicationContext) &&
            HyperOsDiagnostics.hasWriteSecureSettings(applicationContext)
        ) {
            HyperOsDiagnostics.tryRestoreAccessibilityService(applicationContext)
        } else if (cfg.enabled &&
            cfg.bypassMode == BypassMode.EDGE_GESTURES &&
            cfg.navHideStrategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET
        ) {
            // If service is being torn down without ability to self-restore, restore system nav
            // (try synchronous WRITE_SECURE_SETTINGS first, then Shizuku fallback).
            val restored = HyperFlowSafetyGuard.restoreSystemNavigationSync(applicationContext)
            if (!restored && ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
                (application as? HyperFlowApp)?.appScope?.launch {
                    NavBarGuard.restoreThreeButtonBar(applicationContext)
                }
            }
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        isRunning = false
        if (activeInstanceRef?.get() === this) {
            activeInstanceRef = null
        }
        HyperFlowSafetyGuard.registerEmergencyDetach(null)
        displayListener?.let { listener ->
            runCatching { getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(listener) }
        }
        displayListener = null
        updateForegroundKeepAlive(false)
        cancelPendingRedirect()
        cancelPostUnlockChecks()
        runCatching { unregisterReceiver(screenReceiver) }
        if (::overlayManager.isInitialized) {
            overlayManager.detachAll()
            lastOverlaySignature = null
        }
        if (::recentAppTracker.isInitialized) {
            recentAppTracker.clear()
        }
        if (::iconBoundsTracker.isInitialized) {
            iconBoundsTracker.clear()
        }
        if (::launcherIconIndexer.isInitialized) {
            launcherIconIndexer.clear()
        }
        NavBarGuard.stopWatchdogGuard(applicationContext)
        HyperFlowTileService.requestTileRefresh(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID_KEEPALIVE = 1002
        private val SAFE_PACKAGE_REGEX = Regex("^[A-Za-z0-9_.]+$")

        internal fun isSafePackageName(pkg: String?): Boolean {
            return !pkg.isNullOrBlank() && SAFE_PACKAGE_REGEX.matches(pkg)
        }

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var activeInstanceRef: WeakReference<HyperFlowAccessibilityService>? = null

        fun detachStaleOverlays() {
            val prev = activeInstanceRef?.get() ?: return
            runCatching {
                prev.mainHandler.post {
                    if (prev::overlayManager.isInitialized) {
                        prev.overlayManager.detachAll()
                        prev.lastOverlaySignature = null
                    }
                }
            }
        }
    }
}
