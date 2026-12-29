package io.github.kerneldroid.hyperflow.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.hyperFlowDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "hyperflow_settings"
)

enum class BypassMode(val id: String) {
    NATIVE_BRIDGE("native_bridge"),
    EDGE_GESTURES("edge_gestures");

    companion object {
        fun fromId(id: String?): BypassMode = entries.firstOrNull { it.id == id } ?: EDGE_GESTURES
    }
}

enum class NavHideStrategy(val id: String) {
    AOSP_GESTURAL_INSET("aosp_gestural_inset"),
    HYPEROS_FSG_ZERO_INSET("hyperos_fsg_zero_inset");

    companion object {
        fun fromId(id: String?): NavHideStrategy =
            entries.firstOrNull { it.id == id } ?: AOSP_GESTURAL_INSET
    }
}

enum class CircleToSearchBinding(val id: String) {
    BOTTOM_HOLD("bottom_hold"),
    CORNER_SWIPE("corner_swipe"),
    SIDE_HOLD("side_hold");

    companion object {
        fun fromId(id: String?): CircleToSearchBinding =
            entries.firstOrNull { it.id == id } ?: BOTTOM_HOLD
    }
}

enum class AppThemeMode(val id: String) {
    MONET_SYSTEM("monet_system"),
    MONET_LIGHT("monet_light"),
    MONET_DARK("monet_dark"),
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromId(id: String?): AppThemeMode = entries.firstOrNull { it.id == id } ?: MONET_SYSTEM
    }
}

enum class WindowAnimStyle(val id: String, val engineId: Int) {
    HYPER_SPRING("hyper_spring", 0),
    IOS_FLUID("ios_fluid", 1),
    SNAPPY_PIXEL("snappy_pixel", 2);

    companion object {
        fun fromId(id: String?): WindowAnimStyle =
            entries.firstOrNull { it.id == id } ?: HYPER_SPRING
    }
}

data class HyperFlowConfig(
    val enabled: Boolean = true,
    val bypassMode: BypassMode = BypassMode.EDGE_GESTURES,
    val navHideStrategy: NavHideStrategy = NavHideStrategy.AOSP_GESTURAL_INSET,
    val targetLauncherPackage: String = "",
    val themeMode: AppThemeMode = AppThemeMode.MONET_SYSTEM,
    val redirectDelayMs: Int = 140,
    val redirectOnUnlock: Boolean = true,
    val smartRecentsGuard: Boolean = true,
    val edgeLeftBack: Boolean = true,
    val edgeRightBack: Boolean = true,
    val edgeSideHoldRecents: Boolean = true,
    val edgeBottomNav: Boolean = true,
    val edgeQuickSwitch: Boolean = true,
    val edgeCornerAssistant: Boolean = false,
    val circleToSearchEnabled: Boolean = true,
    val circleToSearchBinding: CircleToSearchBinding = CircleToSearchBinding.BOTTOM_HOLD,
    val edgeLandscapeGuard: Boolean = true,
    val edgeHaptics: Boolean = true,
    val edgeVisualPill: Boolean = true,
    val showBottomPill: Boolean = true,
    val showTouchZonesDebug: Boolean = false,
    val edgeWidthDp: Int = 24,
    val sideBottomOffsetDp: Int = 110,
    val bottomHeightDp: Int = 24,
    val swipeThresholdDp: Int = 38,
    val navGuardAutoRecover: Boolean = true,
    val hideGestureLine: Boolean = false,
    val keyboardGapFixEnabled: Boolean = false,
    val shellAnimationsEnabled: Boolean = false,
    val animHomeCloseEnabled: Boolean = true,
    val animIconReturnEnabled: Boolean = true,
    val animQuickSwitchEnabled: Boolean = true,
    val animStyle: WindowAnimStyle = WindowAnimStyle.HYPER_SPRING,
    val animDurationMs: Int = 250,
    val animCornerRadiusDp: Int = 28,
    val autoAdaptStockLauncher: Boolean = true,
    val edgeTouchPassthrough: Boolean = true,
    val tileBankingMode: Boolean = false,
    val reserveBottomCenter: Boolean = false
) {
    /**
     * In HyperOS 0dp FSG mode, hide the system gesture line whenever HyperFlow renders its own
     * bottom pill so two stacked gesture pills can never appear simultaneously.
     */
    val effectiveHideSystemGestureLine: Boolean
        get() = !reserveBottomCenter && (hideGestureLine ||
            (navHideStrategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET && edgeBottomNav && showBottomPill))
}

class HyperFlowPreferences(private val context: Context) {

