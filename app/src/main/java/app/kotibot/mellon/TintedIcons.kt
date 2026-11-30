package app.kotibot.mellon

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.core.graphics.withTranslation
import kotlin.math.roundToInt

/** A private copy of a vector icon, safe to tint and resize. */
internal fun Context.icon(@DrawableRes id: Int): Drawable = checkNotNull(getDrawable(id)).mutate()

/** Draws the icon [size] px square, centred on ([x], [y]), in [tint] (alpha included). */
internal fun Drawable.drawCentered(canvas: Canvas, x: Float, y: Float, size: Float, tint: Int) {
    val px = size.roundToInt()
    setTint(tint)
    setBounds(0, 0, px, px)
    canvas.withTranslation(x - px / 2f, y - px / 2f) { draw(this) }
}

/** [color] with its alpha lowered while a button is held down. */
internal fun pressFade(color: Int, pressed: Boolean): Int =
    (color and 0x00FFFFFF) or if (pressed) 0xA0000000.toInt() else 0xFF000000.toInt()
