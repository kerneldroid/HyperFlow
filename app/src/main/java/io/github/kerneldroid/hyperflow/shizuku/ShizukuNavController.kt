package io.github.kerneldroid.hyperflow.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.github.kerneldroid.hyperflow.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

enum class ShizukuStatus {
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    AUTHORIZED
}

object ShizukuNavController {
    const val REQUEST_CODE_SHIZUKU = 9031
    private const val USER_SERVICE_PROTOCOL_VERSION = 1307

    private val bindMutex = Mutex()

    @Volatile
    private var shellService: INavShellService? = null

    @Volatile
    private var lastBoundArgs: Shizuku.UserServiceArgs? = null

    @Volatile
    private var pendingBind: CompletableDeferred<INavShellService?>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = if (service != null && service.pingBinder()) {
                INavShellService.Stub.asInterface(service)
            } else {
                null
            }
            shellService = binder
            pendingBind?.complete(binder)
            pendingBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
        }
    }

    fun getStatus(): ShizukuStatus {
        return try {
            if (!Shizuku.pingBinder()) return ShizukuStatus.NOT_RUNNING
            if (Shizuku.isPreV11()) return ShizukuStatus.NOT_RUNNING
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                ShizukuStatus.AUTHORIZED
            } else {
                ShizukuStatus.PERMISSION_REQUIRED
            }
        } catch (_: Throwable) {
            ShizukuStatus.NOT_RUNNING
        }
    }

    fun requestPermission(): Boolean {
        return try {
            if (!Shizuku.pingBinder() || Shizuku.isPreV11()) return false
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return true
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun getOrBindService(context: Context): INavShellService? {
        val current = shellService
        if (current != null && current.asBinder().pingBinder()) {
            return current
        }
        if (getStatus() != ShizukuStatus.AUTHORIZED) return null

        val deferred = bindMutex.withLock {
            val rechecked = shellService
            if (rechecked != null && rechecked.asBinder().pingBinder()) {
                return rechecked
            }
            val inFlight = pendingBind
            if (inFlight != null && inFlight.isActive) {
                inFlight
            } else {
                val created = CompletableDeferred<INavShellService?>()
                pendingBind = created
                val args = Shizuku.UserServiceArgs(
                    ComponentName(context.packageName, NavShellUserService::class.java.name)
                )
                    .tag("hyperflow_navshell")
                    .daemon(false)
                    .processNameSuffix("navshell")
                    .debuggable(BuildConfig.DEBUG)
                    .version(USER_SERVICE_PROTOCOL_VERSION)
                lastBoundArgs = args

                try {
                    Shizuku.bindUserService(args, connection)
                } catch (_: Throwable) {
                    pendingBind = null
                    created.complete(null)
                }
                created
            }
        }

        return try {
            withTimeoutOrNull(4000L) { deferred.await() }
        } finally {
            bindMutex.withLock {
                if (pendingBind === deferred) {
                    pendingBind = null
                }
            }
        }
    }

    fun terminateStaleService() {
        val current = shellService
        val args = lastBoundArgs
        shellService = null
        if (current != null) {
            runCatching { current.destroy() }
        }
        if (args != null) {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }

    suspend fun runShellCommand(context: Context, command: String): Result<String> {
        val service = getOrBindService(context)
            ?: return Result.failure(IllegalStateException("shell_unavailable"))
        return try {
            val output = service.runCommandWithOutput(command)
            Result.success(output)
        } catch (t: Throwable) {
            shellService = null
            Result.failure(t)
        }
    }

    suspend fun runShellExitCode(context: Context, command: String): Result<Int> {
        val service = getOrBindService(context)
            ?: return Result.failure(IllegalStateException("shell_unavailable"))
        return try {
            val code = service.runCommand(command)
            Result.success(code)
        } catch (t: Throwable) {
            shellService = null
            Result.failure(t)
        }
    }

    suspend fun supportsRemoteTransitions(context: Context): Boolean {
        val service = getOrBindService(context) ?: return false
        return try {
            val ok = service.supportsRemoteTransitions()
            if (!ok) {
                val reason = runCatching { service.lastRemoteTransitionError }.getOrDefault("")
                if (reason.isNotBlank()) {
                    io.github.kerneldroid.hyperflow.system.HyperFlowSafetyGuard
                        .recordRemoteTransitionFailure(context, reason)
                }
            }
            ok
        } catch (_: Throwable) {
            shellService = null
            false
        }
    }

    suspend fun getLastRemoteTransitionError(context: Context): String {
        val service = getOrBindService(context) ?: return ""
        return try {
            service.lastRemoteTransitionError.orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    suspend fun getVisibleRecentPackages(context: Context, maxCount: Int = 10): List<String> {
        val service = getOrBindService(context) ?: return emptyList()
        return try {
            service.getVisibleRecentPackages(maxCount).orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun stopLockTaskMode(context: Context): Boolean {
        val service = getOrBindService(context) ?: return false
        return try {
            service.stopLockTaskMode()
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun launchHomeWithTransition(
        context: Context,
        targetLauncherPackage: String,
        targetX: Float,
        targetY: Float,
        targetW: Float,
        targetH: Float,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        val service = getOrBindService(context) ?: return false
        return try {
            service.launchHomeWithTransition(
                targetLauncherPackage,
                targetX,
                targetY,
                targetW,
                targetH,
                durationMs,
                cornerRadiusPx,
                styleId
            )
        } catch (_: Throwable) {
            shellService = null
            false
        }
    }

    suspend fun launchPackageWithTransition(
        context: Context,
        packageName: String,
        slideDirection: Int,
        durationMs: Int,
        cornerRadiusPx: Float,
        styleId: Int
    ): Boolean {
        val service = getOrBindService(context) ?: return false
        return try {
            service.launchPackageWithTransition(
                packageName,
                slideDirection,
                durationMs,
                cornerRadiusPx,
                styleId
            )
        } catch (_: Throwable) {
            shellService = null
            false
        }
    }
}
