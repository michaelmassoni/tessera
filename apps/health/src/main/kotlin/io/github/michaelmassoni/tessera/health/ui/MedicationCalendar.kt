package io.github.michaelmassoni.tessera.health.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.DayState
import io.github.michaelmassoni.tessera.health.engine.Medication
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.Repeat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A month of [medication], each day marked by a symbol as well as a colour, with a key of the
 * symbols shown. A day up to today with doses opens through [onDay].
 */
@Composable
internal fun MedicationCalendar(
    medication: Medication,
    data: MedicationData,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Months back from this one, so it survives being saved.
    var back by rememberSaveable { mutableStateOf(0L) }
    val locale = LocalConfiguration.current.locales[0]
    val month = YearMonth.from(today).minusMonths(back)
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val states = (1..month.lengthOfMonth()).associate { month.atDay(it).let { date -> date to data.state(medication, date, today) } }

    // Any day of a medication taken as needed opens, to add a dose.
    fun addable(date: LocalDate): Boolean {
        val day = date.toEpochDay()
        return medication.planOn(day).repeat == Repeat.AsNeeded && medication.courses.any { day in it }
    }
    Column(modifier.widthIn(max = 560.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            val start = medication.courses.minOfOrNull { it.start }?.let(LocalDate::ofEpochDay) ?: today
            IconButton(onClick = { back++ }, enabled = month > YearMonth.from(start)) {
                Icon(painterResource(DesignR.drawable.ic_chevron_left), stringResource(R.string.previous_month))
            }
            IconButton(onClick = { back-- }, enabled = back > 0) {
                Icon(painterResource(DesignR.drawable.ic_chevron_right), stringResource(R.string.next_month))
            }
        }
        // Each day says its own date, so the weekday letters are for the eye.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            (0L..6).forEach {
                Text(
                    firstDay.plus(it).getDisplayName(TextStyle.NARROW, locale),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        val lead = Math.floorMod(month.atDay(1).dayOfWeek.value - firstDay.value, 7)
        val cells = List(lead) { null } + states.toList()
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    Box(Modifier.weight(1f)) { cell?.let { (date, state) -> DayCell(date, state, today, addable(date), onDay) } }
                }
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            DayState.entries.filter { it != DayState.Off && it in states.values }.forEach { state ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayMark(state)
                    Text(stringResource(stateName(state)), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    state: DayState,
    today: LocalDate,
    addable: Boolean,
    onDay: (LocalDate) -> Unit,
) {
    val name = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    val label = if (state == DayState.Off) name else name + ", " + stringResource(stateName(state))
    val opens = (state != DayState.Off || addable) && !date.isAfter(today)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(MaterialTheme.shapes.medium)
                .then(if (opens) Modifier.clickable(role = Role.Button) { onDay(date) } else Modifier)
                .clearSemanticsWith(label, opens)
                .padding(vertical = 4.dp),
    ) {
        Text(
            date.dayOfMonth.toString(),
            style = if (date == today) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelMedium,
            color = if (date == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        // Days to come are left plain: the plan above says when they are.
        if (state != DayState.Off && !date.isAfter(today)) DayMark(state)
    }
}

/** The cell's one label, in place of its number and symbol; a day that opens keeps its click. */
private fun Modifier.clearSemanticsWith(
    label: String,
    opens: Boolean,
): Modifier =
    if (opens) {
        semantics(mergeDescendants = true) { contentDescription = label }
    } else {
        clearAndSetSemantics {
            contentDescription =
                label
        }
    }

@Composable
private fun DayMark(state: DayState) {
    val colors = MaterialTheme.colorScheme
    val (container, content) =
        when (state) {
            DayState.Taken -> colors.primary to colors.onPrimary
            DayState.Partly -> colors.primaryContainer to colors.onPrimaryContainer
            DayState.Skipped -> colors.surfaceContainerHighest to colors.onSurfaceVariant
            DayState.Missed -> colors.errorContainer to colors.onErrorContainer
            else -> Color.Transparent to colors.onSurfaceVariant
        }
    val icon =
        when (state) {
            DayState.Taken -> DesignR.drawable.ic_check
            DayState.Partly -> R.drawable.ic_remove
            DayState.Skipped -> DesignR.drawable.ic_block
            DayState.Missed -> DesignR.drawable.ic_close
            else -> null
        }
    Box(
        Modifier
            .size(24.dp)
            .background(container, CircleShape)
            .then(
                when (state) {
                    DayState.Due -> Modifier.border(2.dp, colors.primary, CircleShape)
                    DayState.NoRecord -> Modifier.border(1.dp, colors.outline, CircleShape)
                    else -> Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(16.dp), tint = content)
    }
}

private fun stateName(state: DayState): Int =
    when (state) {
        DayState.Taken -> R.string.day_taken
        DayState.Partly -> R.string.day_partly
        DayState.Skipped -> R.string.day_skipped
        DayState.Missed -> R.string.day_missed
        DayState.NoRecord -> R.string.day_no_record
        DayState.Due, DayState.Off -> R.string.day_due
    }
