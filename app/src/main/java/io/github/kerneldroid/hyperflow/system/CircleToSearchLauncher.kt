package io.github.kerneldroid.hyperflow.system

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CircleToSearchTriggerMethod {
    VOICE_INTERACTION_SERVICE,
    HELPER_APP,
    CONTEXTUAL_SEARCH_BINDER,
    ASSIST_INTENT,
    UNAVAILABLE
}

/**
 * Clean-room Pixel-style Circle to Search launcher for Android 14-17 / HyperOS 3+.
 *
 * Primary path: direct AOSP IVoiceInteractionManagerService.showSessionFromSession(null, bundle, flags, tag)
 * with Omni entrypoint extras (`omni.entry_point = 1`, `invocation_time_ms`). This works without root
 * and without Shizuku when Google is set as the default digital assistant, and never sends KEYCODE_HOME.
 */
object CircleToSearchLauncher {

    private const val VOICE_INTERACTION_SERVICE_NAME = "voiceinteraction"

    // VoiceInteractionSession.SHOW_WITH_ASSIST (1) | SHOW_WITH_SCREENSHOT (2) | SHOW_SOURCE_ASSIST_GESTURE (4)
    private const val SHOW_FLAGS_OMNI = 7

    fun trigger(
        context: Context,
        scope: CoroutineScope,
        onResult: ((CircleToSearchTriggerMethod) -> Unit)? = null
    ) {
        scope.launch(Dispatchers.IO) {
            val method = triggerBlocking(context)
            if (onResult != null) {
                withContext(Dispatchers.Main) {
                    onResult(method)
                }
            }
        }
    }

    private suspend fun triggerBlocking(context: Context): CircleToSearchTriggerMethod {
        val status = HyperOsDiagnostics.readCircleToSearchStatus(context)

        // 1. Primary zero-root path via IVoiceInteractionManagerService.showSessionFromSession.
        if (status.googleAppInstalled && triggerViaVoiceInteractionService(context)) {
            return CircleToSearchTriggerMethod.VOICE_INTERACTION_SERVICE
        }

        // 2. Direct invocation of the MiCTS helper app if installed.
        if (status.mictsInstalled && launchMictsHelper(context)) {
            return CircleToSearchTriggerMethod.HELPER_APP
        }

        if (!status.googleAppInstalled) {
            return CircleToSearchTriggerMethod.UNAVAILABLE
        }

        // 3. Privileged shell fallback when ContextualSearchManager accepts the caller.
        if (ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
            val binderCall = ShizukuNavController.runShellCommand(
                context.applicationContext,
                "service call contextual_search 1 i32 2"
            )
            if (isCleanBinderParcel(binderCall.getOrNull())) {
                return CircleToSearchTriggerMethod.CONTEXTUAL_SEARCH_BINDER
            }
        }

        // 4. Standard Assist intent fallback (never sends KEYCODE_HOME).
        return if (launchAssistIntent(context)) {
            CircleToSearchTriggerMethod.ASSIST_INTENT
        } else {
            CircleToSearchTriggerMethod.UNAVAILABLE
        }
    }

    @SuppressLint("PrivateApi")
    private fun triggerViaVoiceInteractionService(context: Context): Boolean {
        return runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val getService = serviceManager.getMethod("getService", String::class.java)
            val binder = getService.invoke(null, VOICE_INTERACTION_SERVICE_NAME) as? IBinder
                ?: return false

            val stubClass = Class.forName("com.android.internal.app.IVoiceInteractionManagerService\$Stub")
            val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
            val service = asInterface.invoke(null, binder) ?: return false

            val args = Bundle().apply {
                putLong("invocation_time_ms", SystemClock.elapsedRealtime())
                putInt("omni.entry_point", 1)
                putInt("invocation_type", 1)
            }

            val attributionTag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.attributionTag
            } else {
                null
            }

            // Android 12+ signature: showSessionFromSession(IBinder, Bundle, int, String).
            val result4 = runCatching {
                val method = service.javaClass.getMethod(
                    "showSessionFromSession",
                    IBinder::class.java,
                    Bundle::class.java,
                    Int::class.javaPrimitiveType,
                    String::class.java
                )
                method.invoke(service, null, args, SHOW_FLAGS_OMNI, attributionTag) as? Boolean
            }.getOrNull()

            if (result4 == true) return true

            // Android 10-11 fallback signature: showSessionFromSession(IBinder, Bundle, int).
            val result3 = runCatching {
                val method = service.javaClass.getMethod(
                    "showSessionFromSession",
                    IBinder::class.java,
                    Bundle::class.java,
                    Int::class.javaPrimitiveType
                )
                method.invoke(service, null, args, SHOW_FLAGS_OMNI) as? Boolean
            }.getOrNull()

            result3 == true
        }.getOrDefault(false)
    }

    internal fun isCleanBinderParcel(output: String?): Boolean {
        if (output.isNullOrBlank()) return false
        val trimmed = output.trim()
        if (!trimmed.contains("Parcel(")) return false
        if (trimmed.contains("Error", ignoreCase = true) ||
            trimmed.contains("Exception", ignoreCase = true) ||
            trimmed.contains("Permission", ignoreCase = true) ||
            trimmed.contains("not found", ignoreCase = true) ||
            trimmed.contains("fffffff", ignoreCase = true)
        ) {
            return false
        }
        return trimmed.contains("Parcel(00000000")
    }

    private fun launchMictsHelper(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(
                HyperOsDiagnostics.MICTS_PACKAGE,
                "com.parallelc.micts.ui.activity.MainActivity"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            val fallback = context.packageManager
                .getLaunchIntentForPackage(HyperOsDiagnostics.MICTS_PACKAGE)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION) }
                ?: return false
            runCatching {
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    private fun launchAssistIntent(context: Context): Boolean {
        val assistIntent = Intent(Intent.ACTION_ASSIST).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("omni.entry_point", 1)
            putExtra("invocation_type", 1)
            putExtra("invocation_time_ms", SystemClock.elapsedRealtime())
        }
        if (runCatching { context.startActivity(assistIntent); true }.getOrDefault(false)) {
            return true
        }
        val voiceIntent = Intent(Intent.ACTION_VOICE_COMMAND).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(voiceIntent); true }.getOrDefault(false)
    }
}
