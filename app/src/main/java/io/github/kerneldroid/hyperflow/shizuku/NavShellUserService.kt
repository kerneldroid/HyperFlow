package io.github.kerneldroid.hyperflow.shizuku

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

class NavShellUserService : INavShellService.Stub() {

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

    companion object {
        private const val TAG = "NavShellUserService"
        private const val COMMAND_TIMEOUT_SECONDS = 5L
    }
}
