package io.github.michaelmassoni.tessera.gallery.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import io.github.michaelmassoni.tessera.gallery.engine.Affine
import io.github.michaelmassoni.tessera.gallery.engine.InkSize
import io.github.michaelmassoni.tessera.gallery.engine.Mark
import io.github.michaelmassoni.tessera.gallery.engine.Markup
import io.github.michaelmassoni.tessera.gallery.engine.NormRect
import io.github.michaelmassoni.tessera.gallery.engine.Pt
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws Markup's marks. The canvas must already map frame pixels (the photo turned, flipped and
 * straightened, [frameW]×[frameH]) to wherever they go: the preview and the saved photo both draw
 * through here, so they match (docs/gallery.md, Markup).
 */
class MarkPainter(
    private val frameW: Float,
    private val frameH: Float,
) {
    private val short = min(frameW, frameH)

    /**
     * Draws [marks] in order. Pixelation samples [source] through [sourceToFrame] (with [photoPaint]'s
     * colour adjustments), so what it hides is the photo itself.
     */
    fun draw(
        canvas: Canvas,
        marks: List<Mark>,
        source: Bitmap,
        sourceToFrame: Affine,
        photoPaint: Paint,
    ) {
        for (mark in marks) {
            when (mark) {
                is Mark.Stroke -> {
                    stroke(canvas, mark)
                }

                is Mark.Arrow -> {
                    arrow(canvas, mark)
                }

                is Mark.Box -> {
                    canvas.drawRect(rect(mark.rect), outline(mark.ink.argb, mark.size, mark.scale))
                }

                is Mark.Text -> {
                    text(canvas, mark)
                }

                is Mark.Redact -> {
                    if (mark.pixelate) {
                        pixelate(canvas, mark.rect, source, sourceToFrame, photoPaint)
                    } else {
                        canvas.drawRect(rect(mark.rect), Paint().apply { color = REDACT })
                    }
                }
            }
        }
    }

    /** The outline drawn around a selected mark, so it's visible on any photo. [dp] is one dp in frame pixels. */
    fun selection(
        canvas: Canvas,
        mark: Mark,
        aspect: Float,
        accent: Int,
        dp: Float,
    ) {
        val bounds =
            when (mark) {
                is Mark.Text -> rect(Markup.textBounds(mark, aspect))
                is Mark.Box -> rect(mark.rect)
                is Mark.Redact -> rect(mark.rect)
                else -> null
            }
        val line =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f * dp
                color = accent
            }
        if (bounds != null) canvas.drawRect(bounds, line)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val ring = Paint(line).apply { color = android.graphics.Color.WHITE }
        for (h in Markup.handles(mark)) {
            val (x, y) = point(h)
            canvas.drawCircle(x, y, HANDLE_DP * dp, fill)
            canvas.drawCircle(x, y, HANDLE_DP * dp, ring)
        }
    }

    private fun stroke(
        canvas: Canvas,
        mark: Mark.Stroke,
    ) {
        val width = mark.size.width * mark.scale * short * (if (mark.highlighter) InkSize.HIGHLIGHTER_SCALE else 1f)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width
                strokeJoin = Paint.Join.ROUND
                strokeCap = if (mark.highlighter) Paint.Cap.SQUARE else Paint.Cap.ROUND
                color = mark.ink.argb.toInt()
                if (mark.highlighter) alpha = HIGHLIGHTER_ALPHA
            }
        val points = mark.points.map(::point)
        if (points.size == 1) {
            canvas.drawPoint(points[0].first, points[0].second, paint)
            return
        }
        // Smoothed: a curve through the midpoints, with each point as its control.
        val path = Path().apply { moveTo(points[0].first, points[0].second) }
        for (i in 1 until points.lastIndex) {
            val (x, y) = points[i]
            val (nx, ny) = points[i + 1]
            path.quadTo(x, y, (x + nx) / 2, (y + ny) / 2)
        }
        path.lineTo(points.last().first, points.last().second)
        // One path, so a highlighter crossing itself doesn't darken where it overlaps.
        canvas.drawPath(path, paint)
    }

    private fun arrow(
        canvas: Canvas,
        mark: Mark.Arrow,
    ) {
        val paint = outline(mark.ink.argb, mark.size, mark.scale).apply { strokeCap = Paint.Cap.ROUND }
        val (x1, y1) = point(mark.from)
        val (x2, y2) = point(mark.to)
        canvas.drawLine(x1, y1, x2, y2, paint)
        val head = max(paint.strokeWidth * HEAD_WIDTHS, short * HEAD_MIN * mark.scale)
        val angle = atan2(y2 - y1, x2 - x1)
        for (side in listOf(-1, 1)) {
            val a = angle + Math.PI.toFloat() + side * HEAD_ANGLE
            canvas.drawLine(x2, y2, x2 + head * cos(a), y2 + head * sin(a), paint)
        }
    }

    private fun text(
        canvas: Canvas,
        mark: Mark.Text,
    ) {
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mark.ink.argb.toInt()
                textSize = mark.size.width * mark.scale * InkSize.TEXT_SCALE * short
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        val (x, y) = point(mark.at)
        val ascent = -paint.fontMetrics.ascent
        mark.text.split('\n').forEachIndexed { i, line ->
            canvas.drawText(line, x, y + ascent + i * paint.textSize, paint)
        }
    }

    private fun pixelate(
        canvas: Canvas,
        r: NormRect,
        source: Bitmap,
        sourceToFrame: Affine,
        photoPaint: Paint,
    ) {
        val area = rect(r)
        if (area.width() < 1f || area.height() < 1f) return
        val block = Markup.PIXEL * short
        val cols = ceil(area.width() / block).toInt().coerceAtLeast(1)
        val rows = ceil(area.height() / block).toInt().coerceAtLeast(1)
        // The photo under the box, sampled SAMPLES×SAMPLES times per square and averaged, so each
        // square is the mean colour of what it hides rather than a few pixels of it...
        val sampled = createBitmap(cols * SAMPLES, rows * SAMPLES)
        val toSampled = sourceToFrame.then(Affine.translate(-area.left, -area.top)).then(Affine.scale(SAMPLES / block))
        Canvas(sampled).drawBitmap(
            source,
            Matrix().apply { setValues(toSampled.values()) },
            Paint(photoPaint).apply { isFilterBitmap = true },
        )
        val small = average(sampled, cols, rows)
        sampled.recycle()
        // ...then drawn back at full size without smoothing, so each pixel is a square.
        canvas.withClip(area) {
            drawBitmap(
                small,
                null,
                RectF(area.left, area.top, area.left + cols * block, area.top + rows * block),
                Paint().apply {
                    isFilterBitmap =
                        false
                },
            )
        }
        small.recycle()
    }

    /** One pixel per square of [sampled]: the mean of its SAMPLES×SAMPLES pixels. */
    private fun average(
        sampled: Bitmap,
        cols: Int,
        rows: Int,
    ): Bitmap {
        val px = IntArray(sampled.width * sampled.height)
        sampled.getPixels(px, 0, sampled.width, 0, 0, sampled.width, sampled.height)
        val out = IntArray(cols * rows)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                for (y in 0 until SAMPLES) {
                    for (x in 0 until SAMPLES) {
                        val c = px[(row * SAMPLES + y) * sampled.width + col * SAMPLES + x]
                        a += c ushr 24
                        r += c shr 16 and 0xFF
                        g += c shr 8 and 0xFF
                        b += c and 0xFF
                    }
                }
                val n = SAMPLES * SAMPLES
                out[row * cols + col] = (a / n shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
        return Bitmap.createBitmap(out, cols, rows, Bitmap.Config.ARGB_8888)
    }

    private fun outline(
        argb: Long,
        size: InkSize,
        scale: Float,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = size.width * scale * short
        strokeJoin = Paint.Join.ROUND
        color = argb.toInt()
    }

    private fun point(p: Pt) = p.x * frameW to p.y * frameH

    private fun rect(r: NormRect) = RectF(r.left * frameW, r.top * frameH, r.right * frameW, r.bottom * frameH)

    private companion object {
        const val HIGHLIGHTER_ALPHA = 0x66
        const val REDACT = 0xFF000000.toInt()
        const val HEAD_WIDTHS = 4f
        const val HEAD_MIN = 0.025f
        const val HEAD_ANGLE = 0.5f
        const val HANDLE_DP = 8f
        const val SAMPLES = 4
    }
}
