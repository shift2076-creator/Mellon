package app.kotibot.mellon

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The audible half of Mellon's "roll", for a phone that sits in a cradle: quick rising
 * sweeps, played once as each fingerprint prompt opens. Generated here, so there is no
 * sound file. It follows the phone's notification volume, so silent mode mutes it.
 */
internal const val CHIRP_RATE = 44_100
internal const val CHIRP_SWEEPS = 3
internal const val CHIRP_SWEEP_MS = 180
internal const val CHIRP_GAP_MS = 50
internal const val CHIRP_LOW_HZ = 600.0
internal const val CHIRP_HIGH_HZ = 2_800.0

private const val FADE_MS = 8 // fade each sweep in and out so it does not click
private const val PEAK = 0.8 * Short.MAX_VALUE
private const val RELEASE_MARGIN_MS = 500L

internal fun chirpSamples(): ShortArray {
    val sweep = CHIRP_RATE * CHIRP_SWEEP_MS / 1000
    val gap = CHIRP_RATE * CHIRP_GAP_MS / 1000
    val fade = CHIRP_RATE * FADE_MS / 1000
    val out = ShortArray(CHIRP_SWEEPS * sweep + (CHIRP_SWEEPS - 1) * gap) // gaps stay zero
    repeat(CHIRP_SWEEPS) { n ->
        var phase = 0.0
        for (i in 0 until sweep) {
            val envelope = min(1.0, min(i, sweep - 1 - i).toDouble() / fade)
            out[n * (sweep + gap) + i] = (PEAK * envelope * sin(phase)).toInt().toShort()
            // Exponential glide: pitch climbs by equal musical steps.
            val hz = CHIRP_LOW_HZ * (CHIRP_HIGH_HZ / CHIRP_LOW_HZ).pow(i.toDouble() / sweep)
            phase += 2 * PI * hz / CHIRP_RATE
        }
    }
    return out
}

/** A cue only: a sound failure is logged and never stops the prompt. */
internal fun chirpPrompt() {
    runCatching {
        val samples = chirpSamples()
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(CHIRP_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
        try {
            check(track.write(samples, 0, samples.size) == samples.size) { "short write" }
            track.play()
        } catch (e: Exception) {
            track.release()
            throw e
        }
        val ms = samples.size * 1000L / CHIRP_RATE
        Handler(Looper.getMainLooper()).postDelayed({ track.release() }, ms + RELEASE_MARGIN_MS)
    }.onFailure { Log.w("mellon", "prompt sound failed: $it") }
}
