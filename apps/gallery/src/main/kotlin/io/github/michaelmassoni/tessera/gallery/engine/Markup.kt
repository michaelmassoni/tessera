package io.github.michaelmassoni.tessera.gallery.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A point on the photo as turned, flipped and straightened, before the crop (docs/gallery.md,
 * Markup): x from 0 (left) to 1 (right), y from 0 (top) to 1 (bottom).
 */
@Serializable
data class Pt(
    val x: Float,
    val y: Float,
)

/** The ink colours, part of the saved picture rather than the theme (docs/decisions.md, 2026-12-19). */
@Serializable
enum class Ink(
    val argb: Long,
) {
    Black(0xFF000000),
    White(0xFFFFFFFF),
    Red(0xFFE53935),
    Yellow(0xFFFDD835),
    Green(0xFF43A047),
    Blue(0xFF1E88E5),
}

/** A pen's width as a fraction of the photo's shorter side; text is [TEXT_SCALE] times as tall. */
@Serializable
enum class InkSize(
    val width: Float,
) {
    Small(0.006f),
    Medium(0.012f),
    Large(0.024f),
    ;

    companion object {
        const val TEXT_SCALE = 5f
        const val HIGHLIGHTER_SCALE = 3f
    }
}

/** One thing drawn on the photo. Later marks are drawn over earlier ones. */
@Serializable
sealed interface Mark {
    /**
     * A mark drawn in an ink size. [scale] is one over the zoom it was drawn at, so the size is
     * what it looked like on screen (docs/gallery.md, Markup, Zoom).
     */
    sealed interface Inked : Mark {
        val scale: Float
    }

    /** A freehand line; a highlighter's is wide and see-through. */
    @Serializable
    @SerialName("stroke")
    data class Stroke(
        val points: List<Pt>,
        val ink: Ink,
        val size: InkSize,
        val highlighter: Boolean = false,
        override val scale: Float = 1f,
    ) : Inked

    @Serializable
    @SerialName("arrow")
    data class Arrow(
        val from: Pt,
        val to: Pt,
        val ink: Ink,
        val size: InkSize,
        override val scale: Float = 1f,
    ) : Inked

    /** An outlined rectangle. */
    @Serializable
    @SerialName("box")
    data class Box(
        val rect: NormRect,
        val ink: Ink,
        val size: InkSize,
        override val scale: Float = 1f,
    ) : Inked

    /** Words, one line each, with [at] their top left. */
    @Serializable
    @SerialName("text")
    data class Text(
        val at: Pt,
        val text: String,
        val ink: Ink,
        val size: InkSize,
        override val scale: Float = 1f,
    ) : Inked

    /** A solid black box, or with [pixelate] large squares of the photo's own colours. */
    @Serializable
    @SerialName("redact")
    data class Redact(
        val rect: NormRect,
        val pixelate: Boolean = false,
    ) : Mark
}

/**
 * Markup's geometry (docs/gallery.md, Markup). Points are fractions of the frame, so distances use
 * [aspect] (the frame's width over its height) to measure in one unit: the frame's shorter side.
 */
object Markup {
    /** How far from a mark a tap still picks it, as a fraction of the shorter side. */
    const val TOUCH = 0.04f

    /** A pixelation square's side as a fraction of the shorter side: large enough that text under it can't be read. */
    const val PIXEL = 0.025f

    /** Rough width of a character as a fraction of the text's height, for picking text without measuring it. */
    private const val CHAR_WIDTH = 0.6f

    /** Points closer than this (fraction of the shorter side) to the last one kept are dropped. */
    private const val MIN_STEP = 0.002f

    /** Whether a tap can select [mark] (strokes are erased instead). */
    fun selectable(mark: Mark) = mark !is Mark.Stroke

    /** [points] without the ones too close to the point before them; the first and last are always kept. */
    fun simplify(
        points: List<Pt>,
        aspect: Float,
    ): List<Pt> {
        if (points.size <= 2) return points
        val out = mutableListOf(points.first())
        for (p in points.subList(1, points.size - 1)) if (distance(out.last(), p, aspect) >= MIN_STEP) out += p
        if (points.last() != out.last()) out += points.last()
        return out
    }

    /** The topmost selectable mark at [p], or null. */
    fun hit(
        marks: List<Mark>,
        p: Pt,
        aspect: Float,
        tolerance: Float = TOUCH,
    ): Int? = marks.indices.reversed().firstOrNull { i -> selectable(marks[i]) && near(marks[i], p, aspect, tolerance) }

