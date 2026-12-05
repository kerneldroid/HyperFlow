package io.github.kerneldroid.hyperflow.shizuku

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Intent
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
        return executeWithTimeout(command).exitCode
    }

    override fun runCommandWithOutput(command: String?): String {
        if (command.isNullOrBlank()) return ""
        val res = executeWithTimeout(command)
        return if (res.timedOut) "ERROR: timeout" else res.output
    }

    private data class ShellExecResult(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean
    )

    /**
     * Drains stdout/stderr on a daemon thread while enforcing waitFor() timeout on the caller
     * thread so a hanging child process can never deadlock a Shizuku Binder thread.
     */
    private fun executeWithTimeout(command: String): ShellExecResult {
        return try {
            val process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val outBuffer = StringBuilder()
            val readerThread = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        val buf = CharArray(1024)
                        var n = reader.read(buf)
                        while (n >= 0 && outBuffer.length < MAX_OUTPUT_CHARS) {
                            outBuffer.append(buf, 0, n)
                            n = reader.read(buf)
                        }
                    }
                }
            }, "HyperFlowShellDrain").apply {
                isDaemon = true
                start()
            }

            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(350L)
                return ShellExecResult(exitCode = -2, output = "", timedOut = true)
            }
            readerThread.join(500L)
            ShellExecResult(
                exitCode = process.exitValue(),
                output = outBuffer.toString().trim(),
                timedOut = false
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Shell command failed: $command", t)
            ShellExecResult(exitCode = -1, output = "ERROR: ${t.message}", timedOut = false)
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

    override fun getLastRemoteTransitionError(): String {
        return RemoteTransitionEngine.getLastFailureReason()
    }

    @SuppressLint("BlockedPrivateApi", "PrivateApi")
    override fun getVisibleRecentPackages(maxCount: Int): List<String> {
        val limit = maxCount.coerceIn(1, 20)
        return try {
            val atmClass = Class.forName("android.app.ActivityTaskManager")
            val atm = atmClass.getDeclaredMethod("getService").invoke(null) ?: return emptyList()
            val getRecent = atm.javaClass.methods.firstOrNull { m ->
                m.name == "getRecentTasks" && m.parameterTypes.size == 3
            } ?: return emptyList()
            val parceledList = getRecent.invoke(atm, limit, 0, 0) ?: return emptyList()
            val listMethod = parceledList.javaClass.methods.firstOrNull { it.name == "getList" }
                ?: return emptyList()
            @Suppress("UNCHECKED_CAST")
            val tasks = listMethod.invoke(parceledList) as? List<ActivityManager.RecentTaskInfo>
                ?: return emptyList()

            val result = ArrayList<String>(tasks.size)
            for (task in tasks) {
                val baseIntent = task.baseIntent
                if ((baseIntent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0) continue
                val pkg = baseIntent.component?.packageName ?: baseIntent.`package` ?: continue
                if (pkg.isNotBlank() && pkg !in result) {
                    result.add(pkg)
                }
            }
            result
        } catch (t: Throwable) {
            Log.w(TAG, "getVisibleRecentPackages unavailable: ${t.message}")
            emptyList()
        }
    }

    override fun stopLockTaskMode(): Boolean {
        return executeWithTimeout("am task lock stop").exitCode == 0
    }

    companion object {
        private const val TAG = "NavShellUserService"
        private const val COMMAND_TIMEOUT_SECONDS = 5L
        private const val MAX_OUTPUT_CHARS = 65_536
    }
}
