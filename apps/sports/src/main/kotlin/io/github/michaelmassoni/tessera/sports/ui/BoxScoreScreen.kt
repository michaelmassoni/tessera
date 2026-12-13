package io.github.michaelmassoni.tessera.sports.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.michaelmassoni.tessera.sports.R
import io.github.michaelmassoni.tessera.sports.engine.Espn
import io.github.michaelmassoni.tessera.sports.engine.GameDetail
import io.github.michaelmassoni.tessera.sports.engine.StatTable
import io.github.michaelmassoni.tessera.core.design.R as DesignR

/**
 * A game's box score: a tab per team (away first), then a table per stat group. The player column
 * stays put while the stats scroll sideways; the team's totals end each table.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScoreScreen(
    detail: GameDetail,
    actions: SportsActions,
    modifier: Modifier = Modifier,
) {
    var selected by rememberSaveable(detail.game.id) { mutableIntStateOf(0) }
    val teams = detail.boxScore
    val box = teams.getOrNull(selected) ?: teams.firstOrNull()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.box_score)) },
                navigationIcon = {
                    IconButton(onClick = actions::closeBoxScore) {
                        Icon(painterResource(DesignR.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { actions.openPage(Espn.boxScorePageUrl(detail.game, detail.boxScoreLink)) }) {
                        Icon(painterResource(DesignR.drawable.ic_open_in_new), contentDescription = stringResource(R.string.open_on_espn))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize()) {
            if (teams.size > 1) {
                PrimaryTabRow(selectedTabIndex = selected.coerceIn(0, teams.lastIndex)) {
                    teams.forEachIndexed { i, t ->
                        Tab(
                            selected = i == selected,
                            onClick = { selected = i },
                            text = { Text(t.team.shortName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            icon = { TeamLogo(t.team, 24.dp) },
                        )
                    }
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = padding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(box?.tables.orEmpty(), key = { "${box?.team?.key}:${it.title}" }) { table -> StatTableCard(table) }
            }
        }
    }
}

/** One stat group: names on the left, the stats scrolling beside them. */
@Composable
private fun StatTableCard(table: StatTable) {
    val density = LocalDensity.current
    // Rows and columns grow with the font size, so the two halves of the table stay in line.
    val rowHeight = with(density) { 36.sp.toDp() }
    val widths =
        table.labels.indices.map { c ->
            val chars =
                (
                    table.rows.map {
                        it.stats
                            .getOrNull(
                                c,
                            ).orEmpty()
                    } + table.labels[c] + table.totals.getOrNull(c).orEmpty()
                ).maxOf { it.length }
            with(density) { (chars * 8 + 12).sp.toDp() }
        }
    val players = table.rows
    val totals = table.totals.takeIf { it.any(String::isNotBlank) }
    SectionCard(table.title) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(132.dp).padding(start = 16.dp)) {
                Cell(stringResource(R.string.box_score_player), rowHeight, header = true, modifier = Modifier.clearAndSetSemantics { })
                players.forEach { p ->
                    val spoken =
                        stringResource(
                            R.string.box_score_line,
                            p.name,
                            p.note ?: table.labels.zip(p.stats).joinToString(", ") { (l, v) -> "$l $v" },
                        )
                    Cell(
                        p.name,
                        rowHeight,
                        bold = p.starter,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
                    )
                }
                if (totals != null) {
                    HorizontalDivider()
                    val label = stringResource(R.string.box_score_totals)
                    val spoken =
                        stringResource(
                            R.string.box_score_line,
                            label,
                            table.labels
                                .zip(totals)
                                .filter {
                                    it.second.isNotBlank()
                                }.joinToString(", ") { (l, v) -> "$l $v" },
                        )
                    Cell(label, rowHeight, bold = true, modifier = Modifier.clearAndSetSemantics { contentDescription = spoken })
                }
            }
            // Spoken with each player's name, so hidden from screen readers here.
            Column(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 16.dp)
                    .clearAndSetSemantics { },
            ) {
                Row { table.labels.forEachIndexed { c, l -> Cell(l, rowHeight, width = widths[c], header = true, end = true) } }
                players.forEach { p ->
                    Row {
                        if (p.stats.isEmpty()) {
                            Cell(p.note.orEmpty(), rowHeight, muted = true)
                        } else {
                            p.stats.forEachIndexed { c, v -> Cell(v, rowHeight, width = widths.getOrElse(c) { widths.last() }, end = true) }
                        }
                    }
                }
                if (totals != null) {
                    HorizontalDivider(Modifier.width(widths.fold(0.dp) { a, b -> a + b }))
                    Row { totals.forEachIndexed { c, v -> Cell(v, rowHeight, width = widths[c], bold = true, end = true) } }
                }
            }
        }
    }
}

@Composable
private fun Cell(
    text: String,
    height: Dp,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    header: Boolean = false,
    bold: Boolean = false,
    muted: Boolean = false,
    end: Boolean = false,
) {
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
    Row(modifier.height(height).let { if (width != null) it.width(width) else it }, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = style,
            fontWeight = if (bold && !header) FontWeight.SemiBold else null,
            color = if (header || muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textAlign = if (end) TextAlign.End else TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
