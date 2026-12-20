package io.github.michaelmassoni.tessera.health.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardTest {
    private val steps = Metric.Steps.key
    private val weight = Metric.Weight.key
    private val sleep = Metric.Sleep.key
    private val bp = Metric.BloodPressure.key
    private val mood = "custom:mood"

    private fun small(key: String) = TileSpec(key, TileSize.Small)

    @Test
    fun defaultIsStepsAsARingThenSmallTiles() {
        val tiles = Dashboard.tiles(setOf(steps, weight, sleep), listOf(steps, sleep, weight), null, emptySet())
        assertEquals(listOf(TileSpec(steps, TileSize.Ring), small(sleep), small(weight)), tiles)
    }

    @Test
    fun savedLayoutKeepsOrderAndAddsNewDataUnlessRemoved() {
        val saved = listOf(TileSpec(weight, TileSize.Wide), TileSpec(steps, TileSize.Ring), small(mood))
        // Mood was deleted; sleep is new; blood pressure was removed by the user.
        val tiles = Dashboard.tiles(setOf(steps, weight, sleep, bp), listOf(steps, sleep, weight, bp), saved, setOf(bp))
        assertEquals(listOf(TileSpec(weight, TileSize.Wide), TileSpec(steps, TileSize.Ring), small(sleep)), tiles)
    }

    @Test
    fun ringTakesUpToThreeSmallTilesBesideIt() {
        val tiles =
            listOf(TileSpec(steps, TileSize.Ring), small("a"), small("b"), small("c"), small("d"), TileSpec("w", TileSize.Wide), small("e"))
        val groups = Dashboard.groups(tiles)
        assertEquals(
            listOf(
                TileGroup.Ring(tiles[0], listOf(small("a"), small("b"), small("c"))),
                TileGroup.Pair(listOf(small("d"))),
                TileGroup.Wide(tiles[5]),
                TileGroup.Pair(listOf(small("e"))),
            ),
            groups,
        )
    }

    @Test
    fun twoRingsSitSideBySide() {
        val a = TileSpec(steps, TileSize.Ring)
        val b = TileSpec(sleep, TileSize.Ring)
        assertEquals(
            listOf(TileGroup.Ring(a, listOf(b)), TileGroup.Pair(listOf(small("x"), small("y")))),
            Dashboard.groups(listOf(a, b, small("x"), small("y"))),
        )
    }

    @Test
    fun editing() {
        val tiles = listOf(small(steps), small(weight), small(sleep))
        assertEquals(listOf(small(weight), small(steps), small(sleep)), Dashboard.move(tiles, steps, 1))
        assertEquals(tiles, Dashboard.move(tiles, steps, -1))
        // Only what has a goal can be a ring.
        assertEquals(tiles, Dashboard.resize(tiles, weight, TileSize.Ring))
        assertEquals(TileSize.Ring, Dashboard.resize(tiles, sleep, TileSize.Ring)[2].size)
        assertTrue(Dashboard.ringable(Dashboard.HABITS))
        assertFalse(Dashboard.ringable(mood))

        val removed = Prefs().removeTile(tiles, weight)
        assertEquals(listOf(small(steps), small(sleep)), removed.dashboard)
        assertEquals(setOf(weight), removed.hidden)
        val added = removed.addTile(removed.dashboard!!, weight)
        assertEquals(listOf(small(steps), small(sleep), small(weight)), added.dashboard)
        assertTrue(added.hidden.isEmpty())
        assertEquals(Prefs(), added.resetDashboard())
    }

    @Test
    fun draggingOntoATileTakesItsPlace() {
        val tiles = listOf(small("a"), small("b"), small("c"), small("d"))
        // Later: lands after the target. Earlier: before it.
        assertEquals(listOf("b", "c", "a", "d"), Dashboard.moveTo(tiles, "a", "c").map { it.key })
        assertEquals(listOf("a", "d", "b", "c"), Dashboard.moveTo(tiles, "d", "b").map { it.key })
        assertEquals(tiles, Dashboard.moveTo(tiles, "a", "gone"))
    }

    @Test
    fun resizingStepsThroughTheSizes() {
        assertEquals(TileSize.Ring, Dashboard.step(steps, TileSize.Small, 1))
        assertEquals(TileSize.Wide, Dashboard.step(steps, TileSize.Ring, 1))
        assertEquals(TileSize.Wide, Dashboard.step(steps, TileSize.Wide, 1))
        assertEquals(TileSize.Small, Dashboard.step(steps, TileSize.Wide, 1, cycle = true))
        // No ring without a goal.
        assertEquals(TileSize.Wide, Dashboard.step(weight, TileSize.Small, 1))
        assertEquals(TileSize.Small, Dashboard.step(weight, TileSize.Wide, -1))
    }
}
