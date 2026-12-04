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
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import io.github.kerneldroid.hyperflow.system.CircleToSearchAvailability
import io.github.kerneldroid.hyperflow.system.CircleToSearchLauncher
import io.github.kerneldroid.hyperflow.system.CircleToSearchStatus
import io.github.kerneldroid.hyperflow.system.CircleToSearchTriggerMethod
import io.github.kerneldroid.hyperflow.system.HyperOsDiagnostics
import io.github.kerneldroid.hyperflow.system.HyperOsStateSnapshot
import io.github.kerneldroid.hyperflow.system.LauncherAppInfo
import io.github.kerneldroid.hyperflow.system.NavBarGuard
import io.github.kerneldroid.hyperflow.system.NavWriteResult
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

    init {
        refreshSystemState()
    }

    fun refreshSystemState() {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = HyperOsDiagnostics.readSnapshot(app)
            val installedLaunchers = HyperOsDiagnostics.getInstalledThirdPartyLaunchers(app)
            _snapshot.value = snap
            _launchers.value = installedLaunchers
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
                        cfg.hideGestureLine,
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
            launch(Dispatchers.IO) {
                val res = NavBarGuard.applyFullScreenGestures(
                    app,
                    strategy,
                    cfg.hideGestureLine,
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
    fun setShowBottomPill(v: Boolean) = viewModelScope.launch { prefs.setShowBottomPill(v) }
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
            launch(Dispatchers.IO) {
                NavBarGuard.applyFullScreenGestures(app, cfg.navHideStrategy, v, force = true)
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
                cfg.hideGestureLine,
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
}
