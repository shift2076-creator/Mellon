package app.kotibot.mellon

import android.content.Context
import androidx.core.content.edit

/**
 * What the phone remembers about "the PC": a short name to show on the offline screen, its
 * Wake-on-LAN MAC address, and when it was last seen connected over [ControlsLink]. One small
 * file so the offline screen and the Wake-on-LAN prompt agree on the same PC.
 */
internal class PcProfile(context: Context) {
    private val prefs = context.getSharedPreferences("pc", Context.MODE_PRIVATE)

    var label: String?
        get() = prefs.getString(LABEL, null)
        set(value) = prefs.edit { putString(LABEL, value) }

    var mac: String?
        get() = prefs.getString(MAC, null)
        set(value) = prefs.edit { putString(MAC, value) }

    var lastSeenAt: Long?
        get() = prefs.getLong(SEEN, -1L).takeIf { it >= 0 }
        set(value) = prefs.edit { if (value == null) remove(SEEN) else putLong(SEEN, value) }

    fun recordSeenNow() {
        lastSeenAt = System.currentTimeMillis()
    }

    private companion object {
        const val LABEL = "label"
        const val MAC = "mac"
        const val SEEN = "seen-at"
    }
}

/** "last seen 5m ago" / "not seen yet", for the offline screen. [now] is injected for tests. */
internal fun timeAgo(now: Long, at: Long?): String {
    if (at == null || at > now) return "not seen yet"
    val minutes = (now - at) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 24 * 60 -> "${minutes / 60}h ago"
        else -> "${minutes / (24 * 60)}d ago"
    }
}
