package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.engine.Axes
import io.github.michaelmassoni.tessera.health.engine.Bucket
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Bars for totals, sleep and workouts; a line with points for readings (with a range band, and a second line for diastolic). */
enum class ChartStyle { Bars, Line }

/**
 * A chart of [buckets] in [color], with value labels on the right ([tick] formats them) and
 * [labels] under the buckets they name. [description] is what TalkBack reads (the period's average
 * and range); the record list under it carries the values as text.
 */
@Composable
fun Chart(
    buckets: List<Bucket>,
    style: ChartStyle,
    description: String,
    color: Color,
    tick: (Double) -> String,
    labels: Map<Int, String>,
    modifier: Modifier = Modifier,
    /** A goal drawn as a dashed line (steps, sleep). */
    goal: Double? = null,
    rounds: List<Double> = listOf(1.0, 2.0, 2.5, 5.0),
) {
    val secondary = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val outline = MaterialTheme.colorScheme.outlineVariant
    val textStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val values = buckets.flatMap { listOfNotNull(it.max, it.value, it.second, it.min) } + listOfNotNull(goal)
    val axis = Axes.of(values, fromZero = style == ChartStyle.Bars, rounds = rounds)
    val tickTexts = axis.ticks.map { tick(it) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(220.dp)
            .semantics { contentDescription = description },
    ) {
        val measured = tickTexts.map { measurer.measure(it, textStyle) }
        val gutter = (measured.maxOfOrNull { it.size.width } ?: 0) + 8.dp.toPx()
        val labelHeight = measurer.measure("0", textStyle).size.height + 6.dp.toPx()
        val plotWidth = size.width - gutter
        val plotHeight = size.height - labelHeight
        val top = 8.dp.toPx()

        fun y(v: Double) = (top + (plotHeight - top) * (1 - (v - axis.min) / (axis.max - axis.min))).toFloat()

        // Gridlines and their values on the right.
        axis.ticks.forEachIndexed { i, t ->
            val ty = y(t)
            drawLine(outline, Offset(0f, ty), Offset(plotWidth, ty), if (i == 0) 1.dp.toPx() else 0.5.dp.toPx())
            val m = measured[i]
            drawText(m, topLeft = Offset(plotWidth + 8.dp.toPx(), (ty - m.size.height / 2f).coerceIn(0f, size.height - m.size.height)))
        }
        if (buckets.isEmpty()) return@Canvas
        val slot = plotWidth / buckets.size
        when (style) {
            ChartStyle.Bars -> {
                val width = (slot * 0.6f).coerceAtMost(24.dp.toPx())
                buckets.forEachIndexed { i, b ->
                    val x = slot * i + (slot - width) / 2
                    val v = b.value ?: return@forEachIndexed
                    val yTop = y(v)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, yTop),
                        size = Size(width, plotHeight - yTop),
                        cornerRadius = CornerRadius(width / 2, width / 2),
                    )
                }
            }

            ChartStyle.Line -> {
                buckets.forEachIndexed { i, b ->
                    val min = b.min
                    val max = b.max
                    if (min != null && max != null && max > min) {
                        val cx = slot * i + slot / 2
                        drawLine(track, Offset(cx, y(max)), Offset(cx, y(min)), 6.dp.toPx(), StrokeCap.Round)
                    }
                }
                line(buckets, slot, ::y, color) { it.value }
                line(buckets, slot, ::y, secondary) { it.second }
            }
        }
        goal?.let {
            drawLine(
                color = outline,
                start = Offset(0f, y(it)),
                end = Offset(plotWidth, y(it)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
            )
        }
        // Date or hour labels under their buckets, kept inside the plot.
        labels.forEach { (i, text) ->
            val m = measurer.measure(text, textStyle)
            val cx = slot * i + slot / 2
            val x = (cx - m.size.width / 2f).coerceIn(0f, (plotWidth - m.size.width).coerceAtLeast(0f))
            drawText(m, topLeft = Offset(x, plotHeight + 6.dp.toPx()))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.line(
    buckets: List<Bucket>,
    slot: Float,
    y: (Double) -> Float,
    color: Color,
    value: (Bucket) -> Double?,
) {
    val points = buckets.mapIndexedNotNull { i, b -> value(b)?.let { Offset(slot * i + slot / 2, y(it)) } }
    if (points.isEmpty()) return
    if (points.size > 1) {
        val path =
            Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
    points.forEach { drawCircle(color, 4.dp.toPx(), it) }
}

/** A small line of the last days' values, for a tile. */
@Composable
fun Sparkline(
    values: List<Double?>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Canvas(modifier) {
        val present = values.filterNotNull()
        if (present.size < 2) return@Canvas
        val lo = present.min()
        val hi = present.max()
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val step = size.width / (values.size - 1).coerceAtLeast(1)
        val points = values.mapIndexedNotNull { i, v -> v?.let { Offset(step * i, (size.height * (1 - (it - lo) / span)).toFloat()) } }
        val path =
            Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** A date as the locale writes it, short ("1 Dec 2026"). */
val shortDate: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
