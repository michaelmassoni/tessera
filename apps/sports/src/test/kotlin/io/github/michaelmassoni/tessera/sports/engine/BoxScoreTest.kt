package io.github.michaelmassoni.tessera.sports.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxScoreTest {
    private fun fixture(name: String) = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing $name" }.readText()

    @Test
    fun `an NFL summary gives a table per stat group, away team first`() {
        val detail = Espn.parseSummary(League.NFL, fixture("nfl_summary.json"))!!
        assertEquals(listOf("DAL", "SEA"), detail.boxScore.map { it.team.abbreviation })
        val dallas = detail.boxScore.first()
        // Interceptions has no Dallas players: left out.
        assertEquals(listOf("Passing"), dallas.tables.map { it.title })
        val passing = dallas.tables.single()
        assertEquals(listOf("C/ATT", "YDS", "AVG", "TD", "INT", "SACKS", "QBR", "RTG"), passing.labels)
        // No short name in the NFL's box score: the full one.
        assertEquals(listOf("Dak Prescott", "Sam Howell"), passing.rows.map { it.name })
        assertEquals("193", passing.rows.first().stats[1])
        assertEquals("72.0", passing.totals.last())
        assertEquals(
            listOf("Passing", "Interceptions"),
            detail.boxScore
                .last()
                .tables
                .map { it.title },
        )
        assertEquals("https://www.espn.com/nfl/boxscore/_/gameId/401873108", detail.boxScoreLink)
    }

    @Test
    fun `basketball reads short names, starters and why a player sat out`() {
        val body =
            """
            {"header":{"id":"1","competitions":[{"date":"2026-12-11T00:30Z","status":{"type":{"state":"post","completed":true}},
              "competitors":[{"homeAway":"home","score":"110","team":{"id":"2","abbreviation":"BOS","displayName":"Boston Celtics"}},
                             {"homeAway":"away","score":"84","team":{"id":"24","abbreviation":"SA","displayName":"San Antonio Spurs"}}]}]},
             "boxscore":{"players":[
               {"team":{"id":"2","abbreviation":"BOS"},"statistics":[{"names":["MIN","PTS"],"totals":["","110"],"athletes":[
                 {"athlete":{"shortName":"J. Tatum","displayName":"Jayson Tatum"},"starter":true,"stats":["38","31"]}]}]},
               {"team":{"id":"24","abbreviation":"SA"},"statistics":[{"labels":["MIN","PTS"],"totals":["","84"],"athletes":[
                 {"athlete":{"shortName":"V. Wembanyama"},"starter":true,"stats":["39","30"]},
                 {"athlete":{"shortName":"K. Johnson"},"starter":false,"didNotPlay":true,"reason":"COACH'S DECISION","stats":[]}]}]}]}}
            """.trimIndent()
        val detail = Espn.parseSummary(League.NBA, body)!!
        assertEquals(listOf("SA", "BOS"), detail.boxScore.map { it.team.abbreviation })
        val spurs =
            detail.boxScore
                .first()
                .tables
                .single()
        assertNull(spurs.title)
        assertEquals(PlayerLine("V. Wembanyama", true, listOf("39", "30")), spurs.rows[0])
        assertEquals(PlayerLine("K. Johnson", false, emptyList(), "Coach's decision"), spurs.rows[1])
        // Labels fall back to names.
        assertEquals(
            listOf("MIN", "PTS"),
            detail.boxScore
                .last()
                .tables
                .single()
                .labels,
        )
        assertNull(detail.boxScoreLink)
    }

    @Test
    fun `a summary without player stats has no box score`() {
        // The NRL's: a group with no labels and players with no stats.
        val body =
            """
            {"header":{"id":"603456","competitions":[{"competitors":[{"homeAway":"home","team":{"id":"1"}},{"homeAway":"away","team":{"id":"2"}}]}]},
             "boxscore":{"players":[{"team":{"id":"1"},"statistics":[{"name":"general","labels":null,"athletes":[{"athlete":{"shortName":"M. Moses"},"stats":null}]}]}]}}
            """.trimIndent()
        assertTrue(Espn.parseSummary(League.NRL, body)!!.boxScore.isEmpty())
        // The NBA fixture has team stats only.
        assertTrue(Espn.parseSummary(League.NBA, fixture("nba_summary.json"))!!.boxScore.isEmpty())
    }

    @Test
    fun `stat group titles drop the team's place and spell out ESPN's names`() {
        assertEquals("Passing", Espn.statTitle("Dallas Passing", "Dallas", "passing"))
        assertEquals("Kick returns", Espn.statTitle(null, null, "kickReturns"))
        assertEquals("Batting", Espn.statTitle(null, null, "batting"))
        assertNull(Espn.statTitle(null, "Boston", null))
    }

    private fun game(
        league: League,
        id: String = "401909456",
    ) = Game(
        id,
        league,
        0,
        GameState.Final,
        "Final",
        4,
        null,
        Side(Team(league.id, "1", "Home", "Home", "HOM"), "1", null, true),
        Side(Team(league.id, "2", "Away", "Away", "AWY"), "0", null, false),
        null,
        null,
    )

    @Test
    fun `the box score page is ESPN's, by league`() {
        assertEquals("https://www.espn.com/nba/boxscore/_/gameId/401909456", Espn.boxScorePageUrl(game(League.NBA)))
        assertEquals("https://www.espn.com/wnba/boxscore/_/gameId/1", Espn.boxScorePageUrl(game(League.WNBA, "1")))
        assertEquals("https://www.espn.com/nbl/boxscore/_/gameId/1", Espn.boxScorePageUrl(game(League.NBL, "1")))
        assertEquals("https://www.espn.com/afl/boxscore/_/gameId/1133702", Espn.boxScorePageUrl(game(League.AFL, "1133702")))
        assertEquals("https://www.espn.com/mlb/boxscore/_/gameId/1", Espn.boxScorePageUrl(game(League.MLB, "1")))
        assertEquals("https://www.espn.com/nfl/boxscore/_/gameId/1", Espn.boxScorePageUrl(game(League.NFL, "1")))
        // The NRL has no box-score page: the match page.
        assertEquals("https://www.espn.com/nrl/match/_/gameId/603456/league/3", Espn.boxScorePageUrl(game(League.NRL, "603456")))
        // Only the id's letters and digits go into the address.
        assertEquals("https://www.espn.com/nba/boxscore/_/gameId/12", Espn.boxScorePageUrl(game(League.NBA, "1/?2")))
    }

    @Test
    fun `the source's own link is used only when it's an https page on espn_com`() {
        val nba = game(League.NBA)
        val built = "https://www.espn.com/nba/boxscore/_/gameId/401909456"
        val au = "https://www.espn.com.au/nba/boxscore/_/gameId/401909456"
        assertEquals(
            "https://www.espn.com/nba/boxscore/_/gameId/9",
            Espn.boxScorePageUrl(nba, "https://www.espn.com/nba/boxscore/_/gameId/9"),
        )
        assertEquals("https://espn.com/x", Espn.boxScorePageUrl(nba, "https://espn.com/x"))
        assertEquals(built, Espn.boxScorePageUrl(nba, "http://www.espn.com/nba/boxscore/_/gameId/9"))
        assertEquals(built, Espn.boxScorePageUrl(nba, "https://www.espn.com.evil.example/x"))
        assertEquals(built, Espn.boxScorePageUrl(nba, "https://evil.example/?u=https://www.espn.com/"))
        assertEquals(built, Espn.boxScorePageUrl(nba, au))
        assertEquals(built, Espn.boxScorePageUrl(nba, "javascript:alert(1)"))
        assertEquals(built, Espn.boxScorePageUrl(nba, null))
    }
}
