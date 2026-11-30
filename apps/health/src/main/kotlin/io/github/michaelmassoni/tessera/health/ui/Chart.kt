package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.engine.Bucket
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Bars for totals and sleep; a line with points for readings (with a range band, and a second line for diastolic). */
enum class ChartStyle { Bars, Line }

/**
 * A chart of [buckets], drawn with the theme's colours. [description] is what TalkBack reads (the
 * period's average and range); the record list under it carries the values as text.
 */
@Composable
fun Chart(
    buckets: List<Bucket>,
    style: ChartStyle,
    description: String,
    modifier: Modifier = Modifier,
    /** A goal drawn as a dashed line (steps, sleep). */
    goal: Double? = null,
    monthly: Boolean = false,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val outline = MaterialTheme.colorScheme.outlineVariant
    Column(modifier) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .semantics { contentDescription = description },
        ) {
            val values = buckets.flatMap { listOfNotNull(it.max, it.value, it.second, it.min) } + listOfNotNull(goal)
            if (values.isEmpty()) return@Canvas
            val top = values.max()
            val bottom = if (style == ChartStyle.Bars) 0.0 else values.min()
            val span = (top - bottom).takeIf { it > 0 } ?: 1.0
            // Readings get a little room above and below so points aren't on the edge.
            val lo = if (style == ChartStyle.Line) bottom - span * 0.1 else bottom
            val hi = top + span * 0.1

            fun y(v: Double) = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
            val slot = size.width / buckets.size
            drawLine(outline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            when (style) {
                ChartStyle.Bars -> {
                    val width = (slot * 0.6f).coerceAtMost(24.dp.toPx())
                    buckets.forEachIndexed { i, b ->
                        val x = slot * i + (slot - width) / 2
                        val v = b.value ?: return@forEachIndexed
                        val yTop = y(v)
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(x, yTop),
                            size = Size(width, size.height - yTop),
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
                    line(buckets, slot, ::y, primary) { it.value }
                    line(buckets, slot, ::y, secondary) { it.second }
                }
            }
            goal?.let {
                drawLine(
                    color = outline,
                    start = Offset(0f, y(it)),
                    end = Offset(size.width, y(it)),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                )
            }
        }
        if (buckets.isNotEmpty()) {
            val format = DateTimeFormatter.ofPattern(if (monthly) "MMM" else "d MMM")
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    buckets.first().start.format(format),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    buckets.last().start.format(format),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
) {
    val color = MaterialTheme.colorScheme.primary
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
