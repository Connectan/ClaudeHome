package io.github.connectan.lumen.system

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Light clicks for drag start, drop and page edges. Uses the predefined VibrationEffects
 * (crisp on most motors); without a vibrator it falls back to the view's haptic feedback.
 * Respects the system "touch feedback" switch.
 */
class Haptics(private val ctx: Context, private val view: View) {
    private val vibrator: Vibrator? = ctx.getSystemService(Vibrator::class.java)

    fun tick() = play(VibrationEffect.EFFECT_TICK, HapticFeedbackConstants.CLOCK_TICK)
    fun click() = play(VibrationEffect.EFFECT_CLICK, HapticFeedbackConstants.VIRTUAL_KEY)
    fun heavy() = play(VibrationEffect.EFFECT_HEAVY_CLICK, HapticFeedbackConstants.LONG_PRESS)

    private fun enabled() =
        Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0

    private fun play(effect: Int, fallback: Int) {
        if (!enabled()) return
        val v = vibrator
        if (v != null && v.hasVibrator()) {
            try {
                v.vibrate(VibrationEffect.createPredefined(effect))
                return
            } catch (_: Exception) {
            }
        }
        view.performHapticFeedback(fallback)
    }
}
