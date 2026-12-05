package io.github.kerneldroid.hyperflow.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import io.github.kerneldroid.hyperflow.data.NavHideStrategy
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

    private const val ACTION_PREFERRED_ACTIVITY_CHANGED =
        "android.intent.action.ACTION_PREFERRED_ACTIVITY_CHANGED"

    private val RECOVERY_BACKOFF_MS = longArrayOf(0L, 150L, 350L, 700L, 1200L)

    private val writeMutex = Mutex()
    private val watchdogLock = Any()

    @Volatile
    private var observerRegistered = false

    @Volatile
    private var recoveryJob: Job? = null

    @Volatile
    private var lastFailureUptimeMs = 0L

    @Volatile
    private var suppressWatchdogUntilUptimeMs = 0L

    @Volatile
    private var activeHidePill = false

    @Volatile
    private var activeStrategy = NavHideStrategy.AOSP_GESTURAL_INSET

    @Volatile
    private var activeScope: CoroutineScope? = null

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var settingsObserver: ContentObserver? = null

    @Volatile
    private var preferredHomeReceiver: BroadcastReceiver? = null

    /**
     * Pure helper: without Shizuku overlay control, AOSP_GESTURAL_INSET falls back to
     * force_fsg_nav_bar=1 so both apply() and isAlreadyApplied() stay consistent.
     */
    internal fun expectedForceFsgValue(strategy: NavHideStrategy, hasShizuku: Boolean): Int {
        return when {
            strategy == NavHideStrategy.HYPEROS_FSG_ZERO_INSET -> 1
            hasShizuku -> 0
            else -> 1
        }
    }

    fun isAlreadyApplied(
        context: Context,
        strategy: NavHideStrategy,
        hideGestureLine: Boolean
    ): Boolean {
        val cr = context.contentResolver
        val fsg = runCatching { Settings.Global.getInt(cr, KEY_FORCE_FSG) }.getOrNull()
        val nav = runCatching { Settings.Secure.getInt(cr, KEY_NAV_MODE) }.getOrNull()
        val line = runCatching { Settings.Global.getInt(cr, KEY_HIDE_GESTURE_LINE) }.getOrNull()
        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        val expectedFsg = expectedForceFsgValue(strategy, hasShizuku)
        val expectedLine = if (hideGestureLine) 1 else 0
        return fsg == expectedFsg && nav == 2 && (line == null || line == expectedLine)
    }

    suspend fun applyFullScreenGestures(
        context: Context,
        strategy: NavHideStrategy,
        hideGestureLine: Boolean,
        force: Boolean = false
    ): NavWriteResult = writeMutex.withLock {
        if (!force && isAlreadyApplied(context, strategy, hideGestureLine)) {
            return@withLock NavWriteResult.Success
        }

        val hideVal = if (hideGestureLine) 1 else 0
        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        val hasSecure = HyperOsDiagnostics.hasWriteSecureSettings(context)

        if (!hasShizuku && !hasSecure) {
            return@withLock NavWriteResult.NoPrivilege
        }

        val desiredFsg = expectedForceFsgValue(strategy, hasShizuku)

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
                return@withLock if (readNav == 2 || readNav == null) {
                    NavWriteResult.Success
                } else {
                    NavWriteResult.Failed("navigation_mode=$readNav")
                }
            }
            if (!hasSecure) {
                return@withLock NavWriteResult.Failed(result.exceptionOrNull()?.message ?: "shell_failed")
            }
        }

        // Fallback when only WRITE_SECURE_SETTINGS is available (cannot toggle SystemUI overlays).
        val fallbackFsg = expectedForceFsgValue(strategy, hasShizuku = false)
        writeViaContentResolver(context, forceFsg = fallbackFsg, navMode = 2, hideLine = hideVal)
    }

    suspend fun restoreThreeButtonBar(context: Context): NavWriteResult = writeMutex.withLock {
        suppressWatchdogUntilUptimeMs = SystemClock.uptimeMillis() + 3_500L
        recoveryJob?.cancel()

        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        val hasSecure = HyperOsDiagnostics.hasWriteSecureSettings(context)

        if (!hasShizuku && !hasSecure) {
            return@withLock NavWriteResult.NoPrivilege
        }

        if (hasShizuku) {
            val cmd = buildString {
                append("settings put global $KEY_FORCE_FSG 0; ")
                append("settings put global $KEY_HIDE_GESTURE_LINE 0; ")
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
                return@withLock NavWriteResult.Success
            }
            if (!hasSecure) {
                return@withLock NavWriteResult.Failed(result.exceptionOrNull()?.message ?: "shell_failed")
            }
        }

        writeViaContentResolver(context, forceFsg = 0, navMode = 0, hideLine = 0)
    }

    suspend fun setKeyboardGapFix(context: Context, enabled: Boolean): NavWriteResult = writeMutex.withLock {
        if (ShizukuNavController.getStatus() != ShizukuStatus.AUTHORIZED) {
            return@withLock NavWriteResult.NoPrivilege
        }
        val cmd = if (enabled) {
            "pm disable-user --user 0 $OVERLAY_HYPEROS_GESTURE_LINE"
        } else {
            "pm enable $OVERLAY_HYPEROS_GESTURE_LINE"
        }
        val res = ShizukuNavController.runShellExitCode(context, cmd)
        val exitCode = res.getOrNull()
        if (res.isSuccess && exitCode == 0) {
            NavWriteResult.Success
        } else {
            val reason = res.exceptionOrNull()?.message ?: "exit=$exitCode"
            NavWriteResult.Failed(reason)
        }
    }

    /**
     * Clean uninstall preparation: reverts all HyperFlow system modifications (3-button bar,
     * gesture-line overlay package re-enable, hide_gesture_line=0, and animation scales -> 1.0x).
     */
    suspend fun cleanUninstallReset(
        context: Context,
        resetAnimationScales: Boolean = true
    ): NavWriteResult {
        suppressWatchdogUntilUptimeMs = SystemClock.uptimeMillis() + 10_000L
        stopWatchdogGuard(context)

        val hasShizuku = ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED
        if (hasShizuku) {
            // Re-enable gesture line overlay in case keyboardGapFix disabled it.
            ShizukuNavController.runShellExitCode(context, "pm enable $OVERLAY_HYPEROS_GESTURE_LINE")
        }
        if (resetAnimationScales) {
            AnimationScaleController.writeScale(context, AnimationScaleController.KEY_WINDOW, 1.0f)
            AnimationScaleController.writeScale(context, AnimationScaleController.KEY_TRANSITION, 1.0f)
            AnimationScaleController.writeScale(context, AnimationScaleController.KEY_ANIMATOR, 1.0f)
        }
        return restoreThreeButtonBar(context)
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

    private fun triggerRecoverySweep(appContext: Context, scope: CoroutineScope) {
        val now = SystemClock.uptimeMillis()
        if (now < suppressWatchdogUntilUptimeMs) return
        if (now - lastFailureUptimeMs < 5_000L) return

        recoveryJob?.cancel()
        recoveryJob = scope.launch(Dispatchers.IO) {
            for (delayMs in RECOVERY_BACKOFF_MS) {
                if (delayMs > 0L) delay(delayMs)
                if (SystemClock.uptimeMillis() < suppressWatchdogUntilUptimeMs) return@launch
                val res = applyFullScreenGestures(
                    appContext,
                    activeStrategy,
                    activeHidePill,
                    force = true
                )
                if (res !is NavWriteResult.Success) {
                    lastFailureUptimeMs = SystemClock.uptimeMillis()
                    return@launch
                }
                if (isAlreadyApplied(appContext, activeStrategy, activeHidePill)) {
                    return@launch
                }
            }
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
                    val now = SystemClock.uptimeMillis()
                    if (now < suppressWatchdogUntilUptimeMs) return
                    if (now - lastFailureUptimeMs < 5_000L) return

                    val cr = appContext.contentResolver
                    val currentFsg = runCatching { Settings.Global.getInt(cr, KEY_FORCE_FSG) }.getOrDefault(1)
                    val currentNav = runCatching { Settings.Secure.getInt(cr, KEY_NAV_MODE) }.getOrDefault(2)

                    val needsRecovery = when (activeStrategy) {
                        NavHideStrategy.AOSP_GESTURAL_INSET -> currentNav == 0
                        NavHideStrategy.HYPEROS_FSG_ZERO_INSET -> currentFsg == 0 || currentNav == 0
                    }

                    if (needsRecovery) {
                        triggerRecoverySweep(appContext, scope)
                    }
                }
            }

            val homeReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    // HyperOS PhoneStateMonitorController resets force_fsg_nav_bar on default Home changes.
                    triggerRecoverySweep(appContext, scope)
                }
            }

            val cr = appContext.contentResolver
            runCatching {
                cr.registerContentObserver(Settings.Global.getUriFor(KEY_FORCE_FSG), false, observer)
                cr.registerContentObserver(Settings.Global.getUriFor(KEY_GESTURE_V3), false, observer)
                cr.registerContentObserver(Settings.Secure.getUriFor(KEY_NAV_MODE), false, observer)
                settingsObserver = observer

                val filter = IntentFilter(ACTION_PREFERRED_ACTIVITY_CHANGED)
                ContextCompat.registerReceiver(
                    appContext,
                    homeReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                preferredHomeReceiver = homeReceiver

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
        val rec = preferredHomeReceiver
        if (rec != null) {
            runCatching { context.applicationContext.unregisterReceiver(rec) }
        }
        settingsObserver = null
        preferredHomeReceiver = null
        activeScope = null
        observerRegistered = false
    }
}
