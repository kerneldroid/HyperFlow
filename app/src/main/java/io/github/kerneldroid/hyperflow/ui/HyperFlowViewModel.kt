package io.github.kerneldroid.hyperflow.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kerneldroid.hyperflow.HyperFlowApp
import io.github.kerneldroid.hyperflow.data.AppThemeMode
import io.github.kerneldroid.hyperflow.data.BypassMode
import io.github.kerneldroid.hyperflow.data.CircleToSearchBinding
import io.github.kerneldroid.hyperflow.data.HyperFlowConfig
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.data.WindowAnimStyle
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.AnimationScaleController
import io.github.kerneldroid.hyperflow.system.CircleToSearchAvailability
import io.github.kerneldroid.hyperflow.system.CircleToSearchLauncher
import io.github.kerneldroid.hyperflow.system.CircleToSearchStatus
import io.github.kerneldroid.hyperflow.system.CircleToSearchTriggerMethod
import io.github.kerneldroid.hyperflow.system.HyperFlowSafetyGuard
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.HyperOsStateSnapshot
import io.github.kerneldroid.hyperflow.system.LauncherAppInfo
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.NavWriteResult
import io.github.kerneldroid.hyperflow.system.SafetyStatusSnapshot
import io.github.kerneldroid.hyperflow.system.SystemAnimScales
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HyperFlowViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HyperFlowApp
    private val prefs = app.preferences

    val config: StateFlow<HyperFlowConfig> = prefs.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HyperFlowConfig()
    )

    private val _snapshot = MutableStateFlow(
        HyperOsStateSnapshot(
            defaultHomePackage = null,
            defaultHomeLabel = null,
            forceFsgNavBar = null,
            navigationMode = null,
            hideGestureLine = null,
            accessibilityEnabled = false,
            writeSecureSettingsGranted = false,
            batteryOptimizationIgnored = false,
            shizukuStatus = ShizukuStatus.NOT_RUNNING,
            privilegeBackendName = "Shizuku",
            circleToSearch = CircleToSearchStatus(
                availability = CircleToSearchAvailability.GOOGLE_NOT_INSTALLED,
                googleAppInstalled = false,
                hasContextualSearchFeature = false,
                googleIsDefaultAssistant = false,
                mictsInstalled = false
            )
        )
    )
    val snapshot: StateFlow<HyperOsStateSnapshot> = _snapshot.asStateFlow()

    private val _launchers = MutableStateFlow<List<LauncherAppInfo>>(emptyList())
    val launchers: StateFlow<List<LauncherAppInfo>> = _launchers.asStateFlow()

    private val _lastNavMessage = MutableStateFlow<Pair<NavWriteResult, Boolean>?>(null)
    val lastNavMessage: StateFlow<Pair<NavWriteResult, Boolean>?> = _lastNavMessage.asStateFlow()

    private val _systemAnimScales = MutableStateFlow(SystemAnimScales())
    val systemAnimScales: StateFlow<SystemAnimScales> = _systemAnimScales.asStateFlow()

    private val _remoteTransitionsReady = MutableStateFlow(false)
    val remoteTransitionsReady: StateFlow<Boolean> = _remoteTransitionsReady.asStateFlow()

    private val _safetyStatus = MutableStateFlow(SafetyStatusSnapshot())
    val safetyStatus: StateFlow<SafetyStatusSnapshot> = _safetyStatus.asStateFlow()

    init {
        refreshSystemState()
    }

    fun refreshSystemState() {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = HyperOsDiagnostics.readSnapshot(app)
            val installedLaunchers = HyperOsDiagnostics.getInstalledThirdPartyLaunchers(app)
            _snapshot.value = snap
            _launchers.value = installedLaunchers
            _systemAnimScales.value = AnimationScaleController.readScales(app)
            _safetyStatus.value = HyperFlowSafetyGuard.readSnapshot(app)
            _remoteTransitionsReady.value = snap.shizukuStatus == ShizukuStatus.AUTHORIZED &&
                ShizukuNavController.supportsRemoteTransitions(app)
            if (installedLaunchers.isNotEmpty()) {
                val currentCfg = prefs.configFlow.first()
                if (currentCfg.targetLauncherPackage.isBlank()) {
                    prefs.setTargetLauncher(installedLaunchers.first().packageName)
                }
            }
        }
    }

    fun clearNavMessage() {
        _lastNavMessage.value = null
    }

    fun setEnabled(value: Boolean) = viewModelScope.launch {
        val cfg = prefs.configFlow.first()
        prefs.setEnabled(value)
        if (cfg.bypassMode == BypassMode.EDGE_GESTURES) {
            launch(Dispatchers.IO) {
                if (value) {
                    NavBarGuard.applyFullScreenGestures(
                        app,
                        cfg.navHideStrategy,
                        cfg.effectiveHideSystemGestureLine,
                        force = true
                    )
                } else {
                    NavBarGuard.restoreThreeButtonBar(app)
                }
                _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            }
        }
    }

    fun setBypassMode(mode: BypassMode) = viewModelScope.launch { prefs.setBypassMode(mode) }

    fun setNavHideStrategy(strategy: NavHideStrategy) = viewModelScope.launch {
        val cfg = prefs.configFlow.first()
        prefs.setNavHideStrategy(strategy)
        if (cfg.enabled && cfg.bypassMode == BypassMode.EDGE_GESTURES) {
            val updatedCfg = cfg.copy(navHideStrategy = strategy)
            launch(Dispatchers.IO) {
                val res = NavBarGuard.applyFullScreenGestures(
                    app,
                    strategy,
                    updatedCfg.effectiveHideSystemGestureLine,
                    force = true
                )
                _lastNavMessage.value = res to false
                _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            }
        }
    }

    fun setTargetLauncher(pkg: String) = viewModelScope.launch { prefs.setTargetLauncher(pkg) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { prefs.setThemeMode(mode) }
    fun setRedirectDelayMs(ms: Int) = viewModelScope.launch { prefs.setRedirectDelayMs(ms) }
    fun setRedirectOnUnlock(v: Boolean) = viewModelScope.launch { prefs.setRedirectOnUnlock(v) }
    fun setSmartRecentsGuard(v: Boolean) = viewModelScope.launch { prefs.setSmartRecentsGuard(v) }
    fun setEdgeLeftBack(v: Boolean) = viewModelScope.launch { prefs.setEdgeLeftBack(v) }
    fun setEdgeRightBack(v: Boolean) = viewModelScope.launch { prefs.setEdgeRightBack(v) }
    fun setEdgeSideHoldRecents(v: Boolean) = viewModelScope.launch { prefs.setEdgeSideHoldRecents(v) }
    fun setEdgeBottomNav(v: Boolean) = viewModelScope.launch { prefs.setEdgeBottomNav(v) }
    fun setReserveBottomCenter(v: Boolean) = viewModelScope.launch {
        val cfg = prefs.configFlow.first()
        prefs.setReserveBottomCenter(v)
        if (cfg.enabled && cfg.bypassMode == BypassMode.EDGE_GESTURES) {
            launch(Dispatchers.IO) {
                NavBarGuard.applyFullScreenGestures(
                    app,
                    cfg.navHideStrategy,
                    cfg.copy(reserveBottomCenter = v).effectiveHideSystemGestureLine,
                    force = true
                )
                _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            }
        }
    }
    fun setEdgeQuickSwitch(v: Boolean) = viewModelScope.launch { prefs.setEdgeQuickSwitch(v) }
    fun setEdgeCornerAssistant(v: Boolean) = viewModelScope.launch {
        prefs.setEdgeCornerAssistant(v)
        if (v) {
            val cfg = prefs.configFlow.first()
            if (cfg.circleToSearchBinding == CircleToSearchBinding.CORNER_SWIPE) {
                prefs.setCircleToSearchBinding(CircleToSearchBinding.BOTTOM_HOLD)
            }
        }
    }
    fun setCircleToSearchEnabled(v: Boolean) = viewModelScope.launch { prefs.setCircleToSearchEnabled(v) }
    fun setCircleToSearchBinding(binding: CircleToSearchBinding) = viewModelScope.launch {
        prefs.setCircleToSearchBinding(binding)
        if (binding == CircleToSearchBinding.CORNER_SWIPE) {
            prefs.setEdgeCornerAssistant(false)
        }
    }
    fun setEdgeLandscapeGuard(v: Boolean) = viewModelScope.launch { prefs.setEdgeLandscapeGuard(v) }
    fun setEdgeHaptics(v: Boolean) = viewModelScope.launch { prefs.setEdgeHaptics(v) }
    fun setEdgeVisualPill(v: Boolean) = viewModelScope.launch { prefs.setEdgeVisualPill(v) }
    fun setShowBottomPill(v: Boolean) = viewModelScope.launch {
        val cfg = prefs.configFlow.first()
        prefs.setShowBottomPill(v)
        if (cfg.enabled &&
            cfg.bypassMode == BypassMode.EDGE_GESTURES &&
            cfg.navHideStrategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET
        ) {
            val updatedCfg = cfg.copy(showBottomPill = v)
            launch(Dispatchers.IO) {
                NavBarGuard.applyFullScreenGestures(
                    app,
                    cfg.navHideStrategy,
                    updatedCfg.effectiveHideSystemGestureLine,
                    force = true
                )
                _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            }
        }
    }
    fun setShowTouchZonesDebug(v: Boolean) = viewModelScope.launch { prefs.setShowTouchZonesDebug(v) }
    fun setEdgeWidthDp(dp: Int) = viewModelScope.launch { prefs.setEdgeWidthDp(dp) }
    fun setSideBottomOffsetDp(dp: Int) = viewModelScope.launch { prefs.setSideBottomOffsetDp(dp) }
    fun setBottomHeightDp(dp: Int) = viewModelScope.launch { prefs.setBottomHeightDp(dp) }
    fun setSwipeThresholdDp(dp: Int) = viewModelScope.launch { prefs.setSwipeThresholdDp(dp) }
    fun setNavGuardAutoRecover(v: Boolean) = viewModelScope.launch { prefs.setNavGuardAutoRecover(v) }

    fun setHideGestureLine(v: Boolean) = viewModelScope.launch {
        val cfg = prefs.configFlow.first()
        prefs.setHideGestureLine(v)
        if (cfg.enabled && cfg.bypassMode == BypassMode.EDGE_GESTURES) {
            val updatedCfg = cfg.copy(hideGestureLine = v)
            launch(Dispatchers.IO) {
                NavBarGuard.applyFullScreenGestures(
                    app,
                    cfg.navHideStrategy,
                    updatedCfg.effectiveHideSystemGestureLine,
                    force = true
                )
                _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            }
        }
    }

    fun testCircleToSearch(onResult: (CircleToSearchTriggerMethod) -> Unit) {
        CircleToSearchLauncher.trigger(app, viewModelScope, onResult)
    }

    fun applyFullScreenNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = prefs.configFlow.first()
            val res = NavBarGuard.applyFullScreenGestures(
                app,
                cfg.navHideStrategy,
                cfg.effectiveHideSystemGestureLine,
                force = true
            )
            _lastNavMessage.value = res to false
            _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
        }
    }

    fun restoreThreeButtonNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val res = NavBarGuard.restoreThreeButtonBar(app)
            _lastNavMessage.value = res to true
            _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
        }
    }

    fun setKeyboardGapFix(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = NavBarGuard.setKeyboardGapFix(app, enabled)
            if (res is NavWriteResult.Success) {
                prefs.setKeyboardGapFixEnabled(enabled)
            }
            _lastNavMessage.value = res to false
            _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
        }
    }

    fun requestShizukuPermission(): Boolean {
        return ShizukuNavController.requestPermission()
    }

    fun setShellAnimationsEnabled(v: Boolean) = viewModelScope.launch { prefs.setShellAnimationsEnabled(v) }
    fun setAnimHomeCloseEnabled(v: Boolean) = viewModelScope.launch { prefs.setAnimHomeCloseEnabled(v) }
    fun setAnimIconReturnEnabled(v: Boolean) = viewModelScope.launch { prefs.setAnimIconReturnEnabled(v) }
    fun setAnimQuickSwitchEnabled(v: Boolean) = viewModelScope.launch { prefs.setAnimQuickSwitchEnabled(v) }
    fun setAnimStyle(style: WindowAnimStyle) = viewModelScope.launch { prefs.setAnimStyle(style) }
    fun setAnimDurationMs(ms: Int) = viewModelScope.launch { prefs.setAnimDurationMs(ms) }
    fun setAnimCornerRadiusDp(dp: Int) = viewModelScope.launch { prefs.setAnimCornerRadiusDp(dp) }
    fun setAutoAdaptStockLauncher(v: Boolean) = viewModelScope.launch { prefs.setAutoAdaptStockLauncher(v) }
    fun setEdgeTouchPassthrough(v: Boolean) = viewModelScope.launch { prefs.setEdgeTouchPassthrough(v) }
    fun setTileBankingMode(v: Boolean) = viewModelScope.launch { prefs.setTileBankingMode(v) }

    fun cleanUninstallPrep() {
        viewModelScope.launch(Dispatchers.IO) {
            prefs.setEnabled(false)
            prefs.setKeyboardGapFixEnabled(false)
            prefs.setShellAnimationsEnabled(false)
            val res = NavBarGuard.cleanUninstallReset(app, resetAnimationScales = true)
            _lastNavMessage.value = res to true
            _systemAnimScales.value = AnimationScaleController.readScales(app)
            _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            _safetyStatus.value = HyperFlowSafetyGuard.readSnapshot(app)
        }
    }

    fun buildDiagnosticReport(): String {
        return HyperOsDiagnostics.buildDiagnosticReportMarkdown(
            context = app,
            config = config.value,
            snapshot = snapshot.value,
            safety = safetyStatus.value,
            remoteTransitionsReady = remoteTransitionsReady.value
        )
    }

    fun resetSafeMode() {
        viewModelScope.launch(Dispatchers.IO) {
            HyperFlowSafetyGuard.clearSafeMode(app)
            _safetyStatus.value = HyperFlowSafetyGuard.readSnapshot(app)
        }
    }

    fun emergencyRestoreSystemNav() {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = HyperFlowSafetyGuard.restoreSystemNavigationSync(app)
            if (!ok) {
                NavBarGuard.restoreThreeButtonBar(app)
            }
            _snapshot.value = HyperOsDiagnostics.readSnapshot(app)
            _safetyStatus.value = HyperFlowSafetyGuard.readSnapshot(app)
        }
    }

    fun setSystemAnimScale(key: String, value: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = AnimationScaleController.writeScale(app, key, value)
            _systemAnimScales.value = AnimationScaleController.readScales(app)
            if (res !is NavWriteResult.Success) {
                _lastNavMessage.value = res to false
            }
        }
    }
}
