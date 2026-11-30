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
internal val ROLL_TIMINGS = longArrayOf(55, 65, 45, 50, 36, 38, 30, 28, 25, 20, 22, 14, 20, 10, 90)
internal val ROLL_AMPLITUDES = intArrayOf(60, 0, 85, 0, 110, 0, 140, 0, 170, 0, 200, 0, 230, 0, 255)

private const val NO_REPEAT = -1

internal fun Context.vibratePrompt() {
    getSystemService(VibratorManager::class.java).defaultVibrator.vibrate(
        VibrationEffect.createWaveform(ROLL_TIMINGS, ROLL_AMPLITUDES, NO_REPEAT),
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK),
    )
}
