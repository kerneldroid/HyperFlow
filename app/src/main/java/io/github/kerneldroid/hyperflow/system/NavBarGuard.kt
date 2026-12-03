package io.github.kerneldroid.hyperflow.system

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class NavWriteResult {
    data object Success : NavWriteResult()
    data object NoPrivilege : NavWriteResult()
    data class Failed(val reason: String) : NavWriteResult()
}

object NavBarGuard {

    private const val KEY_FORCE_FSG = "force_fsg_nav_bar"
    private const val KEY_HIDE_GESTURE_LINE = "hide_gesture_line"
    private const val KEY_GESTURE_V3 = "use_gesture_version_three"
    private const val KEY_NAV_MODE = "navigation_mode"
    private const val KEY_NAV_MODE_RESTORE = "navigation_mode_restore"

    // AOSP gestural overlay supplies a 24dp navigation_bar_height inset with config_navBarInteractionMode=2.
    private const val OVERLAY_THREE_BUTTON = "com.android.internal.systemui.navbar.threebutton"
    private const val OVERLAY_GESTURAL = "com.android.internal.systemui.navbar.gestural"

    // HyperOS 3+ SystemUI overlays.
    private const val OVERLAY_HYPEROS_NAV_BAR = "com.android.systemui.navigation.bar.overlay"
    private const val OVERLAY_HYPEROS_GESTURE_LINE = "com.android.systemui.gesture.line.overlay"

    private val watchdogLock = Any()

    @Volatile
    private var observerRegistered = false

    @Volatile
    private var recoveryJob: Job? = null

    @Volatile
    private var lastFailureTimeMs = 0L

    @Volatile
    private var suppressWatchdogUntilMs = 0L

    @Volatile
    private var activeHidePill = false

    @Volatile
    private var activeStrategy = NavHideStrategy.AOSP_GESTURAL_INSET

    @Volatile
    private var activeScope: CoroutineScope? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var settingsObserver: ContentObserver? = null

    fun isAlreadyApplied(
        context: Context,
        strategy: NavHideStrategy,
        hideGestureLine: Boolean
    ): Boolean {
        val cr = context.contentResolver
        val fsg = runCatching { Settings.Global.getInt(cr, KEY_FORCE_FSG) }.getOrNull()
        val nav = runCatching { Settings.Secure.getInt(cr, KEY_NAV_MODE) }.getOrNull()
        val line = runCatching { Settings.Global.getInt(cr, KEY_HIDE_GESTURE_LINE) }.getOrNull()
        val expectedFsg = if (strategy == NavHideStrategy.AOSP_GESTURAL_INSET) 0 else 1
        val expectedLine = if (hideGestureLine) 1 else 0
        return fsg == expectedFsg && nav == 2 && (line == null || line == expectedLine)
    }

