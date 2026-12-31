package io.github.michaelmassoni.tessera.core.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.core.design.ConnectedChoice
import io.github.michaelmassoni.tessera.core.design.TesseraPageTransition
import io.github.michaelmassoni.tessera.core.design.TesseraPreviews
import io.github.michaelmassoni.tessera.core.design.TesseraTheme
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/** Everything the settings screen can do; implemented by [TesseraSettingsActivity]. */
interface SettingsActions {
    fun setTheme(theme: ThemeSettings)

    fun setSyncAll(enabled: Boolean)

    fun setIconStyle(style: IconStyle)

    fun openSource()

    /** Saves this app's data to a file (the system file picker). */
    fun backUp()

    fun restore()

    /** Leaves an app out of the next suite backup, or puts it back. */
    fun setBackedUp(
        packageName: String,
        on: Boolean,
    )

    /** One file with the chosen Tessera apps' data. */
    fun backUpAll()

    fun restoreAll()

    val autoBackup: AutoBackupActions
}

/** Version and other facts shown in the About section. */
data class AboutInfo(
    val versionName: String,
)

/**
 * The settings screen shared by every Tessera app: a list of categories (the app's own
 * [categories], then Appearance, Backup and About), each opening a page. Stateless, so it is
 * previewed and screenshot tested: [category] is the open page's key, or null for the list.
 */
