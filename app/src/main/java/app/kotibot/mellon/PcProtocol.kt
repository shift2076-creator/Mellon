package app.kotibot.mellon

/** One line from the PC's mellon-ctl daemon. */
internal sealed interface PcMessage {
    data class Track(
        val status: String = "",
        val title: String = "",
        val artist: String = "",
        val canNext: Boolean = false,
    ) : PcMessage {
        val isPlaying get() = status == "playing"
        val isIdle get() = !isPlaying && status != "paused"
    }

    data class Levels(
        val volume: Int,
        val volumeMuted: Boolean,
        val mic: Int,
        val micMuted: Boolean,
    ) : PcMessage

    /** Raw STATS JSON, handed to [SystemGaugesView]. */
    data class Stats(val json: String) : PcMessage

    data object Failed : PcMessage
}

/** Formats: `M\tstatus\ttitle\tartist[\tcan_next]`, `G\tjson`, `S vol muted mic muted`, `ERR`. */
internal fun parsePcLine(line: String): PcMessage? = when {
    line.startsWith("M\t") -> {
        val f = line.split('\t')
        if (f.size < 4) null
        else PcMessage.Track(f[1], f[2], f[3], canNext = f.getOrNull(4) != "0")
    }
    line.startsWith("G\t") -> PcMessage.Stats(line.substring(2))
    line.startsWith("S ") -> parseLevels(line.split(' '))
    line == "ERR" -> PcMessage.Failed
    else -> null // "OK" and anything unknown
}

private fun parseLevels(f: List<String>): PcMessage.Levels? {
    if (f.size != 5) return null
    val volume = f[1].toIntOrNull() ?: return null
    val mic = f[3].toIntOrNull() ?: return null
    return PcMessage.Levels(volume, f[2] == "1", mic, f[4] == "1")
}

/**
 * What to poll for. Track info is only on page 1; the gauges show on both pages, but
 * only in portrait.
 */
internal fun pollCommands(visible: Boolean, page: Int, landscape: Boolean): List<String> =
    buildList {
        if (!visible) return@buildList
        if (page == 0) add("NOW")
        if (!landscape) add("STATS")
    }

/** Limits how often a dragged dial sends; the final value always goes through. */
internal class Throttle(private val intervalMs: Long) {
    private var last: Long? = null

    fun allow(nowMs: Long, final: Boolean): Boolean {
        val previous = last
        if (!final && previous != null && nowMs - previous < intervalMs) return false
        last = if (final) null else nowMs
        return true
    }
}
