package io.github.michaelmassoni.tessera.messages.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.michaelmassoni.tessera.messages.R
import io.github.michaelmassoni.tessera.messages.engine.Ago
import io.github.michaelmassoni.tessera.messages.engine.Stamps
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import io.github.michaelmassoni.tessera.core.design.Avatar as PhotoAvatar
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A conversation's picture: the contact's photo, or their initials (a person icon for a number with
 * no contact, a group icon for a group) on a colour that stays with them. [name] is null when the
 * address isn't a contact; [key] (the address) picks the colour.
 */
@Composable
internal fun Avatar(
    name: String?,
    key: String,
    modifier: Modifier = Modifier,
    group: Boolean = false,
    // The contact's photo (thumbnail URI), shown instead of the initials.
    photo: String? = null,
    size: Dp = 40.dp,
) {
    if (!group) {
        PhotoAvatar(name, key = key, photoUri = photo, modifier = modifier, size = size)
        return
    }
    Box(modifier.size(size).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(DesignR.drawable.ic_group),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

/**
 * The current time, for "36 min" and the like; previews pin it so their screenshots stay the same.
 * A clock rather than a parameter: every screen that shows a time would pass it down only for previews.
 */
@Suppress("ComposeCompositionLocalUsage")
internal val LocalNow = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

/** A conversation's time in the list: "Now", "36 min", "13:07", "Fri", "Nov 19" or "19/11/2025". */
internal fun listTime(
    context: Context,
    at: Long,
    now: Long,
    locale: Locale,
): String =
    when (val ago = Stamps.ago(at, now, ZoneId.systemDefault())) {
        Ago.Now -> {
            context.getString(R.string.time_now)
        }

        is Ago.Minutes -> {
            context.resources.getQuantityString(R.plurals.time_minutes, ago.minutes, ago.minutes)
        }

        Ago.Today -> {
            DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
        }

        Ago.Yesterday, Ago.ThisWeek -> {
            zoned(at).format(DateTimeFormatter.ofPattern("EEE", locale))
        }

        Ago.ThisYear -> {
            DateUtils.formatDateTime(
                context,
                at,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
            )
        }

        Ago.Older -> {
            DateUtils.formatDateTime(
                context,
                at,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_SHOW_YEAR,
            )
        }
    }

/** A conversation's time header: "Today • 13:07", "Monday • 12:11", "Nov 19 • 11:50", "Nov 19, 2025 • 11:50". */
internal fun headerTime(
    context: Context,
    at: Long,
    now: Long,
    locale: Locale,
): String {
    val time = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
    val day =
        when (Stamps.ago(at, now, ZoneId.systemDefault())) {
            Ago.Now, is Ago.Minutes, Ago.Today -> {
                context.getString(R.string.time_today)
            }

            Ago.Yesterday -> {
                context.getString(R.string.time_yesterday)
            }

            Ago.ThisWeek -> {
                zoned(at).format(DateTimeFormatter.ofPattern("EEEE", locale))
            }

            Ago.ThisYear -> {
                DateUtils.formatDateTime(
                    context,
                    at,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
                )
            }

            Ago.Older -> {
                DateUtils.formatDateTime(
                    context,
                    at,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR,
                )
            }
        }
    return context.getString(R.string.header_time, day, time)
}

private fun zoned(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())

/**
 * The page's content on a sheet with rounded top corners, over the tinted top bar: the look of the
 * list and the conversation.
 */
@Composable
internal fun Sheet(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner),
        modifier = modifier,
    ) { Column(content = content) }
}

private val SheetCorner = 28.dp

/** A tinted card with a message and one action, above the conversation list. */
@Composable
internal fun Notice(
    text: String,
    action: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}

/** Shown for actions Android only allows the default SMS app. */
@Composable
internal fun NeedsDefaultDialog(
    onDismiss: () -> Unit,
    onMakeDefault: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.needs_default_title)) },
        text = { Text(stringResource(R.string.needs_default_text)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onMakeDefault()
            }) { Text(stringResource(R.string.set_default)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun ConfirmDialog(
    title: String,
    text: String?,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Names, snippets and message text: body text without the extra letter spacing, closer to how messages are written. */
@Composable
internal fun messageText(): TextStyle = MaterialTheme.typography.bodyLarge.copy(letterSpacing = 0.sp)
