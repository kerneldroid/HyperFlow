package io.github.kerneldroid.hyperflow.system

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * Pure, unit-testable crash-loop circuit breaker using monotonic elapsedRealtime timestamps.
 * Trips Safe Mode when [maxCrashesInWindow] fatal crashes occur within [windowMs].
 */
class CrashCircuitBreaker(
    private val maxCrashesInWindow: Int = 3,
    private val windowMs: Long = 120_000L
) {
    data class Decision(
        val updatedTimestamps: List<Long>,
        val shouldTripSafeMode: Boolean
    )

    fun recordCrash(existingTimestamps: List<Long>, nowElapsedMs: Long): Decision {
        val cutoff = nowElapsedMs - windowMs
        // Reject entries from a prior boot (ts > nowElapsedMs) or older than windowMs.
        val recent = existingTimestamps.filter { it in cutoff..nowElapsedMs } + nowElapsedMs
        val bounded = if (recent.size > maxCrashesInWindow) {
            recent.takeLast(maxCrashesInWindow)
        } else {
            recent
        }
        return Decision(
            updatedTimestamps = bounded,
            shouldTripSafeMode = bounded.size >= maxCrashesInWindow
        )
    }
}

data class SafetyStatusSnapshot(
    val safeModeTripped: Boolean = false,
    val lastErrorSummary: String = "",
    val lastErrorTimestampMs: Long = 0L,
    val remoteTransitionBlockedReason: String = "",
    val recentCrashCount: Int = 0
)

/**
 * Process-level safety & control layer:
 * - Chains Thread.UncaughtExceptionHandler with raw File + fd.sync() persistence (zero
 *   SharedPreferences lock deadlock risk) and monotonic elapsedRealtime circuit breaker.
 * - Synchronously restores real system navigation via WRITE_SECURE_SETTINGS before process death
 *   when Safe Mode trips so users are never left without navigation.
 * - Isolates incompatible hidden-API features on future Android / HyperOS upgrades.
 */
object HyperFlowSafetyGuard {
    private const val TAG = "HyperFlowSafetyGuard"
    private const val PREFS_NAME = "hyperflow_safety_guard"
    private const val KEY_LAST_ERROR = "last_error_summary"
    private const val KEY_LAST_ERROR_TIME = "last_error_time_ms"
    private const val KEY_REMOTE_BLOCKED_REASON = "remote_blocked_reason"

    private const val CRASH_WINDOW_FILE = "hyperflow_crash_window.bin"
    private const val SAFE_MODE_FLAG_FILE = "hyperflow_safe_mode.flag"
    private const val MAX_CRASHES = 3
    private const val WINDOW_MS = 120_000L

    private val circuitBreaker = CrashCircuitBreaker(MAX_CRASHES, WINDOW_MS)
    private val handlingCrash = AtomicBoolean(false)

    @Volatile
    private var installed = false

    @Volatile
    private var cachedCrashFile: File? = null

    @Volatile
    private var cachedSafeModeFile: File? = null

    @Volatile
    private var cachedResolver: ContentResolver? = null

    @Volatile
    private var emergencyDetachCallback: (() -> Unit)? = null

    fun registerEmergencyDetach(callback: (() -> Unit)?) {
        emergencyDetachCallback = callback
    }

