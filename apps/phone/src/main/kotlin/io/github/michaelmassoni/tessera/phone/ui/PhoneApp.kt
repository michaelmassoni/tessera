package io.github.michaelmassoni.tessera.phone.ui

import android.content.ClipData
import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.michaelmassoni.tessera.core.design.Avatar
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.core.design.TesseraSearchTopBar
import io.github.michaelmassoni.tessera.core.design.keyboardVisible
import io.github.michaelmassoni.tessera.phone.R
import io.github.michaelmassoni.tessera.phone.data.ContactNumber
import io.github.michaelmassoni.tessera.phone.engine.CallEntry
import io.github.michaelmassoni.tessera.phone.engine.CallGroup
import io.github.michaelmassoni.tessera.phone.engine.CallType
import io.github.michaelmassoni.tessera.phone.engine.ContactSections
import io.github.michaelmassoni.tessera.phone.engine.Dialpad
import io.github.michaelmassoni.tessera.phone.engine.DurationUnit
import io.github.michaelmassoni.tessera.phone.engine.NumberMatch
import io.github.michaelmassoni.tessera.phone.engine.RecentFilter
import io.github.michaelmassoni.tessera.phone.engine.RecentSection
import io.github.michaelmassoni.tessera.phone.engine.RecentTime
import io.github.michaelmassoni.tessera.phone.engine.RecentTimeStyle
import io.github.michaelmassoni.tessera.phone.engine.RecentsFilter
import io.github.michaelmassoni.tessera.phone.engine.SpamNumbers
import io.github.michaelmassoni.tessera.phone.engine.T9
import io.github.michaelmassoni.tessera.phone.engine.callDuration
import io.github.michaelmassoni.tessera.phone.engine.numberKey
import kotlinx.coroutines.launch
import java.time.ZoneId
import io.github.michaelmassoni.tessera.core.design.R as DesignR

data class PhoneState(
    val loaded: Boolean = false,
    /** Home's recent calls: New (missed calls not seen yet), then Older. */
    val recents: List<Pair<RecentSection, List<CallGroup>>> = emptyList(),
    val numbers: List<ContactNumber> = emptyList(),
    val isDefault: Boolean = false,
    val hasPermissions: Boolean = true,
    /** The raw call log, newest first, for a number's call history. */
    val calls: List<CallEntry> = emptyList(),
    val blocked: List<String> = emptyList(),
    /** Only the default phone app can block numbers. */
    val canBlock: Boolean = false,
    /** Where unknown numbers are from ("Melbourne"), by number as the call log has it. */
    val locations: Map<String, String> = emptyMap(),
    /** Numbers reported as spam, in E.164. */
    val reported: Set<String> = emptySet(),
    /** The phone's country ("AU"), for matching numbers. */
    val home: String = "",
)

fun PhoneState.isSpam(number: String) = SpamNumbers.isReported(number, reported, home)

interface PhoneActions {
    fun call(number: String)

    /** Calls the SIM's voicemail (a long press on 1). */
    fun callVoicemail() = Unit

    fun copy(number: String)

    fun message(number: String)

    fun createContact(number: String)

    fun addToContact(number: String)

    fun viewContact(contact: ContactNumber)

    fun delete(ids: List<Long>)

    fun block(number: String)

    fun unblock(number: String)

    /** Labels [number] "Suspected spam" from now on (on this phone only), or stops. */
    fun reportSpam(
        number: String,
        spam: Boolean,
    )

    /** Home was left: its new missed calls have been seen. */
    fun markRecentsSeen() = Unit

    /** Picks a contact to open and star. */
    fun addFavourite() = Unit

    fun makeDefault()

    fun grant()

    fun openSettings()
}

/** The three tabs of Google's Phone app (docs/phone.md, Tabs). */
private enum class Tab(
    val label: Int,
    val icon: Int,
) {
    Home(R.string.tab_home, R.drawable.ic_home),
    Contacts(R.string.tab_contacts, DesignR.drawable.ic_group),
    Keypad(R.string.tab_keypad, DesignR.drawable.ic_dialpad),
}

