package app.kotibot.mellon

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.annotation.DrawableRes

/** The speaker icon for [level]: one wave up to 33, two up to 65, three above. */
@DrawableRes
internal fun volumeIcon(level: Int, muted: Boolean): Int = when {
    muted || level <= 0 -> R.drawable.ic_volume_muted
    level <= 33 -> R.drawable.ic_volume_low
    level < 66 -> R.drawable.ic_volume
    else -> R.drawable.ic_volume_high
}

/** The volume and microphone dials. */
internal class ControlsVolume(private val context: Context, private val send: (String) -> Unit) {
    val volume = dial("VOL", "Volume", MellonColors.BLUE, ::volumeIcon)
    val mic = dial("MIC", "Microphone", MellonColors.ULTRAVIOLET) { _, muted ->
        if (muted) R.drawable.ic_microphone_muted else R.drawable.ic_microphone
    }

    fun setIconSize(px: Float) {
        volume.iconSize = px
        mic.iconSize = px
    }

    fun show(levels: PcMessage.Levels) {
        volume.show(levels.volume, levels.volumeMuted)
        mic.show(levels.mic, levels.micMuted)
    }

    private fun dial(
        command: String,
        description: String,
        color: Int,
        @DrawableRes iconId: (level: Int, muted: Boolean) -> Int,
    ): LevelDialView {
        val icons = mutableMapOf<Int, Drawable>() // each is loaded once, not on every draw
        val throttle = Throttle(SEND_INTERVAL_MS)
        return LevelDialView(
            context,
            color,
            iconFor = { level, muted ->
                val id = iconId(level, muted)
                icons.getOrPut(id) { context.icon(id) }
            },
            onDrag = { level, done ->
                if (throttle.allow(SystemClock.uptimeMillis(), done)) send("$command $level")
            },
        ).apply {
            contentDescription = description
            setOnClickListener { send("$command MUTE") }
        }
    }

    private companion object {
        const val SEND_INTERVAL_MS = 60L
    }
}
