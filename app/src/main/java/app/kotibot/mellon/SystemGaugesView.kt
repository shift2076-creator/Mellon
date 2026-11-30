package app.kotibot.mellon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * GPU and CPU gauges. The top half of each ring shows usage, filling from both sides; the
 * bottom half shows memory, filling outward from 6 o'clock and cut into one section per GB
 * (32 at most, or when unknown). Name and temperature sit inside. Up to three GPUs.
 */
internal class SystemGaugesView(context: Context) : View(context) {
    /** What one ring shows; null means unknown. */
    private class Gauge(
        val color: Int,
        val textColor: Int,
        val name: String = "--",
        val usage: Int? = null,
        val temperature: Int? = null,
        val memory: Int? = null,
        val memoryGb: Int? = null,
    ) {
        fun describe(): String =
            "$name: usage ${usage?.let { "$it percent" } ?: "unknown"}, " +
                "memory ${memory?.let { "$it percent" } ?: "unknown"}, " +
                (temperature?.let { "$it degrees Celsius" } ?: "temperature unknown")
    }

    private var gpus = List(2) { gpuGauge(null) } // placeholders until the PC answers
    private var cpu = cpuGauge(null)
    private val density = resources.displayMetrics.density
    private val oval = RectF()
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val separator = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val nameText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val temperatureText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    init {
        contentDescription = "GPU and CPU load"
    }

    /** Takes STATS json: `{"gpus":[{name,usage,temp,mem,mem_total_gb}],"cpu":{same keys}}`. */
    fun show(stats: JSONObject) {
        val list = stats.optJSONArray("gpus")
        val count = minOf(list?.length() ?: 0, MAX_GPUS)
        val relayout = count != gpus.size
        gpus = List(count) { gpuGauge(list?.optJSONObject(it)) }
        cpu = cpuGauge(stats.optJSONObject("cpu"))
        contentDescription = (gpus + cpu).joinToString(". ") { it.describe() }
        if (relayout) requestLayout()
        invalidate()
    }

    private fun gpuGauge(json: JSONObject?) = gauge(json, MellonColors.ULTRAVIOLET, GPU_TEXT)

    private fun cpuGauge(json: JSONObject?) = gauge(json, MellonColors.BLUE, CPU_TEXT)