    val configFlow: Flow<HyperFlowConfig> = context.hyperFlowDataStore.data.map { prefs ->
        HyperFlowConfig(
            enabled = prefs[KEY_ENABLED] ?: true,
            bypassMode = BypassMode.fromId(prefs[KEY_BYPASS_MODE]),
            navHideStrategy = NavHideStrategy.fromId(prefs[KEY_NAV_HIDE_STRATEGY]),
            targetLauncherPackage = prefs[KEY_TARGET_LAUNCHER] ?: "",
            themeMode = AppThemeMode.fromId(prefs[KEY_THEME_MODE]),
            redirectDelayMs = (prefs[KEY_REDIRECT_DELAY_MS] ?: 140).coerceIn(0, 500),
            redirectOnUnlock = prefs[KEY_REDIRECT_ON_UNLOCK] ?: true,
            smartRecentsGuard = prefs[KEY_SMART_RECENTS_GUARD] ?: true,
            edgeLeftBack = prefs[KEY_EDGE_LEFT_BACK] ?: true,
            edgeRightBack = prefs[KEY_EDGE_RIGHT_BACK] ?: true,
            edgeSideHoldRecents = prefs[KEY_EDGE_SIDE_HOLD_RECENTS] ?: true,
            edgeBottomNav = prefs[KEY_EDGE_BOTTOM_NAV] ?: true,
            edgeQuickSwitch = prefs[KEY_EDGE_QUICK_SWITCH] ?: true,
            edgeCornerAssistant = prefs[KEY_EDGE_CORNER_ASSISTANT] ?: false,
            circleToSearchEnabled = prefs[KEY_CTS_ENABLED] ?: true,
            circleToSearchBinding = CircleToSearchBinding.fromId(prefs[KEY_CTS_BINDING]),
            edgeLandscapeGuard = prefs[KEY_EDGE_LANDSCAPE_GUARD] ?: true,
            edgeHaptics = prefs[KEY_EDGE_HAPTICS] ?: true,
            edgeVisualPill = prefs[KEY_EDGE_VISUAL_PILL] ?: true,
            showBottomPill = prefs[KEY_SHOW_BOTTOM_PILL] ?: true,
            showTouchZonesDebug = prefs[KEY_SHOW_TOUCH_ZONES_DEBUG] ?: false,
            edgeWidthDp = (prefs[KEY_EDGE_WIDTH_DP] ?: 24).coerceIn(12, 40),
            sideBottomOffsetDp = (prefs[KEY_SIDE_BOTTOM_OFFSET_DP] ?: 110).coerceIn(0, 320),
            bottomHeightDp = (prefs[KEY_BOTTOM_HEIGHT_DP] ?: 24).coerceIn(12, 36),
            swipeThresholdDp = (prefs[KEY_SWIPE_THRESHOLD_DP] ?: 38).coerceIn(24, 90),
            navGuardAutoRecover = prefs[KEY_NAV_GUARD_AUTO] ?: true,
            hideGestureLine = prefs[KEY_HIDE_GESTURE_LINE_V2] ?: false,
            keyboardGapFixEnabled = prefs[KEY_KEYBOARD_GAP_FIX] ?: false,
            shellAnimationsEnabled = prefs[KEY_SHELL_ANIM_ENABLED] ?: false,
            animHomeCloseEnabled = prefs[KEY_ANIM_HOME_CLOSE] ?: true,
            animIconReturnEnabled = prefs[KEY_ANIM_ICON_RETURN] ?: true,
            animQuickSwitchEnabled = prefs[KEY_ANIM_QUICK_SWITCH] ?: true,
            animStyle = WindowAnimStyle.fromId(prefs[KEY_ANIM_STYLE]),
            animDurationMs = (prefs[KEY_ANIM_DURATION_MS] ?: 250).coerceIn(140, 450),
            animCornerRadiusDp = (prefs[KEY_ANIM_CORNER_RADIUS_DP] ?: 28).coerceIn(0, 48),
            autoAdaptStockLauncher = prefs[KEY_AUTO_ADAPT_STOCK] ?: true,
            edgeTouchPassthrough = prefs[KEY_EDGE_TOUCH_PASSTHROUGH] ?: true,
            tileBankingMode = prefs[KEY_TILE_BANKING_MODE] ?: false,
            reserveBottomCenter = prefs[KEY_RESERVE_BOTTOM_CENTER] ?: false
        )
    }