@Composable
fun SettingsScreen(
    shared: SharedState,
    icon: IconSettings,
    launcherIcon: LauncherIcon,
    about: AboutInfo,
    actions: SettingsActions,
    category: String?,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    categories: List<SettingsCategory> = emptyList(),
    importExport: (@Composable ColumnScope.() -> Unit)? = null,
    /** The apps "Back up all Tessera apps" offers; null while they're being looked for. */
    backupChoice: BackupChoice? = null,
    autoBackup: AutoBackupPage = AutoBackupPage(),
) {
    val sharedCategories =
        sharedCategories(shared, icon, launcherIcon, about, actions, importExport, autoBackup, onOpen)
    val backupApps =
        SettingsCategory(
            key = SettingsCategory.BACKUP_APPS,
            title = stringResource(R.string.backup_choose_title),
            icon = DesignR.drawable.ic_settings_backup_restore,
        ) { BackupChoiceList(backupChoice, actions::setBackedUp) }
    val automatic =
        SettingsCategory(
            key = SettingsCategory.AUTO_BACKUP,
            title = stringResource(R.string.auto_backup_title),
            icon = DesignR.drawable.ic_settings_backup_restore,
        ) { AutoBackupSection(autoBackup, actions.autoBackup) }
    val page = (categories + sharedCategories + backupApps + automatic).firstOrNull { it.key == category }
    TesseraPageTransition(
        targetState = page,
        depth = {
            when (it?.key) {
                null -> 0
                SettingsCategory.BACKUP_APPS, SettingsCategory.AUTO_BACKUP -> 2
                else -> 1
            }
        },
        onBack = if (page != null) onClose else null,
        contentKey = { it?.key },
        modifier = modifier,
        label = "settings",
    ) { shown ->
        if (shown == null) {
            SettingsPage(stringResource(R.string.settings_title), onBack, snackbar) {
                if (categories.isNotEmpty()) {
                    SettingsGroup(Modifier.padding(bottom = 16.dp)) { categories.forEach { CategoryRow(it) { onOpen(it.key) } } }
                }
                SettingsGroup { sharedCategories.forEach { CategoryRow(it) { onOpen(it.key) } } }
            }
        } else {
            val bottomBar: @Composable () -> Unit = {
                if (shown.key == SettingsCategory.BACKUP_APPS) BackupChoiceButton(backupChoice, actions::backUpAll)
            }
            SettingsPage(shown.title, onClose, snackbar, bottomBar) { shown.content(this) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = bottomBar,
        topBar = {
            LargeTopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.settings_back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                content = content,
            )
        }
    }
}

/** A category on the list: its icon in a tonal circle, title and current values. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryRow(
    category: SettingsCategory,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = tileShapes(),
        colors = tileColors(),
        leadingContent = {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(category.icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        },
        supportingContent = category.summary?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    ) { Text(category.title) }
}

@Composable
private fun sharedCategories(
    shared: SharedState,
    icon: IconSettings,
    launcherIcon: LauncherIcon,
    about: AboutInfo,
    actions: SettingsActions,
    importExport: (@Composable ColumnScope.() -> Unit)?,
    autoBackup: AutoBackupPage,
    onOpen: (String) -> Unit,
): List<SettingsCategory> =
    listOf(
        SettingsCategory(
            key = SettingsCategory.APPEARANCE,
            title = stringResource(R.string.settings_appearance),
            icon = DesignR.drawable.ic_palette,
            summary =
                stringResource(
                    R.string.settings_appearance_summary,
                    stringResource(shared.theme.mode.label()),
                    stringResource(icon.style.label()),
                ),
        ) {
            AppearanceSection(shared, actions)
            AppIconSection(icon, launcherIcon, actions)
        },
        SettingsCategory(
            key = SettingsCategory.BACKUP,
            title = stringResource(if (importExport == null) R.string.settings_backup else R.string.settings_backup_import),
            icon = DesignR.drawable.ic_settings_backup_restore,
            summary =
                stringResource(
                    if (importExport == null) R.string.settings_backup_summary else R.string.settings_backup_import_summary,
                ),
        ) { BackupSection(actions, importExport, autoBackup, onOpen) },
        SettingsCategory(
            key = SettingsCategory.ABOUT,
            title = stringResource(R.string.settings_about),
            icon = DesignR.drawable.ic_info,
            summary = stringResource(R.string.settings_about_summary, about.versionName),
        ) { AboutSection(about, actions) },
    )

private fun ThemeMode.label() =
    when (this) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    }

/** A section heading in the primary colour, like system Settings. */
@Composable
fun SettingsHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** What a page's settings mean, or a warning about them, in plain text under their [SettingsGroup]. */
@Composable
fun SettingsNote(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** A row with a title, optional summary and a switch; the whole row toggles. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchSetting(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    if (LocalInSettingsGroup.current) {
        SegmentedListItem(
            checked = checked,
            onCheckedChange = onCheckedChange,
            shapes = tileShapes(),
            colors = tileColors(),
            supportingContent = summary?.let { { Text(it) } },
            trailingContent = { Switch(checked = checked, onCheckedChange = null) },
            modifier = modifier.semantics { role = Role.Switch },
        ) { Text(title) }
        return
    }
    ListItem(
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = modifier.toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch),
    ) { Text(title) }
}

/**
 * One option in a list of choices; use inside [RadioSettings]. Outside a [SettingsGroup] its
 * background is clear, so it sits on a page and in a dialog alike.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RadioSetting(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    if (LocalInSettingsGroup.current) {
        SegmentedListItem(
            selected = selected,
            onClick = onSelect,
            shapes = tileShapes(),
            colors = tileColors(),
            leadingContent = { RadioButton(selected = selected, onClick = null) },
            supportingContent = summary?.let { { Text(it) } },
            modifier = modifier.semantics { role = Role.RadioButton },
        ) { Text(title) }
        return
    }
    ListItem(
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = summary?.let { { Text(it) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
    ) { Text(title) }
}

/** A row that shows a value and does something when tapped (or nothing, when [onClick] is null). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InfoSetting(
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    /** Shows an "opens elsewhere" icon (a browser, another app); off for actions in place. */
    external: Boolean = true,
) {
    val summaryText = @Composable { Text(summary) }
    val opensElsewhere: @Composable (() -> Unit)? =
        if (onClick != null && external) {
            { Icon(painterResource(DesignR.drawable.ic_open_in_new), contentDescription = null) }
        } else {
            null
        }
    val tile = LocalInSettingsGroup.current
    when {
        tile && onClick != null -> {
            SegmentedListItem(
                onClick = onClick,
                shapes = tileShapes(),
                colors = tileColors(),
                supportingContent = summaryText,
                trailingContent = opensElsewhere,
                modifier = modifier,
            ) { Text(title) }
        }

        tile -> {
            SegmentedListItem(shapes = tileShapes(), colors = tileColors(), supportingContent = summaryText, modifier = modifier) {
                Text(title)
            }
        }

        onClick != null -> {
            ListItem(onClick = onClick, supportingContent = summaryText, trailingContent = opensElsewhere, modifier = modifier) {
                Text(title)
            }
        }

        else -> {
            ListItem(supportingContent = summaryText, modifier = modifier) { Text(title) }
        }
    }
}