    suspend fun applyFullScreenGestures(
        context: Context,
        strategy: NavHideStrategy,
        hideGestureLine: Boolean,
        force: Boolean = false
    ): NavWriteResult {
        if (!force && isAlreadyApplied(context, strategy, hideGestureLine)) {
            return NavWriteResult.Success
        }

        val hideVal = if (hideGestureLine) 1 else 0
        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        val hasSecure = HyperOsDiagnostics.hasWriteSecureSettings(context)

        if (!hasShizuku && !hasSecure) {
            return NavWriteResult.NoPrivilege
        }

        val desiredFsg = if (strategy == NavHideStrategy.AOSP_GESTURAL_INSET) 0 else 1

        if (hasShizuku) {
            val cmd = buildString {
                append("settings put global $KEY_FORCE_FSG $desiredFsg; ")
                append("settings put global $KEY_GESTURE_V3 1; ")
                append("settings put global $KEY_HIDE_GESTURE_LINE $hideVal; ")
                append("settings put --user current secure $KEY_NAV_MODE 2; ")
                append("settings put --user 0 secure $KEY_NAV_MODE 2; ")
                append("settings put --user current secure $KEY_NAV_MODE_RESTORE 2; ")
                append("cmd overlay disable --user current $OVERLAY_THREE_BUTTON 2>/dev/null; ")
                append("cmd overlay disable --user current $OVERLAY_HYPEROS_NAV_BAR 2>/dev/null; ")
                if (strategy == NavHideStrategy.AOSP_GESTURAL_INSET) {
                    // Keep SystemUI NavigationBar alive in AOSP Gestural mode for 24dp bottom insets.
                    append("cmd overlay disable --user current $OVERLAY_HYPEROS_GESTURE_LINE 2>/dev/null; ")
                    append("cmd overlay enable --user current $OVERLAY_GESTURAL 2>/dev/null")
                } else {
                    if (hideGestureLine) {
                        append("cmd overlay disable --user current $OVERLAY_HYPEROS_GESTURE_LINE 2>/dev/null; ")
                        append("cmd overlay enable --user current $OVERLAY_GESTURAL 2>/dev/null")
                    } else {
                        append("cmd overlay enable --user current $OVERLAY_GESTURAL 2>/dev/null; ")
                        append("cmd overlay enable --user current $OVERLAY_HYPEROS_GESTURE_LINE 2>/dev/null")
                    }
                }
            }
            val result = ShizukuNavController.runShellCommand(context, cmd)
            if (result.isSuccess) {
                val readNav = runCatching {
                    Settings.Secure.getInt(context.contentResolver, KEY_NAV_MODE)
                }.getOrNull()
                return if (readNav == 2 || readNav == null) {
                    NavWriteResult.Success
                } else {
                    NavWriteResult.Failed("navigation_mode=$readNav")
                }
            }
            if (!hasSecure) {
                return NavWriteResult.Failed(result.exceptionOrNull()?.message ?: "shell_failed")
            }
        }

        // Fallback when only WRITE_SECURE_SETTINGS is available (cannot toggle SystemUI overlays).
        val fallbackFsg = if (strategy == NavHideStrategy.AOSP_GESTURAL_INSET) 1 else desiredFsg
        return writeViaContentResolver(context, forceFsg = fallbackFsg, navMode = 2, hideLine = hideVal)
    }

    suspend fun restoreThreeButtonBar(context: Context): NavWriteResult {
        // Suppress watchdog recovery briefly so explicit user restoration is not undone.
        suppressWatchdogUntilMs = System.currentTimeMillis() + 3_500L
        recoveryJob?.cancel()

        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        val hasSecure = HyperOsDiagnostics.hasWriteSecureSettings(context)

        if (!hasShizuku && !hasSecure) {
            return NavWriteResult.NoPrivilege
        }

        if (hasShizuku) {
            val cmd = buildString {
                append("settings put global $KEY_FORCE_FSG 0; ")
                append("settings put --user current secure $KEY_NAV_MODE 0; ")
                append("settings put --user 0 secure $KEY_NAV_MODE 0; ")
                append("settings put --user current secure $KEY_NAV_MODE_RESTORE 0; ")
                append("cmd overlay disable --user current $OVERLAY_GESTURAL 2>/dev/null; ")
                append("cmd overlay disable --user current $OVERLAY_HYPEROS_GESTURE_LINE 2>/dev/null; ")
                append("cmd overlay enable --user current $OVERLAY_HYPEROS_NAV_BAR 2>/dev/null; ")
                append("cmd overlay enable --user current $OVERLAY_THREE_BUTTON 2>/dev/null")
            }
            val result = ShizukuNavController.runShellCommand(context, cmd)
            if (result.isSuccess) {
                return NavWriteResult.Success
            }
            if (!hasSecure) {
                return NavWriteResult.Failed(result.exceptionOrNull()?.message ?: "shell_failed")
            }
        }

        return writeViaContentResolver(context, forceFsg = 0, navMode = 0, hideLine = null)
    }

    suspend fun setKeyboardGapFix(context: Context, enabled: Boolean): NavWriteResult {
        if (ShizukuNavController.getStatus() != ShizukuStatus.AUTHORIZED) {
            return NavWriteResult.NoPrivilege
        }
        val cmd = if (enabled) {
            "pm disable-user --user 0 $OVERLAY_HYPEROS_GESTURE_LINE"
        } else {
            "pm enable $OVERLAY_HYPEROS_GESTURE_LINE"
        }
        val res = ShizukuNavController.runShellExitCode(context, cmd)
        val exitCode = res.getOrNull()
        return if (res.isSuccess && exitCode == 0) {
            NavWriteResult.Success
        } else {
            val reason = res.exceptionOrNull()?.message ?: "exit=$exitCode"
            NavWriteResult.Failed(reason)
        }
    }