@Composable
fun PhoneApp(
    state: PhoneState,
    actions: PhoneActions,
    modifier: Modifier = Modifier,
    initialTab: Int = 0,
    initialNumber: String = "",
) {
    // Keyed on the dial request, so a new one (onNewIntent) opens the keypad with its number.
    var tab by rememberSaveable(initialTab, initialNumber) { mutableIntStateOf(initialTab) }
    var keypadNumber by rememberSaveable(initialNumber) { mutableStateOf(initialNumber) }
    var history by rememberSaveable { mutableStateOf<String?>(null) }
    // The tabs keep their scroll positions while a call history is open over them; a closed history's
    // is dropped.
    val saveable = rememberSaveableStateHolder()
    val pages = remember(saveable) { PageStack(saveable::removeState) }
    val stack = listOfNotNull(LIST_PAGE, history?.let(::historyPageKey))
    SideEffect { pages.show(stack) }
    history?.let { number ->
        BackHandler { history = null }
        saveable.SaveableStateProvider(historyPageKey(number)) {
            CallHistory(number, state, actions, modifier, onBack = { history = null })
        }
        return
    }
    val select = { t: Tab ->
        // Leaving Home marks its new missed calls seen.
        if (tab == Tab.Home.ordinal && t != Tab.Home) actions.markRecentsSeen()
        tab = t.ordinal
    }
    saveable.SaveableStateProvider(LIST_PAGE) {
        NavigationSuiteScaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            navigationSuiteItems = {
                Tab.entries.forEach { t ->
                    item(
                        selected = tab == t.ordinal,
                        onClick = { select(t) },
                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                        label = { Text(stringResource(t.label)) },
                    )
                }
            },
        ) {
            PhoneTab(Tab.entries[tab], state, actions, keypadNumber, onHistory = { history = it }) { number ->
                keypadNumber = number
                select(Tab.Keypad)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneTab(
    tab: Tab,
    state: PhoneState,
    actions: PhoneActions,
    initialNumber: String,
    onHistory: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    // Home and Contacts share one "Search contacts" bar, as in Google's app.
    val search = rememberTextFieldState()
    // Each list tab keeps its own scroll position when switching tabs.
    val tabs = rememberSaveableStateHolder()
    val searchable = tab != Tab.Keypad
    // Not while the keyboard is up: Back closes it first, as in every other app.
    BackHandler(enabled = searchable && search.text.isNotEmpty() && !keyboardVisible()) { search.clearText() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        // The keypad has no top bar.
        topBar = { if (searchable) TabSearch(search, stringResource(R.string.search_contacts), actions) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.hasPermissions) {
                Banner(stringResource(R.string.permissions_needed), stringResource(R.string.grant), actions::grant)
            } else if (!state.isDefault && tab != Tab.Keypad) {
                Banner(stringResource(R.string.not_default), stringResource(R.string.make_default), actions::makeDefault)
            }
            // Tabs fade through under the search bar they share.
            TesseraPageTransition(tab, depth = { 0 }, modifier = Modifier.weight(1f), label = "tab") { shown ->
                if (shown == Tab.Keypad) {
                    // Not kept: the keypad starts from the number it is opened with.
                    Keypad(state, actions, initialNumber)
                } else {
                    tabs.SaveableStateProvider(tabKey(shown.name)) {
                        val query = search.text.toString()
                        if (shown == Tab.Home) Home(state, actions, onHistory, onEdit, query) else Contacts(state, actions, query)
                    }
                }
            }
        }
    }
}

@Composable
private fun Banner(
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
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}

/** Rows sit on the page's surface-container background as lighter, rounded groups. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rowColors(): ListItemColors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright)

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp),
    )
}

/** Each contact's numbers together, in name order. */
private fun byContact(numbers: List<ContactNumber>) = numbers.groupBy { it.contactId }.values.toList()

/**
 * Home: filter chips, favourites, then recent calls in two parts, New above Older. Typing in the
 * search bar shows matching contacts and calls instead.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Home(
    state: PhoneState,
    actions: PhoneActions,
    onHistory: (String) -> Unit,
    onEdit: (String) -> Unit,
    query: String,
) {
    // Leaving the app from Home marks its new calls seen (MainActivity ignores a rotation).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { actions.markRecentsSeen() }
    var filter by rememberSaveable { mutableStateOf(RecentFilter.All) }
    var favouritesShown by rememberSaveable { mutableStateOf(true) }
    val searching = query.isNotBlank()
    val contacts = remember(state.numbers) { state.numbers.associateBy { numberKey(it.number) } }
    val shown =
        remember(state.recents, query, filter, state.reported) {
            val kept = RecentsFilter.filter(state.recents, query, if (searching) RecentFilter.All else filter, state::isSpam)
            // A search shows its calls as one list.
            if (searching) listOf(RecentSection.Older to kept.flatMap { it.second }).filter { it.second.isNotEmpty() } else kept
        }
    val matches =
        remember(state.numbers, query) {
            if (searching) {
                byContact(state.numbers).filter {
                    ContactSections.matches(
                        query,
                        it.first().name,
                        it.map { n ->
                            n.number
                        },
                    )
                }
            } else {
                emptyList()
            }
        }
    val openOptions = recentOptions(state, actions, onHistory, onEdit)
    val choose = numberChooser(actions)
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (!searching) {
            item(key = "filters") { FilterChips(filter) { filter = it } }
            if (state.hasPermissions) {
                item(key = "favourites") {
                    Favourites(state, actions, favouritesShown) { favouritesShown = !favouritesShown }
                }
            }
        } else if (matches.isNotEmpty()) {
            item(key = "contacts") { SectionHeader(stringResource(R.string.tab_contacts)) }
            contactRows(matches, actions, choose, keyPrefix = "m")
        }
        when {
            !state.loaded -> {}

            state.recents.isEmpty() && !searching -> {
                item(key = "empty") { Message(stringResource(R.string.empty_recents)) }
            }

            shown.isEmpty() && matches.isEmpty() -> {
                item(key = "none") {
                    Message(stringResource(if (searching) R.string.empty_search else R.string.no_matching_calls))
                }
            }
        }
        shown.forEach { (section, groups) ->
            item(key = "h$section") {
                SectionHeader(
                    stringResource(
                        when {
                            searching -> R.string.recent_calls
                            section == RecentSection.New -> R.string.section_new
                            else -> R.string.section_older
                        },
                    ),
                )
            }
            itemsIndexed(groups, key = { _, g -> "c${g.latest.id}" }) { i, g ->
                RecentRow(
                    g,
                    state,
                    // Only a call the log has a name for borrows the contact's photo and label.
                    g.latest.name?.let { contacts[numberKey(g.latest.number)] },
                    actions,
                    ListItemDefaults.segmentedShapes(i, groups.size),
                    isNew = section == RecentSection.New && !searching,
                ) { openOptions(g) }
            }
        }
    }
}

private val RecentFilter.label
    get() =
        when (this) {
            RecentFilter.All -> R.string.filter_all
            RecentFilter.Missed -> R.string.filter_missed
            RecentFilter.Contacts -> R.string.filter_contacts
            RecentFilter.NonSpam -> R.string.filter_non_spam
            RecentFilter.Spam -> R.string.filter_spam
        }

@Composable
private fun FilterChips(
    selected: RecentFilter,
    onSelect: (RecentFilter) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RecentFilter.entries.forEach { f ->
            FilterChip(selected = f == selected, onClick = { onSelect(f) }, label = { Text(stringResource(f.label)) })
        }
    }
}

/** A header that folds the section away, then a row of starred contacts and Add. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Favourites(
    state: PhoneState,
    actions: PhoneActions,
    shown: Boolean,
    onToggle: () -> Unit,
) {
    val favourites = remember(state.numbers) { state.numbers.filter { it.starred }.distinctBy { it.contactId } }
    Column {
        Row(
            Modifier
                .padding(start = 12.dp, top = 8.dp)
                .clip(CircleShape)
                .clickable(
                    onClickLabel = stringResource(if (shown) R.string.hide_favourites else R.string.show_favourites),
                    onClick = onToggle,
                ).heightIn(min = 48.dp)
                .padding(horizontal = 12.dp)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.favourites),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                painterResource(if (shown) DesignR.drawable.ic_expand_less else DesignR.drawable.ic_expand_more),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp).size(20.dp),
            )
        }
        AnimatedVisibility(shown) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(favourites, key = { it.contactId }) { c ->
                    FavouriteTile(
                        c.name,
                        Modifier.combinedClickable(
                            onClickLabel = stringResource(R.string.call),
                            onClick = { actions.call(c.number) },
                            onLongClickLabel = stringResource(R.string.view_contact),
                            onLongClick = { actions.viewContact(c) },
                        ),
                    ) {
                        Box {
                            Avatar(c.name, c.lookupKey, c.photoUri, size = 64.dp)
                            // The badge says a tap calls.
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceBright,
                                modifier = Modifier.align(Alignment.BottomEnd).size(24.dp),
                            ) {
                                Icon(
                                    painterResource(DesignR.drawable.ic_call),
                                    contentDescription = null,
                                    modifier = Modifier.padding(5.dp),
                                )
                            }
                        }
                    }
                }
                item(key = "add") {
                    FavouriteTile(
                        stringResource(R.string.add_favourite),
                        Modifier.clickable(onClickLabel = stringResource(R.string.add_favourite_action), onClick = actions::addFavourite),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.size(64.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(painterResource(DesignR.drawable.ic_person_add), contentDescription = null)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavouriteTile(
    label: String,
    modifier: Modifier = Modifier,
    picture: @Composable () -> Unit,
) {
    Column(
        Modifier
            .width(88.dp)
            .clip(MaterialTheme.shapes.medium)
            .then(modifier)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        picture()
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
        )
    }
}

/** One recent call: avatar, name and count, then its kind, label or place, and when. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecentRow(
    g: CallGroup,
    state: PhoneState,
    contact: ContactNumber?,
    actions: PhoneActions,
    shapes: ListItemShapes,
    isNew: Boolean,
    onOptions: () -> Unit,
) {
    val call = g.latest
    val resources = LocalResources.current
    val country = LocalConfiguration.current.locales[0].country
    val display =
        call.name ?: PhoneNumberUtils.formatNumber(call.number, country)
            ?: call.number.ifBlank { stringResource(R.string.unknown_number) }
    val spam = call.name == null && state.isSpam(call.number)
    val missed = RecentsFilter.isMissed(call.type)
    val time = recentTime(call.date)
    val where =
        when {
            spam -> stringResource(R.string.suspected_spam)
            call.name == null -> state.locations[call.number]
            call.numberType != 0 || call.numberLabel != null -> Phone.getTypeLabel(resources, call.numberType, call.numberLabel).toString()
            else -> contact?.let { typeLabel(resources, it) }
        }
    val lineColor = if (missed || spam) MaterialTheme.colorScheme.error else Color.Unspecified
    SegmentedListItem(
        onClick = { if (call.number.isNotBlank()) actions.call(call.number) },
        onLongClick = { if (call.number.isNotBlank()) onOptions() },
        onLongClickLabel = stringResource(R.string.more_options),
        shapes = shapes,
        colors = rowColors(),
        modifier = Modifier.padding(horizontal = 16.dp),
        leadingContent = { Avatar(call.name ?: contact?.name, contact?.lookupKey ?: call.number, contact?.photoUri) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(callTypeIcon(call.type)),
                    contentDescription = stringResource(callTypeLabel(call.type)),
                    tint = if (lineColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else lineColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    listOfNotNull(where, time).joinToString(" • "),
                    color = lineColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        },
        trailingContent = {
            IconButton(onClick = { actions.call(call.number) }, enabled = call.number.isNotBlank()) {
                Icon(
                    painterResource(DesignR.drawable.ic_call),
                    // With the call's time: two calls from one person are otherwise the same button.
                    contentDescription = stringResource(R.string.call_back_from, display, time),
                )
            }
        },
    ) {
        Text(
            if (g.count > 1) "$display (${g.count})" else display,
            fontWeight = if (isNew) FontWeight.Bold else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "16:47" today, "Thu 16:47" this past week, then "10 Dec, 21:24" (with the year if not this one). */
@Composable
private fun recentTime(date: Long): String {
    val context = LocalContext.current
    return remember(date) {
        val time = DateUtils.FORMAT_SHOW_TIME
        val flags =
            when (RecentTime.style(date, System.currentTimeMillis(), ZoneId.systemDefault())) {
                RecentTimeStyle.Time -> {
                    time
                }

                RecentTimeStyle.Weekday -> {
                    time or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                }

                RecentTimeStyle.Date -> {
                    time or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_MONTH
                }

                RecentTimeStyle.DateWithYear -> {
                    time or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                        DateUtils.FORMAT_ABBREV_MONTH
                }
            }
        DateUtils.formatDateTime(context, date, flags)
    }
}

/** The long-press sheet for a recent call (and the block confirmation); returns what opens it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun recentOptions(
    state: PhoneState,
    actions: PhoneActions,
    onHistory: (String) -> Unit,
    onEdit: (String) -> Unit,
): (CallGroup) -> Unit {
    val country = LocalConfiguration.current.locales[0].country
    var options by remember { mutableStateOf<CallGroup?>(null) }
    var confirmBlock by rememberSaveable { mutableStateOf<String?>(null) }
    confirmBlock?.let { number -> BlockDialog(number, onBlock = { actions.block(number) }, onDismiss = { confirmBlock = null }) }
    options?.let { group ->
        val call = group.latest
        val contact =
            remember(call, state.numbers) {
                state.numbers.firstOrNull { PhoneNumberUtils.areSamePhoneNumber(it.number, call.number, country) }
            }
        val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
        val scope = rememberCoroutineScope()
        ModalBottomSheet(onDismissRequest = { options = null }, sheetState = sheet) {
            val blocked =
                remember(call, state.blocked) { state.blocked.any { PhoneNumberUtils.areSamePhoneNumber(it, call.number, country) } }
            RecentOptions(
                group,
                contact,
                actions,
                blocked = if (state.canBlock) blocked else null,
                spam = state.isSpam(call.number),
                onEdit = onEdit,
                onHistory = onHistory,
                onBlock = { confirmBlock = it },
            ) { action ->
                scope.launch { sheet.hide() }.invokeOnCompletion {
                    options = null
                    action()
                }
            }
        }
    }
    return { options = it }
}

/** The dialog for a contact with several numbers; returns what opens it. */
@Composable
private fun numberChooser(actions: PhoneActions): (List<ContactNumber>) -> Unit {
    var choosing by remember { mutableStateOf<List<ContactNumber>?>(null) }
    val resources = LocalResources.current
    choosing?.let { nums ->
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text(nums.first().name) },
            text = {
                Column {
                    nums.forEach { n ->
                        TextButton(onClick = {
                            choosing = null
                            actions.call(n.number)
                        }) { Text(numberLine(resources, n)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    return { choosing = it }
}

/** A group of contact rows (photo or initials, and name): tap calls, long-press opens the contact. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun LazyListScope.contactRows(
    contacts: List<List<ContactNumber>>,
    actions: PhoneActions,
    choose: (List<ContactNumber>) -> Unit,
    keyPrefix: String,
) {
    itemsIndexed(contacts, key = { _, nums -> "$keyPrefix${nums.first().contactId}" }, contentType = { _, _ -> "contact" }) { i, nums ->
        val first = nums.first()
        SegmentedListItem(
            onClick = { if (nums.size == 1) actions.call(first.number) else choose(nums) },
            onLongClick = { actions.viewContact(first) },
            onLongClickLabel = stringResource(R.string.view_contact),
            shapes = ListItemDefaults.segmentedShapes(i, contacts.size),
            colors = rowColors(),
            modifier = Modifier.padding(horizontal = 16.dp),
            leadingContent = { Avatar(first.name, first.lookupKey, first.photoUri) },
        ) { Text(first.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** "3 min, 20 sec" in the phone's language; empty for an unanswered call. */
@Composable
private fun durationText(seconds: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(seconds, locale) {
        val parts = callDuration(seconds)
        if (parts.isEmpty()) {
            ""
        } else {
            val measures =
                parts.map { (amount, unit) ->
                    Measure(
                        amount,
                        when (unit) {
                            DurationUnit.Hours -> MeasureUnit.HOUR
                            DurationUnit.Minutes -> MeasureUnit.MINUTE
                            DurationUnit.Seconds -> MeasureUnit.SECOND
                        },
                    )
                }
            MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).formatMeasures(*measures.toTypedArray())
        }
    }
}

/**
 * What a long press on a recent call offers, like the system dialler: message, copy, edit before
 * calling, either the contact or ways to save the number as one, the number's call history,
 * blocking (as the default phone app; [blocked] is null otherwise) and deleting the row's calls.
 * [done] closes the sheet and then runs the choice.
 */
@Composable
internal fun RecentOptions(
    group: CallGroup,
    contact: ContactNumber?,
    actions: PhoneActions,
    blocked: Boolean?,
    onEdit: (String) -> Unit,
    onHistory: (String) -> Unit,
    onBlock: (String) -> Unit,
    spam: Boolean = false,
    done: (() -> Unit) -> Unit,
) {
    val call = group.latest
    val country = LocalConfiguration.current.locales[0].country
    val number = PhoneNumberUtils.formatNumber(call.number, country) ?: call.number
    val name = contact?.name ?: call.name
    Column(Modifier.padding(bottom = 16.dp)) {
        ListItem(
            leadingContent = { Avatar(name, contact?.lookupKey ?: call.number, contact?.photoUri) },
            supportingContent = if (name != null) ({ Text(number) }) else null,
        ) {
            Text(name ?: number, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        @Composable
        fun Option(
            icon: Int,
            label: Int,
            action: () -> Unit,
        ) = ListItem(
            onClick = { done(action) },
            leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        ) { Text(stringResource(label)) }
        if (contact != null) {
            Option(DesignR.drawable.ic_person, R.string.view_contact) { actions.viewContact(contact) }
        } else {
            Option(DesignR.drawable.ic_person_add, R.string.create_contact) { actions.createContact(call.number) }
            Option(DesignR.drawable.ic_account_circle, R.string.add_to_contact) { actions.addToContact(call.number) }
        }
        Option(DesignR.drawable.ic_chat, R.string.send_message) { actions.message(call.number) }
        Option(DesignR.drawable.ic_content_copy, R.string.copy_number) { actions.copy(call.number) }
        Option(DesignR.drawable.ic_dialpad, R.string.edit_before_call) { onEdit(call.number) }
        Option(DesignR.drawable.ic_history, R.string.call_history) { onHistory(call.number) }
        when (blocked) {
            true -> {
                Option(DesignR.drawable.ic_block, R.string.unblock_number) { actions.unblock(call.number) }
            }

            false -> {
                Option(DesignR.drawable.ic_block, R.string.block_number) { onBlock(call.number) }
            }

            null -> {}
        }
        if (contact == null) {
            Option(
                DesignR.drawable.ic_report,
                if (spam) R.string.not_spam else R.string.report_spam,
            ) { actions.reportSpam(call.number, !spam) }
        }
        Option(DesignR.drawable.ic_delete, R.string.delete_from_history) { actions.delete(group.ids) }
    }
}

private fun callTypeLabel(type: CallType) =
    when (type) {
        CallType.Outgoing -> R.string.type_outgoing
        CallType.Missed -> R.string.type_missed
        CallType.Rejected -> R.string.type_rejected
        CallType.Blocked -> R.string.type_blocked
        else -> R.string.type_incoming
    }

/** A tab's search bar, as in the Contacts app: clear while typing, settings otherwise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabSearch(
    text: TextFieldState,
    placeholder: String,
    actions: PhoneActions,
) {
    TesseraSearchTopBar(
        text = text,
        placeholder = placeholder,
        action = {
            IconButton(onClick = actions::openSettings) {
                Icon(painterResource(DesignR.drawable.ic_settings), contentDescription = stringResource(R.string.settings))
            }
        },
    )
}

/** Contacts: Create new contact, then every contact with a number in a group per letter. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Contacts(
    state: PhoneState,
    actions: PhoneActions,
    query: String,
) {
    val choose = numberChooser(actions)
    val all = remember(state.numbers) { byContact(state.numbers) }
    val sections =
        remember(all, query) {
            val shown = all.filter { nums -> ContactSections.matches(query, nums.first().name, nums.map { it.number }) }
            if (query.isBlank()) ContactSections.sections(shown, { it.first().name }) else listOf("" to shown)
        }
    when {
        !state.loaded -> {}

        query.isNotBlank() && sections.all { it.second.isEmpty() } -> {
            Empty(stringResource(R.string.empty_search))
        }

        else -> {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                if (query.isBlank() && state.hasPermissions) {
                    item(key = "create") {
                        FilledTonalButton(
                            onClick = { actions.createContact("") },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 56.dp),
                        ) {
                            Icon(
                                painterResource(DesignR.drawable.ic_person_add),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.new_contact))
                        }
                    }
                }
                if (all.isEmpty()) item(key = "empty") { Message(stringResource(R.string.empty_contacts)) }
                sections.forEach { (letter, contacts) ->
                    if (letter.isNotEmpty()) {
                        stickyHeader(key = "s$letter", contentType = "header") {
                            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                                Text(
                                    letter,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
                                )
                            }
                        }
                    }
                    contactRows(contacts, actions, choose, keyPrefix = "c")
                }
            }
        }
    }
}

/** "Mobile", or the number's custom label. */
private fun typeLabel(
    resources: Resources,
    n: ContactNumber,
): String {
    val (type, label) = n.label.split("|", limit = 2).let { (it[0].toIntOrNull() ?: 0) to it.getOrNull(1) }
    return Phone.getTypeLabel(resources, type, label).toString()
}

/** "Mobile · 0412 345 678". */
private fun numberLine(
    resources: Resources,
    n: ContactNumber,
) = "${typeLabel(resources, n)} · ${n.number}"

/**
 * The people a keypad suggests: with nothing typed, the contacts in the most recent calls; then
 * contacts whose number contains the digits or whose name matches them on the letters (T9).
 */
private fun keypadSuggestions(
    number: String,
    state: PhoneState,
): List<ContactNumber> =
    if (number.isEmpty()) {
        val byKey = state.numbers.associateBy { numberKey(it.number) }
        state.calls
            .asSequence()
            .mapNotNull { byKey[numberKey(it.number)] }
            .distinctBy { it.contactId }
            .take(SUGGESTED)
            .toList()
    } else {
        state.numbers
            .filter { NumberMatch.matches(number, it.number) || T9.matches(number, it.name) }
            .distinctBy { it.contactId }
            .take(MATCHES)
    }

private const val SUGGESTED = 4
private const val MATCHES = 20

/**
 * What the keypad panel needs besides its keys: the number, the gaps and padding, and in portrait
 * the call button under the keys.
 */
private val KEYPAD_CHROME = 112.dp
private val CALL_BUTTON_ROOM = 80.dp

/** Suggestions above a raised panel with the number, the keys and Call; in landscape, side by side. */
@Composable
private fun Keypad(
    state: PhoneState,
    actions: PhoneActions,
    initialNumber: String,
) {
    var number by rememberSaveable { mutableStateOf(initialNumber) }
    val suggestions = remember(number, state.numbers, state.calls) { keypadSuggestions(number, state) }
    val call = { if (number.isNotBlank()) actions.call(number) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideBySide = maxWidth > maxHeight
        // The keys shrink to fit a short window, never under a touch target.
        val room = if (sideBySide) maxHeight else maxHeight * 0.66f - CALL_BUTTON_ROOM
        val keyHeight = ((room - KEYPAD_CHROME) / 4).coerceIn(48.dp, 64.dp)
        if (sideBySide) {
            // Call goes under the suggestions, so the keys keep the panel's height.
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Suggestions(suggestions, number.isEmpty(), actions, Modifier.weight(1f).fillMaxWidth())
                    CallButton(call, Modifier.padding(16.dp))
                }
                DialPanel(number, { number = it }, keyHeight, actions, Modifier.weight(1f).fillMaxHeight().padding(8.dp))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Suggestions(suggestions, number.isEmpty(), actions, Modifier.weight(1f).fillMaxWidth())
                DialPanel(number, { number = it }, keyHeight, actions, Modifier.fillMaxWidth(), onCall = call)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Suggestions(
    suggestions: List<ContactNumber>,
    suggested: Boolean,
    actions: PhoneActions,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        if (suggested && suggestions.isNotEmpty()) item(key = "header") { SectionHeader(stringResource(R.string.suggested)) }
        if (!suggested) item(key = "top") { Spacer(Modifier.size(8.dp)) }
        itemsIndexed(suggestions, key = { _, s -> s.contactId }) { i, s ->
            SegmentedListItem(
                onClick = { actions.call(s.number) },
                onLongClick = { actions.viewContact(s) },
                onLongClickLabel = stringResource(R.string.view_contact),
                shapes = ListItemDefaults.segmentedShapes(i, suggestions.size),
                colors = rowColors(),
                modifier = Modifier.padding(horizontal = 16.dp),
                leadingContent = { Avatar(s.name, s.lookupKey, s.photoUri) },
                supportingContent = { Text(numberLine(resources, s), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                // The row calls; the icon only says so.
                trailingContent = { Icon(painterResource(DesignR.drawable.ic_call), contentDescription = null) },
            ) { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** The number with backspace, then the keys, then (in portrait) [onCall]'s button. */
@Composable
private fun DialPanel(
    number: String,
    onNumber: (String) -> Unit,
    keyHeight: Dp,
    actions: PhoneActions,
    modifier: Modifier = Modifier,
    onCall: (() -> Unit)? = null,
) {
    val rounded = MaterialTheme.shapes.extraLarge
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        // Above the navigation bar, only the top corners are rounded.
        shape = if (onCall == null) rounded else rounded.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                NumberField(number, onNumber, Modifier.padding(horizontal = 48.dp))
                IconButton(
                    onClick = { onNumber(Dialpad.delete(number)) },
                    enabled = number.isNotEmpty(),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Icon(painterResource(DesignR.drawable.ic_backspace), contentDescription = stringResource(R.string.delete_digit))
                }
            }
            KeypadGrid(
                onKey = { onNumber(number + it) },
                onLongKey = { onNumber(number + it) },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(top = 8.dp),
                onVoicemail = if (number.isEmpty()) actions::callVoicemail else null,
                keyHeight = keyHeight,
                wide = true,
                keyColor = MaterialTheme.colorScheme.surfaceBright,
            )
            if (onCall != null) CallButton(onCall, Modifier.padding(top = 16.dp, bottom = 8.dp))
        }
    }
}

@Composable
private fun CallButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 32.dp), modifier = modifier.heightIn(min = 56.dp)) {
        Icon(painterResource(DesignR.drawable.ic_call), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.call), style = MaterialTheme.typography.titleMedium)
    }
}

/** The number as typed, formatted; long-press to copy it or paste one in. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NumberField(
    number: String,
    onNumber: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val country = LocalConfiguration.current.locales[0].country
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val numberLabel = stringResource(R.string.number_field)
    val scope = rememberCoroutineScope()
    Box(modifier) {
        Text(
            (PhoneNumberUtils.formatNumber(number, country) ?: number).ifEmpty { " " },
            style = MaterialTheme.typography.headlineLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier =
                Modifier
                    .widthIn(min = 200.dp)
                    // Empty, it's a blank line TalkBack would have nothing to read for.
                    .semantics { if (number.isEmpty()) contentDescription = numberLabel }
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { menu = true },
                        onLongClickLabel = stringResource(R.string.copy_or_paste),
                    ),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (number.isNotEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.copy)) },
                    leadingIcon = { Icon(painterResource(DesignR.drawable.ic_content_copy), contentDescription = null) },
                    onClick = {
                        menu = false
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(number, number))) }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.paste)) },
                leadingIcon = { Icon(painterResource(DesignR.drawable.ic_content_paste), contentDescription = null) },
                onClick = {
                    menu = false
                    scope.launch {
                        val text =
                            clipboard
                                .getClipEntry()
                                ?.clipData
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                        if (text != null) onNumber(Dialpad.paste(number, text.toString()))
                    }
                },
            )
        }
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BlockDialog(
    number: String,
    onBlock: () -> Unit,
    onDismiss: () -> Unit,
) {
    val country = LocalConfiguration.current.locales[0].country
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(DesignR.drawable.ic_block), contentDescription = null) },
        title = { Text(stringResource(R.string.block_title, PhoneNumberUtils.formatNumber(number, country) ?: number)) },
        text = { Text(stringResource(R.string.block_text)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onBlock()
            }) { Text(stringResource(R.string.block)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Every call with [number], newest first, under a header with the contact and quick actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallHistory(
    number: String,
    state: PhoneState,
    actions: PhoneActions,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val country = LocalConfiguration.current.locales[0].country
    val calls = remember(number, state.calls) { state.calls.filter { PhoneNumberUtils.areSamePhoneNumber(it.number, number, country) } }
    val contact =
        remember(number, state.numbers) { state.numbers.firstOrNull { PhoneNumberUtils.areSamePhoneNumber(it.number, number, country) } }
    val formatted = PhoneNumberUtils.formatNumber(number, country) ?: number
    val name = contact?.name ?: calls.firstNotNullOfOrNull { it.name }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.call_history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = padding) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(name, contact?.lookupKey ?: number, contact?.photoUri, size = 96.dp)
                    Text(
                        name ?: formatted,
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    if (name != null) Text(formatted, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (contact == null) {
                        if (state.isSpam(number)) {
                            Text(stringResource(R.string.suspected_spam), color = MaterialTheme.colorScheme.error)
                        } else {
                            state.locations[number]?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        @Composable
                        fun Action(
                            icon: Int,
                            label: Int,
                            onClick: () -> Unit,
                        ) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
                                Icon(painterResource(icon), contentDescription = stringResource(label))
                            }
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(top = 4.dp).clearAndSetSemantics { },
                            )
                        }
                        Action(DesignR.drawable.ic_call, R.string.call) { actions.call(number) }
                        Action(DesignR.drawable.ic_chat, R.string.message) { actions.message(number) }
                        if (contact != null) {
                            Action(DesignR.drawable.ic_person, R.string.contact) { actions.viewContact(contact) }
                        } else {
                            Action(DesignR.drawable.ic_person_add, R.string.add_contact) { actions.createContact(number) }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
            items(calls, key = { it.id }) { call ->
                val missed = call.type == CallType.Missed || call.type == CallType.Rejected
                val length = durationText(call.durationSeconds)
                ListItem(
                    leadingContent = {
                        Icon(
                            painterResource(callTypeIcon(call.type)),
                            contentDescription = null,
                            tint = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    supportingContent = {
                        Text(
                            DateUtils.formatDateTime(
                                context,
                                call.date,
                                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or
                                    DateUtils.FORMAT_SHOW_TIME,
                            ),
                        )
                    },
                    trailingContent = if (length.isNotEmpty()) ({ Text(length) }) else null,
                ) { Text(stringResource(callTypeLabel(call.type))) }
            }
        }
    }
}

private fun callTypeIcon(type: CallType) =
    when (type) {
        CallType.Outgoing -> DesignR.drawable.ic_call_made
        CallType.Missed, CallType.Rejected, CallType.Blocked -> DesignR.drawable.ic_call_missed
        else -> DesignR.drawable.ic_call_received
    }
