package app.kotibot.mellon

import kotlin.math.min

/**
 * The app icon's strokes, for drawing it large: the same lines and glow as
 * res/drawable/ic_mellon_foreground.xml (MellonMarkTest keeps the two in step).
 * Drawn as paths because a vector drawable this large would be rendered smaller and blurred.
 */
internal object MellonMark {
    val STROKES = listOf(
        "M33,76 C34.2,68 32.6,61 32.8,53 C33,40.5 42.2,31 54,31 C65.8,31 75,40.5 75.2,53 C75.4,61 73.8,68 75,76",
        "M38.6,76 C39.8,68.5 38,61 38.3,53.5 C38.7,44 45.4,36.6 54,36.6 C61.2,36.6 67,41.6 68.9,48.4",
        "M69.6,53.6 C70.3,61.5 68.2,68.5 69.8,76",
        "M44.4,59 C43.9,57 43.8,55.5 43.9,53.8 C44.2,47.4 48.5,42.4 54,42.4 C60,42.4 64.3,47.6 64.2,54.4 C64.1,61 62.6,68.5 64.4,76",
        "M44.6,64.2 C45,68.2 44.6,72 43.8,76",
        "M49.6,76 C50.8,69.5 49.2,62.5 49.5,55 C49.7,51 51.5,48.2 54.2,48.2 C57,48.2 58.8,51 58.7,55.2 C58.6,60 57.8,64.4 58.4,69",
        "M54.2,54.4 C53.8,61.5 55.2,68.5 54,76",
    )

    /** Glow layers in icon units, widest first; the last one is the white core. */
    val WIDTHS = floatArrayOf(7f, 5f, 3.6f, 2.8f, 1.8f)
    val ALPHAS = floatArrayOf(0.05f, 0.08f, 0.13f, 0.2f, 1f)
    const val HALO_COLOR = 0xFFBFEFFF.toInt()
    const val CORE_COLOR = 0xFFFFFFFF.toInt()

    // The lines' extent in icon units.
    const val LEFT = 32.8f
    const val RIGHT = 75.2f
    const val TOP = 31f
    const val BOTTOM = 76f

    // Share of the view the mark may take; below BOTTOM_SHARE sits the system fingerprint prompt.
    private const val WIDTH_SHARE = 0.825f
    private const val TOP_SHARE = 0.068f
    private const val BOTTOM_SHARE = 0.56f

    /** Where icon units land in a view: `view = offset + scale * icon`. */
    class Placement(val scale: Float, val dx: Float, val dy: Float)

    /** As large as fits above the prompt, centred across. */
    fun place(width: Float, height: Float): Placement {
        val scale = min(
            WIDTH_SHARE * width / (RIGHT - LEFT),
            (BOTTOM_SHARE - TOP_SHARE) * height / (BOTTOM - TOP),
        )
        return Placement(scale, width / 2f - (LEFT + RIGHT) / 2f * scale, TOP_SHARE * height - TOP * scale)
    }

    private val COMMAND = Regex("([MC])([^MC]*)")
    private val SEPARATOR = Regex("[ ,]+")

    /** The numbers of each command in [data]: one "M x,y", then "C" cubics of six. */
    fun segments(data: String): List<FloatArray> = COMMAND.findAll(data).mapIndexed { i, match ->
        val (command, rest) = match.destructured
        val numbers = rest.trim().split(SEPARATOR).map { it.toFloat() }.toFloatArray()
        require(command == if (i == 0) "M" else "C") { "unsupported path: $data" }
        require(numbers.size == if (i == 0) 2 else 6) { "unsupported path: $data" }
        numbers
    }.toList()
}
