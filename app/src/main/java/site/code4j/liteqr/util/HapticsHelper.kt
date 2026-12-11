package site.code4j.liteqr.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Provides crisp, reliable tactile feedback via Vibrator (install-time VIBRATE permission,
 * zero runtime prompt) so scan confirmation remains perceptible even if touch haptics are disabled.
 */
object HapticsHelper {
    fun vibrateScanSuccess(context: Context) {
        vibrate(context, durationMs = 28L, predefinedEffect = VibrationEffect.EFFECT_CLICK)
    }

    fun vibrateTick(context: Context) {
        vibrate(context, durationMs = 12L, predefinedEffect = VibrationEffect.EFFECT_TICK)
    }

    @Suppress("DEPRECATION")
    private fun vibrate(context: Context, durationMs: Long, predefinedEffect: Int) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return

            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(predefinedEffect)
            } else {
                VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        }
    }
}
