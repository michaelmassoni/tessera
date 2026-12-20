package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.Compared
import io.github.michaelmassoni.tessera.health.engine.CustomType
import io.github.michaelmassoni.tessera.health.engine.Dashboard
import io.github.michaelmassoni.tessera.health.engine.HabitProgress
import io.github.michaelmassoni.tessera.health.engine.Kind
import io.github.michaelmassoni.tessera.health.engine.Metric
import io.github.michaelmassoni.tessera.health.engine.Series
import io.github.michaelmassoni.tessera.health.engine.Summaries
import io.github.michaelmassoni.tessera.health.engine.TileGroup
import io.github.michaelmassoni.tessera.health.engine.TileSize
import io.github.michaelmassoni.tessera.health.engine.TileSpec
import java.time.LocalDate
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** A tile's colour family (docs/health.md, Tiles): from the theme, by kind. */
enum class Tone { Activity, Sleep, Body }

fun toneOf(key: String): Tone =
    when (metricOf(key)) {
        Metric.Steps, Metric.Distance, Metric.ActiveCalories, Metric.Exercise -> Tone.Activity
        Metric.Sleep -> Tone.Sleep
        null -> if (key == Dashboard.HABITS) Tone.Activity else Tone.Sleep
        else -> Tone.Body
    }

/** The tone's container, text on it, and its strong colour (rings, charts). */
data class ToneColors(
    val container: Color,
    val onContainer: Color,
    val accent: Color,
)

@Composable
fun Tone.colors(): ToneColors {
    val c = MaterialTheme.colorScheme
    return when (this) {
        Tone.Activity -> ToneColors(c.primaryContainer, c.onPrimaryContainer, c.primary)
        Tone.Sleep -> ToneColors(c.tertiaryContainer, c.onTertiaryContainer, c.tertiary)
        Tone.Body -> ToneColors(c.secondaryContainer, c.onSecondaryContainer, c.secondary)
    }
}

/** The container lightened toward the surface: the unfilled part of a tile that fills toward a goal. */
@Composable
private fun Color.faded(): Color = copy(alpha = 0.45f).compositeOver(MaterialTheme.colorScheme.surface)

/** What a tile shows, worked out once for any size. */
internal data class TileContent(
    val key: String,
    val name: String,
    val icon: Int,
    /** The value as shown ("6,240", "74.0 kg"), or "No data". */
    val value: String,
    /** The unit to draw smaller at the end of [value], if any. */
    val unit: String,
    val hasData: Boolean,
    /** Toward the goal, 0 to 1, for steps, sleep and habits; null otherwise. */
    val progress: Float?,
    /** "of 8,000". */
    val goal: String?,
    /** How it compares with the usual, or the reading's date when not today. */
    val note: String?,
    val trend: List<Double?>,
    val description: String,
)

/** Today's habits: those due or done today, and how many are done. */
internal fun habitsToday(state: HealthState): Pair<Int, Int> {
    val today =
        state.data.habits
            .filterNot { it.archived }
            .map {
                HabitProgress(it, state.data.checkIns, it.auto?.let { a -> state.series(a.metric).days }.orEmpty())
            }.filter { it.scheduled(state.today) || it.done(state.today) }
    return today.count { it.done(state.today) } to today.size
}