    private fun writeViaContentResolver(
        context: Context,
        forceFsg: Int,
        navMode: Int,
        hideLine: Int?
    ): NavWriteResult {
        return try {
            val cr = context.contentResolver
            Settings.Global.putInt(cr, KEY_FORCE_FSG, forceFsg)
            Settings.Global.putInt(cr, KEY_GESTURE_V3, 1)
            Settings.Secure.putInt(cr, KEY_NAV_MODE, navMode)
            Settings.Secure.putInt(cr, KEY_NAV_MODE_RESTORE, navMode)
            if (hideLine != null) {
                Settings.Global.putInt(cr, KEY_HIDE_GESTURE_LINE, hideLine)
            }
            val verify = runCatching { Settings.Secure.getInt(cr, KEY_NAV_MODE) }.getOrNull()
            if (verify != null && verify != navMode) {
                NavWriteResult.Failed("navigation_mode=$verify")
            } else {
                NavWriteResult.Success
            }
        } catch (t: Throwable) {
            NavWriteResult.Failed(t.javaClass.simpleName)
        }
    }

    fun startWatchdogGuard(
        context: Context,
        scope: CoroutineScope,
        strategy: NavHideStrategy,
        hideGestureLine: Boolean
    ) {
        synchronized(watchdogLock) {
            activeStrategy = strategy
            activeHidePill = hideGestureLine
            if (observerRegistered && activeScope === scope) return
            if (observerRegistered) {
                stopWatchdogGuardLocked(context)
            }

            val appContext = context.applicationContext
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    val now = System.currentTimeMillis()
                    if (now < suppressWatchdogUntilMs) return
                    if (now - lastFailureTimeMs < 5_000L) return

                    val cr = appContext.contentResolver
                    val currentFsg = runCatching { Settings.Global.getInt(cr, KEY_FORCE_FSG) }.getOrDefault(1)
                    val currentNav = runCatching { Settings.Secure.getInt(cr, KEY_NAV_MODE) }.getOrDefault(2)

                    val needsRecovery = when (activeStrategy) {
                        NavHideStrategy.AOSP_GESTURAL_INSET -> currentNav == 0
                        NavHideStrategy.HYPEROS_FSG_ZERO_INSET -> currentFsg == 0 || currentNav == 0
                    }

                    if (needsRecovery) {
                        recoveryJob?.cancel()
                        recoveryJob = scope.launch(Dispatchers.IO) {
                            repeat(3) { attempt ->
                                if (attempt > 0) delay(110L)
                                if (System.currentTimeMillis() < suppressWatchdogUntilMs) return@launch
                                val res = applyFullScreenGestures(
                                    appContext,
                                    activeStrategy,
                                    activeHidePill,
                                    force = true
                                )
                                if (res !is NavWriteResult.Success) {
                                    lastFailureTimeMs = System.currentTimeMillis()
                                    return@launch
                                }
                                if (isAlreadyApplied(appContext, activeStrategy, activeHidePill)) {
                                    return@launch
                                }
                            }
                        }
                    }
                }
            }

            val cr = appContext.contentResolver
            runCatching {
                cr.registerContentObserver(Settings.Global.getUriFor(KEY_FORCE_FSG), false, observer)
                cr.registerContentObserver(Settings.Global.getUriFor(KEY_GESTURE_V3), false, observer)
                cr.registerContentObserver(Settings.Secure.getUriFor(KEY_NAV_MODE), false, observer)
                settingsObserver = observer
                activeScope = scope
                observerRegistered = true
            }
        }
    }

    fun stopWatchdogGuard(context: Context) {
        synchronized(watchdogLock) {
            stopWatchdogGuardLocked(context)
        }
    }

    private fun stopWatchdogGuardLocked(context: Context) {
        recoveryJob?.cancel()
        recoveryJob = null
        val obs = settingsObserver
        if (observerRegistered && obs != null) {
            runCatching { context.applicationContext.contentResolver.unregisterContentObserver(obs) }
        }
        settingsObserver = null
        activeScope = null
        observerRegistered = false
    }
}