    suspend fun setEnabled(value: Boolean) = update { it[KEY_ENABLED] = value }
    suspend fun setBypassMode(mode: BypassMode) = update { it[KEY_BYPASS_MODE] = mode.id }
    suspend fun setNavHideStrategy(strategy: NavHideStrategy) = update { it[KEY_NAV_HIDE_STRATEGY] = strategy.id }
    suspend fun setTargetLauncher(pkg: String) = update { it[KEY_TARGET_LAUNCHER] = pkg }
    suspend fun setThemeMode(mode: AppThemeMode) = update { it[KEY_THEME_MODE] = mode.id }
    suspend fun setRedirectDelayMs(ms: Int) = update { it[KEY_REDIRECT_DELAY_MS] = ms.coerceIn(0, 500) }
    suspend fun setRedirectOnUnlock(value: Boolean) = update { it[KEY_REDIRECT_ON_UNLOCK] = value }
    suspend fun setSmartRecentsGuard(value: Boolean) = update { it[KEY_SMART_RECENTS_GUARD] = value }
    suspend fun setEdgeLeftBack(value: Boolean) = update { it[KEY_EDGE_LEFT_BACK] = value }
    suspend fun setEdgeRightBack(value: Boolean) = update { it[KEY_EDGE_RIGHT_BACK] = value }
    suspend fun setEdgeSideHoldRecents(value: Boolean) = update { it[KEY_EDGE_SIDE_HOLD_RECENTS] = value }
    suspend fun setReserveBottomCenter(value: Boolean) = update { it[KEY_RESERVE_BOTTOM_CENTER] = value }
    suspend fun setEdgeBottomNav(value: Boolean) = update { it[KEY_EDGE_BOTTOM_NAV] = value }
    suspend fun setEdgeQuickSwitch(value: Boolean) = update { it[KEY_EDGE_QUICK_SWITCH] = value }
    suspend fun setEdgeCornerAssistant(value: Boolean) = update { it[KEY_EDGE_CORNER_ASSISTANT] = value }
    suspend fun setCircleToSearchEnabled(value: Boolean) = update { it[KEY_CTS_ENABLED] = value }
    suspend fun setCircleToSearchBinding(binding: CircleToSearchBinding) = update { it[KEY_CTS_BINDING] = binding.id }
    suspend fun setEdgeLandscapeGuard(value: Boolean) = update { it[KEY_EDGE_LANDSCAPE_GUARD] = value }
    suspend fun setEdgeHaptics(value: Boolean) = update { it[KEY_EDGE_HAPTICS] = value }
    suspend fun setEdgeVisualPill(value: Boolean) = update { it[KEY_EDGE_VISUAL_PILL] = value }
    suspend fun setShowBottomPill(value: Boolean) = update { it[KEY_SHOW_BOTTOM_PILL] = value }
    suspend fun setShowTouchZonesDebug(value: Boolean) = update { it[KEY_SHOW_TOUCH_ZONES_DEBUG] = value }
    suspend fun setEdgeWidthDp(dp: Int) = update { it[KEY_EDGE_WIDTH_DP] = dp.coerceIn(12, 40) }
    suspend fun setSideBottomOffsetDp(dp: Int) = update { it[KEY_SIDE_BOTTOM_OFFSET_DP] = dp.coerceIn(0, 320) }
    suspend fun setBottomHeightDp(dp: Int) = update { it[KEY_BOTTOM_HEIGHT_DP] = dp.coerceIn(12, 36) }
    suspend fun setSwipeThresholdDp(dp: Int) = update { it[KEY_SWIPE_THRESHOLD_DP] = dp.coerceIn(24, 90) }
    suspend fun setNavGuardAutoRecover(value: Boolean) = update { it[KEY_NAV_GUARD_AUTO] = value }
    suspend fun setHideGestureLine(value: Boolean) = update { it[KEY_HIDE_GESTURE_LINE_V2] = value }
    suspend fun setKeyboardGapFixEnabled(value: Boolean) = update { it[KEY_KEYBOARD_GAP_FIX] = value }
    suspend fun setShellAnimationsEnabled(value: Boolean) = update { it[KEY_SHELL_ANIM_ENABLED] = value }
    suspend fun setAnimHomeCloseEnabled(value: Boolean) = update { it[KEY_ANIM_HOME_CLOSE] = value }
    suspend fun setAnimIconReturnEnabled(value: Boolean) = update { it[KEY_ANIM_ICON_RETURN] = value }
    suspend fun setAnimQuickSwitchEnabled(value: Boolean) = update { it[KEY_ANIM_QUICK_SWITCH] = value }
    suspend fun setAnimStyle(style: WindowAnimStyle) = update { it[KEY_ANIM_STYLE] = style.id }
    suspend fun setAnimDurationMs(ms: Int) = update { it[KEY_ANIM_DURATION_MS] = ms.coerceIn(140, 450) }
    suspend fun setAnimCornerRadiusDp(dp: Int) = update { it[KEY_ANIM_CORNER_RADIUS_DP] = dp.coerceIn(0, 48) }
    suspend fun setAutoAdaptStockLauncher(value: Boolean) = update { it[KEY_AUTO_ADAPT_STOCK] = value }
    suspend fun setEdgeTouchPassthrough(value: Boolean) = update { it[KEY_EDGE_TOUCH_PASSTHROUGH] = value }
    suspend fun setTileBankingMode(value: Boolean) = update { it[KEY_TILE_BANKING_MODE] = value }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.hyperFlowDataStore.edit(block)
    }

    companion object {
        private val KEY_ENABLED = booleanPreferencesKey("enabled")
        private val KEY_BYPASS_MODE = stringPreferencesKey("bypass_mode")
        private val KEY_NAV_HIDE_STRATEGY = stringPreferencesKey("nav_hide_strategy")
        private val KEY_TARGET_LAUNCHER = stringPreferencesKey("target_launcher")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_REDIRECT_DELAY_MS = intPreferencesKey("redirect_delay_ms")
        private val KEY_REDIRECT_ON_UNLOCK = booleanPreferencesKey("redirect_on_unlock")
        private val KEY_SMART_RECENTS_GUARD = booleanPreferencesKey("smart_recents_guard")
        private val KEY_EDGE_LEFT_BACK = booleanPreferencesKey("edge_left_back")
        private val KEY_EDGE_RIGHT_BACK = booleanPreferencesKey("edge_right_back")
        private val KEY_EDGE_SIDE_HOLD_RECENTS = booleanPreferencesKey("edge_side_hold_recents")
        private val KEY_EDGE_BOTTOM_NAV = booleanPreferencesKey("edge_bottom_nav")
        private val KEY_RESERVE_BOTTOM_CENTER = booleanPreferencesKey("reserve_bottom_center")
        private val KEY_EDGE_QUICK_SWITCH = booleanPreferencesKey("edge_quick_switch")
        private val KEY_EDGE_CORNER_ASSISTANT = booleanPreferencesKey("edge_corner_assistant")
        private val KEY_CTS_ENABLED = booleanPreferencesKey("cts_enabled")
        private val KEY_CTS_BINDING = stringPreferencesKey("cts_binding")
        private val KEY_EDGE_LANDSCAPE_GUARD = booleanPreferencesKey("edge_landscape_guard")
        private val KEY_EDGE_HAPTICS = booleanPreferencesKey("edge_haptics")
        private val KEY_EDGE_VISUAL_PILL = booleanPreferencesKey("edge_visual_pill")
        private val KEY_SHOW_BOTTOM_PILL = booleanPreferencesKey("show_bottom_pill")
        private val KEY_SHOW_TOUCH_ZONES_DEBUG = booleanPreferencesKey("show_touch_zones_debug")
        private val KEY_EDGE_WIDTH_DP = intPreferencesKey("edge_width_dp")
        private val KEY_SIDE_BOTTOM_OFFSET_DP = intPreferencesKey("side_bottom_offset_dp")
        private val KEY_BOTTOM_HEIGHT_DP = intPreferencesKey("bottom_height_dp")
        private val KEY_SWIPE_THRESHOLD_DP = intPreferencesKey("swipe_threshold_dp")
        private val KEY_NAV_GUARD_AUTO = booleanPreferencesKey("nav_guard_auto")
        private val KEY_HIDE_GESTURE_LINE_V2 = booleanPreferencesKey("hide_gesture_line_v2")
        private val KEY_KEYBOARD_GAP_FIX = booleanPreferencesKey("keyboard_gap_fix")
        private val KEY_SHELL_ANIM_ENABLED = booleanPreferencesKey("shell_anim_enabled")
        private val KEY_ANIM_HOME_CLOSE = booleanPreferencesKey("anim_home_close")
        private val KEY_ANIM_ICON_RETURN = booleanPreferencesKey("anim_icon_return")
        private val KEY_ANIM_QUICK_SWITCH = booleanPreferencesKey("anim_quick_switch")
        private val KEY_ANIM_STYLE = stringPreferencesKey("anim_style")
        private val KEY_ANIM_DURATION_MS = intPreferencesKey("anim_duration_ms")
        private val KEY_ANIM_CORNER_RADIUS_DP = intPreferencesKey("anim_corner_radius_dp")
        private val KEY_AUTO_ADAPT_STOCK = booleanPreferencesKey("auto_adapt_stock_launcher")
        private val KEY_EDGE_TOUCH_PASSTHROUGH = booleanPreferencesKey("edge_touch_passthrough")
        private val KEY_TILE_BANKING_MODE = booleanPreferencesKey("tile_banking_mode")
    }
}
