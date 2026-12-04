package app.kotibot.mellon

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.annotation.DrawableRes
import org.json.JSONException
import org.json.JSONObject

/** Page 1: the current track, transport buttons and dials. Also owns the GPU/CPU gauges. */
internal class ControlsNowPlaying(private val context: Context, send: (String) -> Unit) {
    /** [Controls] places these outside the pages. */
    val gauges = SystemGaugesView(context)
    private val artist = text(MellonColors.SUBTEXT, Typeface.NORMAL)
    private val title = text(MellonColors.TEXT, Typeface.BOLD).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val prev = button(R.drawable.ic_media_previous, "Previous track") { send("MEDIA PREV") }
    private val play = button(R.drawable.ic_media_play, "Play or pause") { send("MEDIA PLAYPAUSE") }
    private val next = button(R.drawable.ic_media_next, "Next track") { send("MEDIA NEXT") }
    private val divider = View(context).apply { setBackgroundColor(MellonColors.TRACK) }
    private val dividerSpace = Space(context)
    private var media: View? = null // the group of artist, title and transport
    private var track = PcMessage.Track()

    fun show(newTrack: PcMessage.Track) {
        if (newTrack == track) return // polled every 2 s; skip redundant redraws
        track = newTrack
        render()
    }

    fun showStats(json: String) {
        try {
            gauges.show(JSONObject(json))
        } catch (e: JSONException) {
            Log.w("mellon", "bad stats line", e)
        }
    }

    /** Fills [page]; both orientations use the same page. */
    fun arrange(page: LinearLayout, volume: View, mic: View) {
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(8))
        styleText()

        val sideGlyph = context.dp(30).toFloat()
        val playSize = context.dp(PLAY_DP)
        prev.setSizes(sideGlyph)
        play.setSizes(
            context.dp(GLYPH_DP).toFloat(),
            playSize.toFloat(),
            MellonColors.ULTRAVIOLET,
            Color.WHITE,
        )
        next.setSizes(sideGlyph)

        val transport = context.row(prev, play, next) { view ->
            val size = if (view === play) playSize else context.dp(64)
            place(view, size, size) { setMargins(TRANSPORT_MARGIN_PX, 0, TRANSPORT_MARGIN_PX, 0) }
        }
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            place(artist, MATCH, WRAP)
            place(title, MATCH, WRAP)
            place(transport, MATCH, WRAP) { topMargin = context.dp(14) }
        }
        media = group

        page.place(Space(context), MATCH, 0, 1f)
        page.place(divider, MATCH, 1) // one pixel
        page.place(dividerSpace, MATCH, 0, 1f)
        page.place(group, MATCH, WRAP)
        page.place(context.ringPair(volume, mic), MATCH, WRAP)
        render()
    }

    private fun styleText() {
        title.textSize = 26f
        title.gravity = Gravity.CENTER_HORIZONTAL
        artist.textSize = 13f
        artist.gravity = Gravity.CENTER_HORIZONTAL
        artist.isAllCaps = true
        artist.letterSpacing = 0.14f
        artist.setPadding(0, 0, 0, context.dp(6))
    }

    private fun render() {
        val idle = track.isIdle
        title.text = track.title.ifEmpty { "Unknown track" }
        artist.text = track.artist
        // With nothing playing, the track text and its divider disappear.
        val shown = if (idle) View.GONE else View.VISIBLE
        title.visibility = shown
        artist.visibility = if (track.artist.isEmpty()) View.GONE else shown
        divider.visibility = shown
        dividerSpace.visibility = shown
        media?.visibility = shown
        play.setIcon(
            if (track.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
        )
        enable(prev, !idle)
        enable(play, !idle)
        enable(next, !idle && track.canNext)
    }

    private fun enable(view: View, on: Boolean) {
        view.isEnabled = on
        view.alpha = if (on) 1f else 0.4f
    }

    private fun text(color: Int, style: Int) = TextView(context).apply {
        setTextColor(color)
        typeface = Typeface.create("sans-serif-medium", style)
    }

    private fun button(@DrawableRes icon: Int, description: String, onClick: () -> Unit) =
        MediaButtonView(context).apply {
            setIcon(icon)
            contentDescription = description
            setOnClickListener { onClick() }
        }

    private companion object {
        const val PLAY_DP = 91 // 0.65 of a ring
        const val TRANSPORT_MARGIN_PX = 13
    }
}
