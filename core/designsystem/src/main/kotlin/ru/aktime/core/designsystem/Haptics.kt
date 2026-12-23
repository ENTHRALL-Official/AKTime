package ru.aktime.core.designsystem

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import ru.aktime.core.preferences.Opt

@Composable
fun rememberPulse(enabled: Boolean = LocalProfile.current[Opt.haptic]): () -> Unit {
    val view = LocalView.current
    val preview = LocalInspectionMode.current
    return remember(view, enabled, preview) {
        { if (enabled && !preview) pulse(view) }
    }
}

// A short touch effect works on devices where the virtual-key effect is silently dropped.
@Suppress("DEPRECATION")
private fun pulse(view: View) {
    val context = view.context
    if (!view.isHapticFeedbackEnabled || !view.isAttachedToWindow ||
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
    val vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    if (vibrator == null || !vibrator.hasVibrator()) return
    val effect = VibrationEffect.createOneShot(28L, VibrationEffect.DEFAULT_AMPLITUDE)
    try {
        if (Build.VERSION.SDK_INT >= 33) {
            val touch = VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build()
            vibrator.vibrate(effect, touch)
        } else {
            val touch = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            vibrator.vibrate(effect, touch)
        }
    } catch (_: SecurityException) {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }
}
