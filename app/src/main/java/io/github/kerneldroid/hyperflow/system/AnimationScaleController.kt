package io.github.kerneldroid.hyperflow.system

import android.content.Context
import android.provider.Settings
import io.github.kerneldroid.hyperflow.shizuku.ShizukuNavController
import io.github.kerneldroid.hyperflow.shizuku.ShizukuStatus

data class SystemAnimScales(
    val windowScale: Float = 1.0f,
    val transitionScale: Float = 1.0f,
    val animatorScale: Float = 1.0f
)

object AnimationScaleController {
    const val KEY_WINDOW = Settings.Global.WINDOW_ANIMATION_SCALE
    const val KEY_TRANSITION = Settings.Global.TRANSITION_ANIMATION_SCALE
    const val KEY_ANIMATOR = Settings.Global.ANIMATOR_DURATION_SCALE

    val PRESET_VALUES = listOf(0.0f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f)

    fun readScales(context: Context): SystemAnimScales {
        val resolver = context.contentResolver
        return SystemAnimScales(
            windowScale = runCatching { Settings.Global.getFloat(resolver, KEY_WINDOW, 1.0f) }.getOrDefault(1.0f),
            transitionScale = runCatching { Settings.Global.getFloat(resolver, KEY_TRANSITION, 1.0f) }.getOrDefault(1.0f),
            animatorScale = runCatching { Settings.Global.getFloat(resolver, KEY_ANIMATOR, 1.0f) }.getOrDefault(1.0f)
        )
    }

    suspend fun writeScale(context: Context, key: String, value: Float): NavWriteResult {
        val clamped = value.coerceIn(0f, 2.5f)
        if (HyperOsDiagnostics.hasWriteSecureSettings(context)) {
            val ok = runCatching {
                Settings.Global.putFloat(context.contentResolver, key, clamped)
            }.getOrDefault(false)
            if (ok) return NavWriteResult.Success
        }
        if (ShizukuNavController.getStatus() == ShizukuStatus.AUTHORIZED) {
            val formatted = if (clamped == 0f) "0" else clamped.toString()
            val res = ShizukuNavController.runShellExitCode(
                context,
                "settings put global $key $formatted"
            )
            return if (res.isSuccess && res.getOrNull() == 0) {
                NavWriteResult.Success
            } else {
                NavWriteResult.Failed(res.exceptionOrNull()?.message ?: "exit=${res.getOrNull()}")
            }
        }
        return NavWriteResult.NoPrivilege
    }

    fun nearestPresetIndex(value: Float): Int {
        var bestIdx = 3 // 1.0x
        var bestDiff = Float.MAX_VALUE
        PRESET_VALUES.forEachIndexed { idx, preset ->
            val diff = kotlin.math.abs(preset - value)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIdx = idx
            }
        }
        return bestIdx
    }
}
