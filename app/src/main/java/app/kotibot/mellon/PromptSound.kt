package app.kotibot.mellon

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The audible cue, for a phone that sits in a cradle: one soft tone that lifts gently in
 * pitch, played once as each fingerprint prompt opens. Generated here, so there is no
 * sound file. It follows the phone's notification volume.
 */
internal const val CHIRP_RATE = 44_100
internal const val CHIRP_MS = 600
internal const val CHIRP_LOW_HZ = 520.0
internal const val CHIRP_HIGH_HZ = 780.0
internal const val CHIRP_LEVEL = 0.35 // of full scale

private const val FADE_IN_MS = 90
private const val FADE_OUT_MS = 380
private const val RELEASE_MARGIN_MS = 500L

/** 0 to 1 along a smooth S-shaped curve, so the tone swells and dies away without an edge. */
private fun ease(x: Double) = (1 - cos(PI * x.coerceIn(0.0, 1.0))) / 2

internal fun chirpSamples(): ShortArray {
    val out = ShortArray(CHIRP_RATE * CHIRP_MS / 1000)
    val fadeIn = CHIRP_RATE * FADE_IN_MS / 1000.0
    val fadeOut = CHIRP_RATE * FADE_OUT_MS / 1000.0
    var phase = 0.0
    for (i in out.indices) {
        val envelope = min(ease(i / fadeIn), ease((out.size - 1 - i) / fadeOut))
        out[i] = (CHIRP_LEVEL * Short.MAX_VALUE * envelope * sin(phase)).toInt().toShort()
        // Exponential glide: pitch climbs by equal musical steps.
        val hz = CHIRP_LOW_HZ * (CHIRP_HIGH_HZ / CHIRP_LOW_HZ).pow(i.toDouble() / out.size)
        phase += 2 * PI * hz / CHIRP_RATE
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