    private fun gauge(json: JSONObject?, color: Int, textColor: Int): Gauge {
        if (json == null) return Gauge(color, textColor)
        fun number(key: String) = json.optInt(key, -1).takeIf { it >= 0 }
        return Gauge(
            color,
            textColor,
            name = json.optString("name", "--").take(12),
            usage = number("usage"),
            temperature = number("temp"),
            memory = number("mem"),
            memoryGb = json.optDouble("mem_total_gb", -1.0)
                .takeIf { it > 0 }?.roundToInt()?.takeIf { it > 0 },
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val layout = LAYOUTS[gpus.size]
        val lowest = layout.maxOf { it.y }
        val height = (lowest * UNIT_DP + RING_DIAMETER_DP + 2 * Glow.OVERHANG_DP) * density
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            height.roundToInt() + TOP_OFFSET_PX,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val layout = LAYOUTS[gpus.size]
        val diameter = RING_DIAMETER_DP * density
        val unit = diameter / UNITS_PER_RING
        val top = Glow.OVERHANG_DP * density + TOP_OFFSET_PX
        val left = (width - (layout.maxOf { it.x } * unit + diameter)) / 2f
        layout.forEachIndexed { i, spot ->
            drawGauge(
                canvas,
                gpus.getOrElse(i) { cpu }, // the last spot in each layout is the CPU's
                left + spot.x * unit + diameter / 2,
                spot.y * unit + diameter / 2 + top,
                unit,
            )
        }
    }

    private fun drawGauge(canvas: Canvas, gauge: Gauge, x: Float, y: Float, unit: Float) {
        val outer = UNITS_PER_RING / 2 * unit
        val thickness = RING_THICKNESS_DP * unit
        val middle = outer - thickness / 2
        oval.set(x - middle, y - middle, x + middle, y + middle)
        arc.strokeWidth = thickness

        // Top half: usage (Android angles: 0 = 3 o'clock, clockwise).
        drawTrack(canvas, -90 - HALF_SPAN)
        gauge.usage?.takeIf { it > 0 }?.let { usage ->
            val strength = usage.coerceAtMost(100) / 100f
            val sweep = HALF_SPAN * strength // each side; they meet at 12 o'clock at 100%
            arc.color = Glow.neon(gauge.color, strength)
            val fromLeft = -90 - HALF_SPAN
            val fromRight = -90 + HALF_SPAN - sweep
            canvas.drawHalo(oval, fromLeft, sweep, strength, thickness, density, arc)
            canvas.drawHalo(oval, fromRight, sweep, strength, thickness, density, arc)
            canvas.drawArc(oval, fromLeft, sweep, false, arc)
            canvas.drawArc(oval, fromRight, sweep, false, arc)
        }

        // Bottom half: memory, symmetric about 6 o'clock.
        drawTrack(canvas, 90 - HALF_SPAN)
        gauge.memory?.takeIf { it > 0 }?.let { memory ->
            val strength = memory.coerceAtMost(100) / 100f
            val sweep = 2 * HALF_SPAN * strength
            arc.color = Glow.neon(gauge.color, strength)
            canvas.drawHalo(oval, 90 - sweep / 2, sweep, strength, thickness, density, arc)
            canvas.drawArc(oval, 90 - sweep / 2, sweep, false, arc)
        }

        // Radial cuts through the memory half, one section per GB.
        val sections = gauge.memoryGb?.coerceIn(1, MAX_SECTIONS) ?: MAX_SECTIONS
        separator.strokeWidth = SEPARATOR_DP * density
        for (i in 1 until sections) {
            val angle = (90f - HALF_SPAN + 2f * HALF_SPAN * i / sections) * Math.PI.toFloat() / 180f
            val c = cos(angle)
            val s = sin(angle)
            canvas.drawLine(
                x + (outer - thickness) * c, y + (outer - thickness) * s,
                x + outer * c, y + outer * s, separator,
            )
        }

        nameText.textSize = 16 * unit
        nameText.color = gauge.textColor
        canvas.drawText(gauge.name, x, y - 6 * unit, nameText)
        val degrees = gauge.temperature
        temperatureText.textSize = 23 * unit
        temperatureText.color = when {
            degrees == null -> UNKNOWN_TEXT
            degrees >= 85 -> HOT_TEXT
            degrees >= 70 -> WARM_TEXT
            else -> NORMAL_TEXT
        }
        canvas.drawText(degrees?.let { "$it °C" } ?: "--", x, y + 18 * unit, temperatureText)
    }

    private fun drawTrack(canvas: Canvas, start: Float) {
        arc.color = EMPTY_TRACK
        canvas.drawArc(oval, start, 2 * HALF_SPAN, false, arc)
    }

    /** A ring centre, in layout units from the first GPU's centre. */
    private class Spot(val x: Float, val y: Float)

    private companion object {
        const val MAX_GPUS = 3
        const val MAX_SECTIONS = 32
        const val UNITS_PER_RING = 148f
        const val UNIT_DP = RING_DIAMETER_DP / UNITS_PER_RING
        const val TOP_OFFSET_PX = 25
        const val HALF_SPAN = 82.5f // degrees each half spans either side of 12 or 6 o'clock
        const val SEPARATOR_DP = 2f

        // Two GPUs sit RING_DIAMETER_DP + 32 apart, in line with the two dials.
        const val PAIR = (RING_DIAMETER_DP + 32f) / UNIT_DP

        /** Indexed by GPU count; GPUs first, then the CPU. */
        val LAYOUTS = listOf(
            listOf(Spot(0f, 0f)),
            listOf(Spot(0f, 0f), Spot(100f, 122f)),
            listOf(Spot(0f, 0f), Spot(PAIR, 0f), Spot(PAIR / 2, 132f)),
            listOf(Spot(0f, 0f), Spot(160f, 0f), Spot(0f, 158f), Spot(160f, 158f)),
        )

        const val EMPTY_TRACK = 0xFF1F1F1F.toInt()
        const val NORMAL_TEXT = 0xFFF1F5F9.toInt()
        const val UNKNOWN_TEXT = 0xFF94A3B8.toInt()
        const val WARM_TEXT = 0xFFFBBF24.toInt()
        const val HOT_TEXT = 0xFFFF7400.toInt()
        const val GPU_TEXT = 0xFF9E80FF.toInt()
        const val CPU_TEXT = 0xFF79C5FF.toInt()
    }
}
