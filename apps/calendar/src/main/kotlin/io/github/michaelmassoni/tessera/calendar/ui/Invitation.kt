package io.github.michaelmassoni.tessera.calendar.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.calendar.R
import io.github.michaelmassoni.tessera.calendar.engine.Answer
import io.github.michaelmassoni.tessera.calendar.engine.Guest
import io.github.michaelmassoni.tessera.calendar.engine.Guests
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** How many guests show before the list has to be opened. */
private const val FEW = 4

private fun Answer.label() =
    when (this) {
        Answer.Yes -> R.string.answer_yes
        Answer.Maybe -> R.string.answer_maybe
        Answer.No -> R.string.answer_no
    }

/** Who's invited and what they answered, and the person's own answer if they're a guest. */
@Composable
internal fun Invitation(
    guests: Guests,
    writable: Boolean,
    repeating: Boolean,
    /** Whether the server tells the organiser; null when it isn't known. */
    sendsAnswers: Boolean?,
    onAnswer: (Answer) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        if (guests.canAnswer && writable) MyAnswer(guests.me?.answer, repeating, sendsAnswers, onAnswer)
        var open by rememberSaveable { mutableStateOf(guests.list.size <= FEW) }
        val leading: @Composable () -> Unit = { Icon(painterResource(DesignR.drawable.ic_group), contentDescription = null) }
        val title = pluralStringResource(R.plurals.guests, guests.list.size, guests.list.size)
        ListItem(
            onClick = { open = !open },
            leadingContent = leading,
            supportingContent = { Text(tally(guests.list)) },
        ) { Text(title) }
        if (open) guests.list.forEach { GuestRow(it, me = it == guests.me) }
    }
}

@Composable
private fun MyAnswer(
    answer: Answer?,
    repeating: Boolean,
    sendsAnswers: Boolean?,
    onAnswer: (Answer) -> Unit,
) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(if (repeating) R.string.going_series else R.string.going),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Answer.entries.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = option == answer,
                    onClick = { if (option != answer) onAnswer(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, Answer.entries.size),
                ) { Text(stringResource(option.label())) }
            }
        }
        if (sendsAnswers == false) {
            Text(
                stringResource(R.string.answer_not_sent),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Yes: 2, Maybe: 1, Waiting: 1". */
@Composable
private fun tally(guests: List<Guest>): String {
    val counts =
        listOf(
            R.string.guests_yes to guests.count { it.answer == Answer.Yes || (it.organizer && it.answer == null) },
            R.string.guests_maybe to guests.count { it.answer == Answer.Maybe },
            R.string.guests_no to guests.count { it.answer == Answer.No },
            R.string.guests_waiting to guests.count { it.answer == null && !it.organizer },
        )
    return counts.filter { it.second > 0 }.map { (text, n) -> stringResource(text, n) }.joinToString(", ")
}

@Composable
private fun GuestRow(
    guest: Guest,
    me: Boolean,
) {
    val name = guest.name.ifBlank { guest.email }
    val facts =
        listOfNotNull(
            if (guest.organizer) stringResource(R.string.guest_organizer) else null,
            if (guest.optional) stringResource(R.string.guest_optional) else null,
            when {
                guest.answer != null -> stringResource(guest.answer.label())
                guest.organizer -> null
                else -> stringResource(R.string.guest_waiting)
            },
        )
    ListItem(
        supportingContent = { Text(facts.joinToString(" · ")) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.padding(start = 40.dp),
    ) { Text(if (me) stringResource(R.string.guest_me, name) else name) }
}

private val previewMe = Guest("sam@example.org", "Sam Lee")
private val previewGuests =
    listOf(
        Guest("ana@example.org", "Ana Costa", organizer = true, answer = Answer.Yes),
        Guest("kofi@example.org", "Kofi Mensah", answer = Answer.No),
        Guest("li@example.org", optional = true, answer = Answer.Maybe),
        previewMe,
    )

@TesseraPreviews
@Composable
private fun InvitationPreview() {
    TesseraTheme(dynamicColor = false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Invitation(
                Guests(previewGuests, previewMe),
                writable = true,
                repeating = false,
                sendsAnswers = false,
                onAnswer = {},
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}