    /** [marks] without the strokes the eraser's path from [from] to [to] touches. */
    fun erase(
        marks: List<Mark>,
        from: Pt,
        to: Pt,
        aspect: Float,
        tolerance: Float = TOUCH,
    ): List<Mark> =
        marks.filterNot { m ->
            m is Mark.Stroke &&
                (
                    (m.points.size == 1 && segmentDistance(m.points[0], from, to, aspect) <= tolerance) ||
                        m.points.zipWithNext().any { (a, b) -> segmentsDistance(a, b, from, to, aspect) <= tolerance }
                )
        }

    /** The handles a selected mark can be resized by: a box's four corners, an arrow's two ends. */
    fun handles(mark: Mark): List<Pt> =
        when (mark) {
            is Mark.Arrow -> listOf(mark.from, mark.to)
            is Mark.Box -> corners(mark.rect)
            is Mark.Redact -> corners(mark.rect)
            else -> emptyList()
        }

    /** The handle of [mark] at [p], or null. */
    fun handleAt(
        mark: Mark,
        p: Pt,
        aspect: Float,
        tolerance: Float = TOUCH,
    ): Int? = handles(mark).indices.firstOrNull { distance(handles(mark)[it], p, aspect) <= tolerance }

    /** [mark] with handle [index] moved to [p] (a box's opposite corner stays put). */
    fun dragHandle(
        mark: Mark,
        index: Int,
        p: Pt,
    ): Mark =
        when (mark) {
            is Mark.Arrow -> if (index == 0) mark.copy(from = p) else mark.copy(to = p)
            is Mark.Box -> mark.copy(rect = resize(mark.rect, index, p))
            is Mark.Redact -> mark.copy(rect = resize(mark.rect, index, p))
            else -> mark
        }

    /** [mark] in [ink] and [size], where it has them (a redaction has neither). */
    fun restyle(
        mark: Mark,
        ink: Ink? = null,
        size: InkSize? = null,
    ): Mark =
        when (mark) {
            is Mark.Stroke -> mark.copy(ink = ink ?: mark.ink, size = size ?: mark.size)
            is Mark.Arrow -> mark.copy(ink = ink ?: mark.ink, size = size ?: mark.size)
            is Mark.Box -> mark.copy(ink = ink ?: mark.ink, size = size ?: mark.size)
            is Mark.Text -> mark.copy(ink = ink ?: mark.ink, size = size ?: mark.size)
            is Mark.Redact -> mark
        }

    /** The ink and size [mark] is drawn with, or null for a redaction. */
    fun style(mark: Mark): Pair<Ink, InkSize>? =
        when (mark) {
            is Mark.Stroke -> mark.ink to mark.size
            is Mark.Arrow -> mark.ink to mark.size
            is Mark.Box -> mark.ink to mark.size
            is Mark.Text -> mark.ink to mark.size
            is Mark.Redact -> null
        }

    /** [mark] moved by [dx], [dy]. */
    fun move(
        mark: Mark,
        dx: Float,
        dy: Float,
    ): Mark = map(mark) { Pt(it.x + dx, it.y + dy) }

