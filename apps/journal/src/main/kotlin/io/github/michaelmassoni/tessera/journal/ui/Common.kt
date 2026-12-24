package io.github.michaelmassoni.tessera.journal.ui

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.journal.R
import io.github.michaelmassoni.tessera.journal.engine.Mood
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import io.github.michaelmassoni.tessera.core.design.R as DesignR

@get:StringRes
internal val Mood.label: Int
    get() =
        when (this) {
            Mood.Awful -> R.string.mood_awful
            Mood.Bad -> R.string.mood_bad
            Mood.Okay -> R.string.mood_okay
            Mood.Good -> R.string.mood_good
            Mood.Great -> R.string.mood_great
        }

@get:DrawableRes
internal val Mood.face: Int
    get() =
        when (this) {
            Mood.Awful -> R.drawable.ic_mood_awful
            Mood.Bad -> R.drawable.ic_mood_bad
            Mood.Okay -> R.drawable.ic_mood_okay
            Mood.Good -> R.drawable.ic_mood_good
            Mood.Great -> R.drawable.ic_mood_great
        }

/**
 * The container, and what's drawn on it: tertiary for the bad moods, secondary for Okay, primary for
 * the good ones. Always a pair as the theme made it, never a blend of two: in some wallpapers' dark
 * themes one container is light and the other dark, and halfway the face can't be seen.
 */
internal fun Mood.colors(scheme: ColorScheme): Pair<Color, Color> =
    when (this) {
        Mood.Awful, Mood.Bad -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        Mood.Okay -> scheme.secondaryContainer to scheme.onSecondaryContainer
        Mood.Good, Mood.Great -> scheme.primaryContainer to scheme.onPrimaryContainer
    }

@Composable
internal fun locale(): Locale = LocalConfiguration.current.locales[0]

/** [date] in full: "Tuesday, December 22, 2026". */
@Composable
internal fun fullDate(date: LocalDate): String {
    val locale = locale()
    return remember(date, locale) { date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)) }
}

/** [date] in the parts of [skeleton], ordered as the locale does. */
@Composable
internal fun formatDate(
    date: LocalDate,
    skeleton: String,
): String {
    val locale = locale()
    return remember(date, skeleton, locale) {
        date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale))
    }
}

/** "December 2026". */
@Composable
internal fun monthName(month: YearMonth): String = formatDate(month.atDay(1), "LLLLyyyy")

/**
 * The journal's photo [name], read at the width shown. Until it's read, and if it's gone, a plain
 * box. [description] is null where something around it says what it is.
 */
@Composable
internal fun JournalPhoto(
    name: String,
    actions: JournalActions,
    description: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth.coerceAtLeast(1)
        val image by produceState<ImageBitmap?>(null, name, width) { value = actions.photo(name, width) }
        val shown = image
        if (shown == null) {
            if (contentScale == ContentScale.Crop) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest))
            }
        } else {
            Image(shown, contentDescription = description, contentScale = contentScale, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    content: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (text != null) {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        content()
    }
}

/** The phone has lost the journal's key: only a backup brings it back. */
@Composable
internal fun UnreadableScreen(
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(
                DesignR.drawable.ic_lock,
                stringResource(R.string.unreadable_title),
                Modifier.weight(1f),
                stringResource(R.string.unreadable_text),
            )
            Button(onClick = onSettings, modifier = Modifier.padding(24.dp)) { Text(stringResource(R.string.settings)) }
        }
    }
}