@Composable
private fun AppearanceSection(
    shared: SharedState,
    actions: SettingsActions,
) {
    Column {
        val theme = shared.theme
        SettingsHeader(stringResource(R.string.settings_theme))
        val modes =
            listOf(
                Triple(ThemeMode.System, R.string.settings_theme_system, DesignR.drawable.ic_brightness_auto),
                Triple(ThemeMode.Light, R.string.settings_theme_light, DesignR.drawable.ic_light_mode),
                Triple(ThemeMode.Dark, R.string.settings_theme_dark, DesignR.drawable.ic_dark_mode),
            )
        SettingsGroup {
            SettingsTile {
                ConnectedChoice(
                    options = modes,
                    selected = modes.first { it.first == theme.mode },
                    onSelect = { actions.setTheme(theme.copy(mode = it.first)) },
                    // "Light theme", not just "Light": the launcher icon offers a Light too.
                    description = { stringResource(R.string.settings_theme_option, stringResource(it.second)) },
                    modifier = Modifier.padding(16.dp),
                ) { (_, label, icon) ->
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SwitchSetting(
                title = stringResource(R.string.settings_dynamic_color),
                summary = stringResource(R.string.settings_dynamic_color_summary),
                checked = theme.dynamicColor,
                onCheckedChange = { actions.setTheme(theme.copy(dynamicColor = it)) },
            )
            SwitchSetting(
                title = stringResource(R.string.settings_pure_black),
                summary = stringResource(R.string.settings_pure_black_summary),
                checked = theme.pureBlack,
                onCheckedChange = { actions.setTheme(theme.copy(pureBlack = it)) },
            )
            SwitchSetting(
                title = stringResource(R.string.settings_sync_all),
                summary = stringResource(R.string.settings_sync_all_summary),
                checked = shared.syncAll,
                onCheckedChange = actions::setSyncAll,
            )
        }
    }
}

@Composable
private fun AppIconSection(
    icon: IconSettings,
    launcherIcon: LauncherIcon,
    actions: SettingsActions,
) {
    Column {
        SettingsHeader(stringResource(R.string.settings_app_icon))
        SettingsGroup {
            SettingsTile {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    IconStyle.entries.forEach { style ->
                        val (bgRes, fgRes) = launcherIcon.colors.getValue(style)
                        IconChoice(
                            label = stringResource(style.label()),
                            selected = icon.style == style,
                            onSelect = { actions.setIconStyle(style) },
                        ) { IconPreview(launcherIcon.glyph, colorResource(fgRes).toArgb(), colorResource(bgRes).toArgb()) }
                    }
                }
            }
        }
        SettingsNote(stringResource(R.string.settings_icon_builtin_note))
    }
}

@Composable
private fun IconChoice(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
) {
    Column(
        modifier
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        preview()
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        RadioButton(selected = selected, onClick = null)
    }
}

private fun IconStyle.label() =
    when (this) {
        IconStyle.Light -> R.string.settings_icon_light
        IconStyle.Colour -> R.string.settings_icon_colour
        IconStyle.Dark -> R.string.settings_icon_dark
    }

@Composable
private fun BackupSection(
    actions: SettingsActions,
    importExport: (@Composable ColumnScope.() -> Unit)?,
    autoBackup: AutoBackupPage,
    onOpen: (String) -> Unit,
) {
    Column {
        SettingsGroup {
            InfoSetting(
                stringResource(R.string.backup_this),
                stringResource(R.string.backup_this_summary),
                onClick = actions::backUp,
                external = false,
            )
            InfoSetting(
                stringResource(R.string.restore_this),
                stringResource(R.string.restore_this_summary),
                onClick = actions::restore,
                external = false,
            )
            InfoSetting(
                stringResource(R.string.backup_all),
                stringResource(R.string.backup_all_summary),
                onClick = { onOpen(SettingsCategory.BACKUP_APPS) },
                external = false,
            )
            InfoSetting(
                stringResource(R.string.restore_all),
                stringResource(R.string.restore_all_summary),
                onClick = actions::restoreAll,
                external = false,
            )
            InfoSetting(
                stringResource(R.string.auto_backup_title),
                autoBackup.summary(),
                onClick = { onOpen(SettingsCategory.AUTO_BACKUP) },
                external = false,
            )
        }
        if (importExport != null) {
            SettingsHeader(stringResource(R.string.settings_import_export))
            importExport()
        }
    }
}

@Composable
private fun AboutSection(
    about: AboutInfo,
    actions: SettingsActions,
) {
    SettingsGroup {
        InfoSetting(stringResource(R.string.settings_version), about.versionName)
        InfoSetting(
            stringResource(R.string.settings_source),
            stringResource(R.string.settings_source_summary),
            onClick = actions::openSource,
        )
        InfoSetting(stringResource(R.string.settings_licence), stringResource(R.string.settings_licence_summary))
    }
}

private object PreviewActions : SettingsActions {
    override fun backUp() = Unit

    override fun restore() = Unit

    override fun setBackedUp(
        packageName: String,
        on: Boolean,
    ) = Unit

    override fun backUpAll() = Unit

    override fun restoreAll() = Unit

    override val autoBackup = AutoBackupActions()

    override fun setTheme(theme: ThemeSettings) = Unit

    override fun setSyncAll(enabled: Boolean) = Unit

    override fun setIconStyle(style: IconStyle) = Unit

    override fun openSource() = Unit
}

private val previewIcon =
    LauncherIcon.of(
        glyph = DesignR.drawable.ic_palette,
        colourBackground = android.R.color.holo_blue_dark,
        lightBackground = android.R.color.white,
        lightForeground = android.R.color.holo_blue_dark,
        darkBackground = android.R.color.black,
        darkForeground = android.R.color.holo_blue_light,
    )

private val previewCategories =
    listOf(
        SettingsCategory("units", "Units", DesignR.drawable.ic_straighten, "°C · km/h · mm") {
            SettingsGroup { ChoiceSetting("Temperature", listOf("°C", "°F"), "°C", { it }, {}) }
        },
        SettingsCategory("notifications", "Notifications", DesignR.drawable.ic_notifications, "Morning forecast, rain") {
            SettingsGroup { SwitchSetting("An app setting", checked = true, onCheckedChange = {}, summary = "What it does") }
        },
    )

@Composable
internal fun SettingsPreview(
    category: String?,
    backupChoice: BackupChoice? = null,
    autoBackup: AutoBackupPage = AutoBackupPage(),
    importExport: (@Composable ColumnScope.() -> Unit)? = null,
) {
    TesseraTheme(dynamicColor = false) {
        SettingsScreen(
            shared = SharedState(syncAll = true),
            icon = IconSettings(style = IconStyle.Light),
            launcherIcon = previewIcon,
            about = AboutInfo("0.2.0"),
            actions = PreviewActions,
            category = category,
            onOpen = {},
            onClose = {},
            onBack = {},
            categories = previewCategories,
            importExport = importExport,
            backupChoice = backupChoice,
            autoBackup = autoBackup,
        )
    }
}

@TesseraPreviews
@Composable
private fun SettingsScreenPreview() = SettingsPreview(category = null)

@TesseraPreviews
@Composable
private fun SettingsAppearancePreview() = SettingsPreview(category = SettingsCategory.APPEARANCE)

@TesseraPreviews
@Composable
private fun SettingsBackupPreview() =
    SettingsPreview(category = SettingsCategory.BACKUP) {
        SettingsGroup { InfoSetting("Export subscriptions", "Save your shows as an OPML file", onClick = {}, external = false) }
    }

/** A stand-in for an app's launcher icon. */
private fun previewAppIcon(color: Color): ImageBitmap =
    ImageBitmap(PREVIEW_ICON, PREVIEW_ICON).also {
        Canvas(it).drawCircle(Offset(PREVIEW_ICON / 2f, PREVIEW_ICON / 2f), PREVIEW_ICON / 2f, Paint().apply { this.color = color })
    }

private const val PREVIEW_ICON = 96

private val previewChoice =
    BackupChoice.of(
        listOf(
            BackupCandidate("notes", "Notes", previewAppIcon(Color(0xFFF9AB00)), own = true),
            BackupCandidate("io.github.michaelmassoni.tessera.authenticator", "Authenticator", previewAppIcon(Color(0xFF5F6368))),
            BackupCandidate("clock", "Clock", previewAppIcon(Color(0xFF1A73E8))),
            BackupCandidate("tasks", "Tasks", previewAppIcon(Color(0xFF188038))),
            BackupCandidate(
                "music",
                "Music",
                previewAppIcon(Color(0xFFD93025)),
                problem = BackupCandidate.Problem.OtherSignature,
            ),
            BackupCandidate("weather", "Weather", previewAppIcon(Color(0xFF12B5CB)), problem = BackupCandidate.Problem.TooOld),
        ),
        off = setOf("clock"),
    )

@TesseraPreviews
@Composable
private fun SettingsBackupAppsPreview() = SettingsPreview(category = SettingsCategory.BACKUP_APPS, backupChoice = previewChoice)

// Nothing to back up: the button can't be pressed. At the largest text size.
@Preview(name = "Phone large text", widthDp = 411, heightDp = 891, fontScale = 2f, showBackground = true)
@Composable
private fun SettingsBackupAppsNonePreview() =
    SettingsPreview(
        category = SettingsCategory.BACKUP_APPS,
        backupChoice = previewChoice.copy(off = previewChoice.apps.map { it.packageName }.toSet()),
    )
