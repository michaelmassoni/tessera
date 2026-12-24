package io.github.michaelmassoni.tessera.journal.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Entry
import io.github.michaelmassoni.tessera.journal.engine.Streak
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.TextStyle
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * On top of the timeline: the streak and the last seven days, and, until today has a page, the five
 * faces, so one tap is enough. [streak] is null when streaks are turned off.
 */
@Composable
internal fun TodayCard(
    entries: Map<LocalDate, Entry>,
    today: LocalDate,
    streak: Streak?,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val page = entries[today]
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (streak != null) {
                StreakHeader(streak, Modifier.padding(horizontal = 16.dp))
                Row(Modifier.padding(horizontal = 4.dp)) {
                    Streak.week(today).forEach { WeekDay(it, entries[it], it == today, actions, Modifier.weight(1f)) }
                }
            }
            if (page == null) {
                CheckIn(today, actions, Modifier.padding(horizontal = 16.dp))
            } else if (page.text.isBlank()) {
                TextButton(onClick = actions::writeToday, modifier = Modifier.padding(horizontal = 12.dp).align(Alignment.End)) {
                    Text(stringResource(R.string.add_words))
                }
            }
        }
    }
}

/** "How was today?" and the faces: choosing one starts today's page. */
@Composable
internal fun CheckIn(
    today: LocalDate,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.check_in), style = MaterialTheme.typography.titleMedium)
        MoodPicker(mood = null, onPick = { actions.setMood(today, it) })
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreakHeader(
    streak: Streak,
    modifier: Modifier = Modifier,
) {
    // Remembered while a day is open over the timeline, so the number goes up where it's seen.
    var shown by rememberSaveable { mutableIntStateOf(streak.current) }
    val scale = remember { Animatable(1f) }
    val haptics = LocalHapticFeedback.current
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(streak.current) {
        val up = streak.current > shown
        if (up) delay(ARRIVE_MS)
        shown = streak.current
        if (up) {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring)
        }
    }
    val scheme = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = (if (streak.milestone != null) MaterialShapes.SoftBurst else MaterialShapes.Cookie9Sided).toShape(),
            color = if (streak.writtenToday) scheme.primary else scheme.secondaryContainer,
            contentColor = if (streak.writtenToday) scheme.onPrimary else scheme.onSecondaryContainer,
            // The title says the number.
            modifier =
                Modifier
                    .size(72.dp)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }.clearAndSetSemantics {},
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(shown, label = "streak") { days ->
                    if (days == 0) {
                        // An invitation, not a zero.
                        Icon(painterResource(DesignR.drawable.ic_edit), contentDescription = null)
                    } else {
                        Text(
                            "$days",
                            style = if (days < 100) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                if (streak.current == 0) {
                    stringResource(R.string.streak_none)
                } else {
                    pluralStringResource(R.plurals.streak_days, streak.current, streak.current)
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(streakLine(streak), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** What to say below the streak. It never scolds: a missed day is allowed, and an ended streak is a new start. */
@Composable
private fun streakLine(streak: Streak): String {
    val longest = pluralStringResource(R.plurals.streak_longest, streak.longest, streak.longest)
    return when {
        streak.current == 0 -> if (streak.longest > 1) longest else stringResource(R.string.streak_start)
        streak.milestone != null -> pluralStringResource(R.plurals.streak_milestone, streak.current, streak.current)
        streak.atRisk -> stringResource(R.string.streak_at_risk)
        !streak.writtenToday -> stringResource(R.string.streak_open)
        streak.current == 1 -> stringResource(R.string.streak_first)
        streak.current == streak.longest -> stringResource(R.string.streak_record)
        else -> longest
    }
}

/** One of the last seven days; tapping it opens its page, so a missed one can be filled in. */
@Composable
private fun WeekDay(
    date: LocalDate,
    entry: Entry?,
    isToday: Boolean,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) =
        when {
            entry == null -> Color.Transparent to scheme.onSurfaceVariant
            else -> entry.mood?.colors(scheme) ?: (scheme.primaryContainer to scheme.onPrimaryContainer)
        }
    val description = stringResource(if (entry == null) R.string.day_not_written else R.string.day_written, fullDate(date))
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button) { actions.open(Page.Day(date)) }
            .semantics { contentDescription = description }
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            date.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale()),
            style = MaterialTheme.typography.labelMedium,
            color = if (isToday) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Surface(
            shape = CircleShape,
            color = container,
            contentColor = content,
            border =
                if (entry ==
                    null
                ) {
                    BorderStroke(if (isToday) 2.dp else 1.dp, if (isToday) scheme.primary else scheme.outline)
                } else {
                    null
                },
            modifier = Modifier.size(32.dp),
        ) {
            if (entry != null) {
                Icon(
                    painterResource(entry.mood?.face ?: DesignR.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.padding(6.dp),
                )
            }
        }
    }
}

/** Once there's a page: offers the daily reminder, which is off at first. [time] is when it would come. */
@Composable
internal fun ReminderOffer(
    time: String,
    actions: JournalActions,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.offer_reminder), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.offer_reminder_text, time),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { actions.answerReminder(false) }) { Text(stringResource(R.string.not_now)) }
                FilledTonalButton(onClick = { actions.answerReminder(true) }) { Text(stringResource(R.string.remind_me)) }
            }
        }
    }
}

/** Long enough for the page over the timeline to have slid away. */
private const val ARRIVE_MS = 350L