@Composable
internal fun tileContent(
    key: String,
    state: HealthState,
): TileContent {
    if (key == Dashboard.HABITS) {
        val (done, total) = habitsToday(state)
        val name = stringResource(R.string.habits)
        return TileContent(
            key = key,
            name = name,
            icon = DesignR.drawable.ic_check_circle,
            value = stringResource(R.string.habits_done, done, total),
            unit = "",
            hasData = total > 0,
            progress = if (total > 0) done.toFloat() / total else 0f,
            goal = null,
            note = null,
            trend = emptyList(),
            description = stringResource(R.string.habits_done_description, done, total),
        )
    }
    val metric = metricOf(key)
    val type: CustomType? = state.data.customOf(key)
    val series: Series = metric?.let { state.series(it) } ?: type?.let { state.data.customSeries(it.id) } ?: Series.Empty
    val name = metric?.let { metricName(it) } ?: type?.name.orEmpty()
    val latest = series.latest(state.today)
    val isToday = latest?.first == state.today
    // Totals are today's (workout minutes too: a day's sum, not a reading); the rest the latest,
    // with its date when not today.
    val daily = metric?.kind == Kind.Total || metric == Metric.Exercise
    val value =
        when {
            daily -> series.days[state.today]?.value ?: 0.0
            else -> latest?.second?.value
        }
    val valueText =
        when {
            value == null -> stringResource(R.string.no_data)
            metric == Metric.Steps -> number(value, 0)
            metric != null -> formatValue(metric, state.units, value, if (metric.paired) latest?.second?.second else null)
            type != null -> formatCustom(type, value)
            else -> ""
        }
    val unit =
        when {
            value == null -> ""
            metric == Metric.Steps -> ""
            metric != null && metric.kind != Kind.Duration -> unitLabel(metric, state.units)
            type?.scale == false -> type.unit
            else -> ""
        }
    val goal =
        when (metric) {
            Metric.Steps -> {
                state.data.prefs.stepGoal
                    .toDouble()
            }

            Metric.Sleep -> {
                state.data.prefs.sleepGoal / 60.0
            }

            else -> {
                null
            }
        }
    val progress = goal?.let { g -> if (isToday || daily) ((value ?: 0.0) / g).toFloat().coerceIn(0f, 1f) else 0f }
    val goalText =
        when (metric) {
            Metric.Steps -> {
                stringResource(
                    R.string.of_goal,
                    number(
                        state.data.prefs.stepGoal
                            .toDouble(),
                        0,
                    ),
                )
            }

            Metric.Sleep -> {
                stringResource(R.string.of_goal, formatHours(state.data.prefs.sleepGoal / 60.0))
            }

            else -> {
                null
            }
        }
    val usual = Summaries.usual(series.days, state.today)
    val compared =
        if (value != null && usual != null && (isToday || daily)) Summaries.compare(value, usual) else null
    val note =
        when (compared) {
            Compared.Above -> stringResource(R.string.above_usual)
            Compared.Below -> stringResource(R.string.below_usual)
            Compared.Usual -> stringResource(R.string.as_usual)
            null -> latest?.takeIf { !isToday && !daily }?.first?.format(shortDate)
        }
    return TileContent(
        key = key,
        name = name,
        icon = metric?.let { metricIcon(it) } ?: DesignR.drawable.ic_tune,
        value = valueText,
        unit = unit,
        hasData = value != null,
        progress = progress,
        goal = goalText,
        note = note,
        trend = (13L downTo 0).map { series.days[state.today.minusDays(it)]?.value },
        description = listOfNotNull(name, valueText, goalText, note).joinToString(", "),
    )
}

/** Keys that could be on Today: what Health may read, custom measurements and habits. */
internal fun existingTiles(state: HealthState): Set<String> =
    state.readable.map { it.key }.toSet() + state.data.customTypes.map { it.key } + Dashboard.HABITS

/**
 * The default order of what has data: steps whenever Health may read them, other metrics with data
 * in the last 30 days, every custom measurement.
 */
internal fun tilesWithData(state: HealthState): List<String> {
    val recent: LocalDate = state.today.minusDays(30)
    val metrics =
        Metric.entries.filter { m ->
            m in state.readable && (
                m == Metric.Steps ||
                    state
                        .series(m)
                        .days.keys
                        .any { it >= recent }
            )
        }
    return metrics.map { it.key } + state.data.customTypes.map { it.key }
}

internal fun shownTiles(state: HealthState): List<TileSpec> =
    Dashboard.tiles(existingTiles(state), tilesWithData(state), state.data.prefs.dashboard, state.data.prefs.hidden)