    fun installUncaughtHandler(appContext: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val ctx = appContext.applicationContext
            val dir = ctx.noBackupFilesDir ?: ctx.filesDir
            cachedCrashFile = File(dir, CRASH_WINDOW_FILE)
            cachedSafeModeFile = File(dir, SAFE_MODE_FLAG_FILE)
            cachedResolver = ctx.contentResolver

            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (handlingCrash.compareAndSet(false, true)) {
                    try {
                        handleFatalCrashSync(ctx, thread, throwable)
                    } catch (_: Throwable) {
                        // Never mask the original crash or block KillApplicationHandler.
                    }
                }
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun handleFatalCrashSync(context: Context, thread: Thread, throwable: Throwable) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val summary = "${throwable.javaClass.simpleName} on ${thread.name}: ${throwable.message.orEmpty()}"
            .take(240)
        Log.e(TAG, "Fatal crash intercepted by SafetyGuard: $summary", throwable)

        // Detach overlays immediately before process death.
        runCatching { emergencyDetachCallback?.invoke() }

        val crashFile = cachedCrashFile ?: File(context.noBackupFilesDir ?: context.filesDir, CRASH_WINDOW_FILE)
        val safeFlag = cachedSafeModeFile ?: File(context.noBackupFilesDir ?: context.filesDir, SAFE_MODE_FLAG_FILE)

        val existing = readCrashTimestampsSync(crashFile)
        val decision = circuitBreaker.recordCrash(existing, nowElapsed)
        writeCrashTimestampsSync(crashFile, decision.updatedTimestamps)

        if (decision.shouldTripSafeMode) {
            writeSafeModeFlagSync(safeFlag)
            restoreSystemNavigationSync(context)
        }

        // Best-effort diagnostic metadata for UI (never blocks rollback).
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_ERROR, summary)
                .putLong(KEY_LAST_ERROR_TIME, System.currentTimeMillis())
                .apply()
        }
    }

    /**
     * Synchronously restores usable system navigation via WRITE_SECURE_SETTINGS (safe inside
     * UncaughtExceptionHandler and onDestroy without coroutines or shell forks).
     */
    fun restoreSystemNavigationSync(context: Context): Boolean {
        if (!HyperOsDiagnostics.hasWriteSecureSettings(context)) return false
        return try {
            val cr = cachedResolver ?: context.contentResolver
            val homeState = StockHomeFilter.detectDefaultHomeState(context)
            if (homeState == HomeLauncherState.STOCK_OEM) {
                Settings.Global.putInt(cr, "force_fsg_nav_bar", 1)
                Settings.Global.putInt(cr, "hide_gesture_line", 0)
                Settings.Secure.putInt(cr, "navigation_mode", 2)
            } else {
                Settings.Global.putInt(cr, "force_fsg_nav_bar", 0)
                Settings.Global.putInt(cr, "hide_gesture_line", 0)
                Settings.Secure.putInt(cr, "navigation_mode", 0)
            }
            Log.w(TAG, "Emergency system navigation rollback completed (homeState=$homeState)")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Emergency system navigation rollback failed", t)
            false
        }
    }

    fun recordRemoteTransitionFailure(context: Context, reason: String) {
        val clean = "API ${Build.VERSION.SDK_INT}: ${reason.take(180)}"
        Log.e(TAG, "RemoteTransition compatibility guard triggered: $clean")
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_REMOTE_BLOCKED_REASON, clean)
                .putString(KEY_LAST_ERROR, clean)
                .putLong(KEY_LAST_ERROR_TIME, System.currentTimeMillis())
                .apply()
        }
    }

    fun isSafeModeTripped(context: Context): Boolean {
        val flag = cachedSafeModeFile
            ?: File(context.applicationContext.noBackupFilesDir ?: context.applicationContext.filesDir, SAFE_MODE_FLAG_FILE)
        return runCatching { flag.exists() }.getOrDefault(false)
    }

    fun readSnapshot(context: Context): SafetyStatusSnapshot {
        return runCatching {
            val appCtx = context.applicationContext
            val dir = appCtx.noBackupFilesDir ?: appCtx.filesDir
            val crashFile = cachedCrashFile ?: File(dir, CRASH_WINDOW_FILE)
            val safeFlag = cachedSafeModeFile ?: File(dir, SAFE_MODE_FLAG_FILE)
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val nowElapsed = SystemClock.elapsedRealtime()
            val recentCount = readCrashTimestampsSync(crashFile).count {
                it in (nowElapsed - WINDOW_MS)..nowElapsed
            }
            SafetyStatusSnapshot(
                safeModeTripped = safeFlag.exists(),
                lastErrorSummary = prefs.getString(KEY_LAST_ERROR, "").orEmpty(),
                lastErrorTimestampMs = max(0L, prefs.getLong(KEY_LAST_ERROR_TIME, 0L)),
                remoteTransitionBlockedReason = prefs.getString(KEY_REMOTE_BLOCKED_REASON, "").orEmpty(),
                recentCrashCount = recentCount
            )
        }.getOrDefault(SafetyStatusSnapshot())
    }

    fun clearSafeMode(context: Context) {
        runCatching {
            val appCtx = context.applicationContext
            val dir = appCtx.noBackupFilesDir ?: appCtx.filesDir
            (cachedSafeModeFile ?: File(dir, SAFE_MODE_FLAG_FILE)).delete()
            (cachedCrashFile ?: File(dir, CRASH_WINDOW_FILE)).delete()
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_REMOTE_BLOCKED_REASON)
                .apply()
        }
    }

    private fun readCrashTimestampsSync(file: File): List<Long> {
        if (!file.exists() || file.length() <= 0L || file.length() > (MAX_CRASHES + 4) * 8L) {
            return emptyList()
        }
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val count = (raf.length() / 8L).toInt()
                List(count) { raf.readLong() }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeCrashTimestampsSync(file: File, timestamps: List<Long>) {
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                raf.setLength(0L)
                for (ts in timestamps) raf.writeLong(ts)
                raf.fd.sync()
            }
        }
    }

    private fun writeSafeModeFlagSync(file: File) {
        runCatching {
            FileOutputStream(file).use { fos ->
                fos.write(1)
                fos.fd.sync()
            }
        }
    }
}
