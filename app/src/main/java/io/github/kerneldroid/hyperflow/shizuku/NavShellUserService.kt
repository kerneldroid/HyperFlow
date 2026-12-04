package io.github.kerneldroid.hyperflow.shizuku

import android.os.Build
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class NavShellUserService : INavShellService.Stub() {

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun runCommand(command: String?): Int {
        if (command.isNullOrBlank()) return -1
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            // Drain stdout/stderr before waiting to avoid pipe-buffer deadlocks.
            BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return -2
            }
            process.exitValue()
        } catch (t: Throwable) {
            Log.e(TAG, "Shell command failed: $command", t)
            -1
        }
    }

    override fun runCommandWithOutput(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val out = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText() }
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return "ERROR: timeout"
            }
            out.trim()
        } catch (t: Throwable) {
            Log.e(TAG, "Shell command failed: $command", t)
            "ERROR: ${t.message}"
        }
    }

    override fun supportsRemoteTransitions(): Boolean {
        return RemoteTransitionEngine.isSupported()
    }

    override fun launchHomeWithTransition(
        targetLauncherPackage: String?,
        targetX: Float,
        targetY: Float,
        targetW: Float,
        targetH: Float,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        return RemoteTransitionEngine.launchHomeWithTransition(
            targetLauncherPackage = targetLauncherPackage,
            targetX = targetX,
            targetY = targetY,
            targetW = targetW,
            targetH = targetH,
            durationMs = durationMs,
            cornerRadiusPx = cornerRadiusPx,
            styleId = styleId
        )
    }

    override fun launchPackageWithTransition(
        packageName: String?,
        slideDirection: Int,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        return RemoteTransitionEngine.launchPackageWithTransition(
            packageName = packageName,
            slideDirection = slideDirection,
            durationMs = durationMs,
            cornerRadiusPx = cornerRadiusPx,
            styleId = styleId
        )
    }

    companion object {
        private const val TAG = "NavShellUserService"
        private const val COMMAND_TIMEOUT_SECONDS = 5L
    }
}