@Composable
internal fun TileGroupView(
    group: TileGroup,
    tile: @Composable (TileSpec, Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (group) {
        is TileGroup.Wide -> {
            tile(group.tile, modifier.fillMaxWidth())
        }

        is TileGroup.Pair -> {
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.tiles.forEach { tile(it, Modifier.weight(1f)) }
                if (group.tiles.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        is TileGroup.Ring -> {
            Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tile(group.ring, Modifier.weight(1f).fillMaxHeight().heightIn(min = 200.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.side.forEach { side ->
                        tile(
                            side,
                            if (side.size ==
                                TileSize.Ring
                            ) {
                                Modifier.fillMaxWidth().heightIn(min = 200.dp)
                            } else {
                                Modifier.fillMaxWidth()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A tile at its size. */
@Composable
internal fun TileView(
    spec: TileSpec,
    state: HealthState,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val content = tileContent(spec.key, state)
    when (spec.size) {
        TileSize.Ring -> RingTile(content, onClick, modifier, actions)
        TileSize.Small -> SmallTile(content, onClick, modifier, actions)
        TileSize.Wide -> WideTile(content, onClick, modifier, actions)
    }
}

@Composable
internal fun sizeName(size: TileSize): String =
    stringResource(
        when (size) {
            TileSize.Ring -> R.string.size_ring
            TileSize.Small -> R.string.size_small
            TileSize.Wide -> R.string.size_wide
        },
    )

private fun Modifier.tileSemantics(
    description: String,
    button: Boolean,
    actions: List<CustomAccessibilityAction>,
) = clearAndSetSemantics {
    contentDescription = description
    if (button) role = Role.Button
    if (actions.isNotEmpty()) customActions = actions
}

/** The icon in a circle that starts a small tile. */
@Composable
private fun IconBadge(
    icon: Int,
    tint: Color,
) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = tint)
    }
}

/** A pill: icon, name and value; it fills toward the goal where there is one. A unit longer than three
 * letters ("mmHg", "kcal") is left off, as Google Health does, so the value fits half a phone. */
@Composable
internal fun SmallTile(
    content: TileContent,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val tone = toneOf(content.key).colors()
    val empty = !content.hasData
    val container = if (empty) MaterialTheme.colorScheme.surfaceContainerHigh else tone.container
    val onContainer = if (empty) MaterialTheme.colorScheme.onSurface else tone.onContainer
    val progress = content.progress?.takeIf { !empty }
    val base = if (progress != null) container.faded() else container
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = MaterialTheme.shapes.extraLarge,
        color = base,
        contentColor = onContainer,
        modifier = modifier.heightIn(min = 72.dp).tileSemantics(content.description, onClick != null, actions),
    ) {
        Row(
            Modifier
                .drawBehind { if (progress != null) drawRect(container, size = size.copy(width = size.width * progress)) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(content.icon, if (empty) MaterialTheme.colorScheme.onSurfaceVariant else tone.accent)
            Column(Modifier.padding(start = 12.dp)) {
                Text(content.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    valueText(
                        if (content.unit.length >
                            3
                        ) {
                            content.copy(value = content.value.removeSuffix(content.unit).trim(), unit = "")
                        } else {
                            content
                        },
                    ),
                    style = if (empty) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A large ring toward the goal, with the value inside it. */
@Composable
internal fun RingTile(
    content: TileContent,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val tone = toneOf(content.key).colors()
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = MaterialTheme.shapes.extraLarge,
        color = tone.container.faded(),
        contentColor = tone.onContainer,
        modifier = modifier.tileSemantics(content.description, onClick != null, actions),
    ) {
        Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { content.progress ?: 0f },
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                color = tone.accent,
                trackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                strokeWidth = 16.dp,
                strokeCap = StrokeCap.Round,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
                Text(content.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    content.value,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                content.goal?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The full width: the value, how it compares with the usual, and the last 14 days. */
@Composable
internal fun WideTile(
    content: TileContent,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
) {
    val tone = toneOf(content.key).colors()
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().tileSemantics(content.description, onClick != null, actions),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(content.icon), null, Modifier.size(20.dp), tint = tone.accent)
                    Text(
                        content.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Text(
                    valueText(content),
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                content.note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (content.trend.count { it != null } >= 2) {
                Sparkline(content.trend, Modifier.weight(1f).height(48.dp).padding(start = 16.dp), tone.accent)
            }
        }
    }
}

/** The value with its unit drawn smaller, so "119/79 mmHg" fits. */
@Composable
private fun valueText(content: TileContent) =
    buildAnnotatedString {
        val text = content.value
        val unit = content.unit
        if (unit.isNotEmpty() && text.endsWith(unit) && text.length > unit.length) {
            append(text.dropLast(unit.length))
            withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleSmall.fontSize)) { append(unit) }
        } else {
            append(text)
        }
    }
