package io.github.kerneldroid.hyperflow.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Invokes the device's default digital assistant (e.g., Gemini or Google Assistant) for the
 * Pixel-style bottom-corner diagonal swipe gesture, distinct from Circle to Search hold.
 */
object DefaultAssistantLauncher {

    private const val VOICE_INTERACTION_SERVICE_NAME = "voiceinteraction"

    // VoiceInteractionSession.SHOW_WITH_ASSIST (1) | SHOW_WITH_SCREENSHOT (2) | SHOW_SOURCE_ASSIST_GESTURE (4)
    private const val SHOW_FLAGS_ASSIST_GESTURE = 7

    fun trigger(context: Context, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            if (triggerViaVoiceInteractionService(context)) return@launch
            launchAssistIntent(context)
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

            // Deliberately omit omni.entry_point so the default digital assistant (e.g. Gemini)
            // opens in standard assistant overlay mode rather than Circle to Search.
            val args = Bundle().apply {
                putLong("invocation_time_ms", SystemClock.elapsedRealtime())
                putInt("invocation_type", 1)
            }

            val attributionTag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.attributionTag
            } else {
                null
            }

            val result4 = runCatching {
                val method = service.javaClass.getMethod(
                    "showSessionFromSession",
                    IBinder::class.java,
                    Bundle::class.java,
                    Int::class.javaPrimitiveType,
                    String::class.java
                )
                method.invoke(service, null, args, SHOW_FLAGS_ASSIST_GESTURE, attributionTag) as? Boolean
            }.getOrNull()

            if (result4 == true) return true

            val result3 = runCatching {
                val method = service.javaClass.getMethod(
                    "showSessionFromSession",
                    IBinder::class.java,
                    Bundle::class.java,
                    Int::class.javaPrimitiveType
                )
                method.invoke(service, null, args, SHOW_FLAGS_ASSIST_GESTURE) as? Boolean
            }.getOrNull()

            result3 == true
        }.getOrDefault(false)
    }

    private fun launchAssistIntent(context: Context): Boolean {
        val assistIntent = Intent(Intent.ACTION_ASSIST).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
