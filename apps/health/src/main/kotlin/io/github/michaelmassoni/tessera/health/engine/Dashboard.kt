package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable

/** How large a tile is on Today (docs/health.md, Tiles). */
@Serializable
enum class TileSize {
    /** A large ring toward a goal, beside up to three small tiles. */
    Ring,

    /** A pill: icon, name and value. */
    Small,

    /** The full width, with the usual and a sparkline. */
    Wide,
}

/** A tile on Today: a series key (a metric or "custom:<id>") or [Dashboard.HABITS]. */
@Serializable
data class TileSpec(
    val key: String,
    val size: TileSize,
)

/** A row of Today's tiles, as laid out. */
sealed interface TileGroup {
    /** A ring, with up to three small tiles (or a second ring) beside it. */
    data class Ring(
        val ring: TileSpec,
        val side: List<TileSpec>,
    ) : TileGroup

    /** One or two small tiles side by side. */
    data class Pair(
        val tiles: List<TileSpec>,
    ) : TileGroup

    data class Wide(
        val tile: TileSpec,
    ) : TileGroup
}

/** Which tiles Today shows, in what order and size, and the edits made to them. */
object Dashboard {
    /** The habits tile: today's habits done. */
    const val HABITS = "habits"

    /** Whether [key] can be a ring: only what has a goal. */
    fun ringable(key: String): Boolean = key == Metric.Steps.key || key == Metric.Sleep.key || key == HABITS

    /**
     * The tiles shown. [existing] is everything that could be shown (readable metrics, custom
     * measurements, habits); [withData] what has recent data, in the default order. With nothing
     * [saved]: [withData] as small tiles with steps as a ring. Otherwise the saved tiles that still
     * exist, then anything with data that's neither saved nor [removed], as small tiles.
     */
    fun tiles(
        existing: Set<String>,
        withData: List<String>,
        saved: List<TileSpec>?,
        removed: Set<String>,
    ): List<TileSpec> {
        if (saved == null) {
            return withData
                .filter { it !in removed }
                .map { TileSpec(it, if (it == Metric.Steps.key) TileSize.Ring else TileSize.Small) }
        }
        val known = saved.map { it.key }.toSet()
        return saved.filter { it.key in existing } +
            withData.filter { it !in known && it !in removed }.map { TileSpec(it, TileSize.Small) }
    }

    /** Groups [tiles] into rows for a two-column layout. */
    fun groups(tiles: List<TileSpec>): List<TileGroup> {
        val groups = mutableListOf<TileGroup>()
        var i = 0
        while (i < tiles.size) {
            val tile = tiles[i]
            when (tile.size) {
                TileSize.Wide -> {
                    groups += TileGroup.Wide(tile)
                    i++
                }

                TileSize.Ring -> {
                    val next = tiles.getOrNull(i + 1)
                    if (next?.size == TileSize.Ring) {
                        groups += TileGroup.Ring(tile, listOf(next))
                        i += 2
                    } else {
                        val side = tiles.drop(i + 1).takeWhile { it.size == TileSize.Small }.take(3)
                        groups += TileGroup.Ring(tile, side)
                        i += 1 + side.size
                    }
                }

                TileSize.Small -> {
                    val next = tiles.getOrNull(i + 1)
                    if (next?.size == TileSize.Small) {
                        groups += TileGroup.Pair(listOf(tile, next))
                        i += 2
                    } else {
                        groups += TileGroup.Pair(listOf(tile))
                        i++
                    }
                }
            }
        }
        return groups
    }

    fun move(
        tiles: List<TileSpec>,
        key: String,
        by: Int,
    ): List<TileSpec> {
        val from = tiles.indexOfFirst { it.key == key }
        val to = from + by
        if (from < 0 || to !in tiles.indices) return tiles
        return tiles.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Moves [key] to where [target] is: after it when moving later, before it when moving earlier. */
    fun moveTo(
        tiles: List<TileSpec>,
        key: String,
        target: String,
    ): List<TileSpec> {
        val from = tiles.indexOfFirst { it.key == key }
        val to = tiles.indexOfFirst { it.key == target }
        if (from < 0 || to < 0 || from == to) return tiles
        return tiles.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The sizes [key] can take, smallest first: a ring only where there's a goal. */
    fun sizes(key: String): List<TileSize> =
        if (ringable(key)) listOf(TileSize.Small, TileSize.Ring, TileSize.Wide) else listOf(TileSize.Small, TileSize.Wide)

    /** The next size up ([by] 1) or down (-1), staying at the ends; [cycle] wraps round instead. */
    fun step(
        key: String,
        size: TileSize,
        by: Int,
        cycle: Boolean = false,
    ): TileSize {
        val list = sizes(key)
        val i = list.indexOf(size).coerceAtLeast(0) + by
        return if (cycle) list[Math.floorMod(i, list.size)] else list[i.coerceIn(0, list.lastIndex)]
    }

    /** Changes a tile's size; a ring only where there's a goal. */
    fun resize(
        tiles: List<TileSpec>,
        key: String,
        size: TileSize,
    ): List<TileSpec> {
        if (size == TileSize.Ring && !ringable(key)) return tiles
        return tiles.map { if (it.key == key) it.copy(size = size) else it }
    }
}

/** Saves an edited tile list, keeping what was removed so it doesn't come back with new data. */
fun Prefs.withDashboard(
    tiles: List<TileSpec>,
    removed: Set<String> = hidden,
): Prefs = copy(dashboard = tiles, hidden = removed - tiles.map { it.key }.toSet())

fun Prefs.removeTile(
    tiles: List<TileSpec>,
    key: String,
): Prefs = withDashboard(tiles.filterNot { it.key == key }, hidden + key)

fun Prefs.addTile(
    tiles: List<TileSpec>,
    key: String,
): Prefs = withDashboard(tiles + TileSpec(key, TileSize.Small), hidden - key)

fun Prefs.resetDashboard(): Prefs = copy(dashboard = null, hidden = emptySet())