    /** A rectangle from two opposite corners, in any order. */
    fun rect(
        a: Pt,
        b: Pt,
    ) = NormRect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))

    /**
     * [marks] after Rotate adds a quarter turn: clockwise (the top left goes to the top right), or
     * anticlockwise when the photo is [flipped], because the flip is applied after the turns.
     */
    fun turn(
        marks: List<Mark>,
        flipped: Boolean = false,
    ): List<Mark> = marks.map { m -> map(m) { if (flipped) Pt(it.y, 1f - it.x) else Pt(1f - it.y, it.x) } }

    /** [marks] after the photo flips left to right. */
    fun flip(marks: List<Mark>): List<Mark> = marks.map { m -> map(m) { Pt(1f - it.x, it.y) } }

    /** A text mark's box, estimated from its length (fractions of the frame). */
    fun textBounds(
        mark: Mark.Text,
        aspect: Float,
    ): NormRect {
        val lines = mark.text.split('\n')
        val height = mark.size.width * mark.scale * InkSize.TEXT_SCALE
        val (sx, sy) = shorterSide(aspect)
        val w = (lines.maxOf { it.length }.coerceAtLeast(1)) * CHAR_WIDTH * height * sx
        val h = lines.size * height * sy
        return NormRect(mark.at.x, mark.at.y, mark.at.x + w, mark.at.y + h)
    }

    private fun near(
        mark: Mark,
        p: Pt,
        aspect: Float,
        tolerance: Float,
    ): Boolean =
        when (mark) {
            is Mark.Stroke -> {
                mark.points.zipWithNext().any { (a, b) -> segmentDistance(p, a, b, aspect) <= tolerance }
            }

            is Mark.Arrow -> {
                segmentDistance(p, mark.from, mark.to, aspect) <= tolerance
            }

            // A box is picked by its outline, so what's inside it stays reachable.
            is Mark.Box -> {
                corners(mark.rect).let { c ->
                    (c + c.first()).zipWithNext().any { (a, b) ->
                        segmentDistance(p, a, b, aspect) <=
                            tolerance
                    }
                }
            }

            is Mark.Redact -> {
                inside(mark.rect, p)
            }

            is Mark.Text -> {
                inside(textBounds(mark, aspect), p)
            }
        }

    private fun map(
        mark: Mark,
        f: (Pt) -> Pt,
    ): Mark =
        when (mark) {
            is Mark.Stroke -> mark.copy(points = mark.points.map(f))
            is Mark.Arrow -> mark.copy(from = f(mark.from), to = f(mark.to))
            is Mark.Box -> mark.copy(rect = mapRect(mark.rect, f))
            is Mark.Redact -> mark.copy(rect = mapRect(mark.rect, f))
            is Mark.Text -> mark.copy(at = f(mark.at))
        }

    private fun mapRect(
        r: NormRect,
        f: (Pt) -> Pt,
    ) = rect(f(Pt(r.left, r.top)), f(Pt(r.right, r.bottom)))

    private fun corners(r: NormRect) = listOf(Pt(r.left, r.top), Pt(r.right, r.top), Pt(r.right, r.bottom), Pt(r.left, r.bottom))

    private fun resize(
        r: NormRect,
        index: Int,
        p: Pt,
    ): NormRect {
        val opposite = corners(r)[(index + 2) % 4]
        return rect(opposite, p)
    }

    private fun inside(
        r: NormRect,
        p: Pt,
    ) = p.x in r.left..r.right && p.y in r.top..r.bottom

    /** How many shorter sides one unit of x and of y is. */
    private fun shorterSide(aspect: Float): Pair<Float, Float> = if (aspect >= 1f) 1f / aspect to 1f else 1f to aspect

    /** [p] in units of the shorter side. */
    private fun scaled(
        p: Pt,
        aspect: Float,
    ): Pt = if (aspect >= 1f) Pt(p.x * aspect, p.y) else Pt(p.x, p.y / aspect)

    fun distance(
        a: Pt,
        b: Pt,
        aspect: Float,
    ): Float {
        val (sa, sb) = scaled(a, aspect) to scaled(b, aspect)
        return hypot(sa.x - sb.x, sa.y - sb.y)
    }

    /** From [p] to the nearest point of the segment [a]–[b], in units of the shorter side. */
    fun segmentDistance(
        p: Pt,
        a: Pt,
        b: Pt,
        aspect: Float,
    ): Float {
        val (sp, sa, sb) = Triple(scaled(p, aspect), scaled(a, aspect), scaled(b, aspect))
        val dx = sb.x - sa.x
        val dy = sb.y - sa.y
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((sp.x - sa.x) * dx + (sp.y - sa.y) * dy) / length).coerceIn(0f, 1f)
        return hypot(sp.x - (sa.x + t * dx), sp.y - (sa.y + t * dy))
    }

    /** The shortest distance between two segments (zero when they cross). */
    private fun segmentsDistance(
        a: Pt,
        b: Pt,
        c: Pt,
        d: Pt,
        aspect: Float,
    ): Float {
        if (crosses(a, b, c, d)) return 0f
        return minOf(
            segmentDistance(a, c, d, aspect),
            segmentDistance(b, c, d, aspect),
            segmentDistance(c, a, b, aspect),
            segmentDistance(d, a, b, aspect),
        )
    }

    private fun crosses(
        a: Pt,
        b: Pt,
        c: Pt,
        d: Pt,
    ): Boolean {
        fun side(
            p: Pt,
            q: Pt,
            r: Pt,
        ) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        val d1 = side(c, d, a)
        val d2 = side(c, d, b)
        val d3 = side(a, b, c)
        val d4 = side(a, b, d)
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
    }
}
