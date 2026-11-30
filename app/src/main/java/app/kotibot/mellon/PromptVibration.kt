package app.kotibot.mellon

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager

/**
 * Mellon's "roll", felt once as each fingerprint prompt opens: pulses that get shorter,
 * closer and stronger, ending in one longer hit. The Pixel XL's motor reports amplitude
 * control but no frequency control, so the sweep is made from rhythm and strength.
 * Entries alternate pulse and gap (amplitude 0); times are in milliseconds.
 */
internal val ROLL_TIMINGS = longArrayOf(90, 70, 80, 55, 70, 45, 60, 35, 55, 28, 50, 22, 50, 18, 180)
internal val ROLL_AMPLITUDES = intArrayOf(150, 0, 165, 0, 180, 0, 195, 0, 210, 0, 225, 0, 240, 0, 255)

private const val NO_REPEAT = -1

internal fun Context.vibratePrompt() {
    getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
        VibrationEffect.createWaveform(ROLL_TIMINGS, ROLL_AMPLITUDES, NO_REPEAT),
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK),
    )
}
