package io.github.michaelmassoni.tessera.music.engine

import java.text.Normalizer
import java.util.Locale

/** One track: from MediaStore.Audio, or from a Subsonic server ([uri] says which). */
@kotlinx.serialization.Serializable
data class Song(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String,
    val artistId: Long,
    val album: String,
    val albumId: Long,
    val durationMillis: Long,
    /** MediaStore TRACK: disc × 1000 + track number, 0 if unknown. */
    val track: Int = 0,
    val year: Int = 0,
    /** A server song's cover art id (`getCoverArt`); null for local songs, whose art comes from MediaStore. */
    val art: String? = null,
    /** The album's artist (blank when untagged: the album's most common track artist is used). */
    val albumArtist: String = "",
    /** When it was added to the library, ms since 1970 (0 if unknown). */
    val addedAt: Long = 0,
    /** When the server last saw it played, ms (0 if never or unknown). */
    val playedAt: Long = 0,
    /** Marked explicit (OpenSubsonic `explicitStatus`). Only servers say; MediaStore has no such field. */
    val explicit: Boolean = false,
    /** When the server says it was starred (liked), ms; 0 if not starred. See [Likes]. */
    val starredAt: Long = 0,
    /** The genre tag as written (may hold several: see [Groups.splitGenres]); blank if untagged. */
    val genre: String = "",
    /** A server song's ReplayGain (OpenSubsonic `replayGain`); null for local songs, whose tags are read as they play. */
    val replayGain: ReplayGainInfo? = null,
)

data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val year: Int,
    val songs: List<Song>,
    /** The newest song's [Song.addedAt]. */
    val addedAt: Long = 0,
)

data class Artist(
    val id: Long,
    val name: String,
    val albums: List<Album>,
    val songs: List<Song>,
)

/** Grouping, ordering and searching of the music library. Pure, so it is unit tested. */
object Library {
    private val DIACRITICS = Regex("\\p{Mn}+")
    private val ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)
    private val ARTIST_SEPARATOR = Regex("\\s*[•·;]\\s*|\\s+/\\s+")

    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(Locale.ROOT)

    /** "The Beatles" sorts as "beatles"; accents and case are ignored. */
    fun sortKey(text: String): String = normalize(text.trim()).replace(ARTICLE, "")

    fun songs(all: List<Song>): List<Song> = all.sortedWith(compareBy<Song> { sortKey(it.title) }.thenBy { sortKey(it.artist) })

    /** Disc then track number, then title for untagged files. */
    fun albumOrder(songs: List<Song>): List<Song> =
        songs.sortedWith(
            compareBy<Song> {
                if (it.track >
                    0
                ) {
                    it.track / 1000
                } else {
                    Int.MAX_VALUE
                }
            }.thenBy {
                if (it.track >
                    0
                ) {
                    it.track % 1000
                } else {
                    Int.MAX_VALUE
                }
            }.thenBy { sortKey(it.title) },
        )

    fun albums(all: List<Song>): List<Album> =
        all
            .groupBy { it.albumId }
            .map { (id, songs) ->
                // The tagged album artist; untagged, the most common track artist ("Various artists"
                // albums show the first).
                val artist =
                    mostCommon(songs.map { it.albumArtist }.filter { it.isNotBlank() })
                        ?: mostCommon(songs.map { it.artist }).orEmpty()
                Album(id, songs.first().album, artist, songs.maxOf { it.year }, albumOrder(songs), songs.maxOf { it.addedAt })
            }.sortedWith(compareBy<Album> { sortKey(it.title) }.thenBy { sortKey(it.artist) })

    private fun mostCommon(values: List<String>): String? =
        values
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

    /**
     * Artists by album artist: each album once, under the artist it's credited to, so featured artists
     * and compilations don't each become an artist of their own.
     */
    fun albumArtists(all: List<Song>): List<Artist> =
        albums(all)
            .groupBy { normalize(it.artist.trim()) }
            .map { (key, albums) ->
                Artist(
                    id = albumArtistId(key),
                    name = albums.first().artist,
                    albums = albums.sortedByDescending { it.year },
                    songs = songs(albums.flatMap { it.songs }),
                )
            }.sortedBy { sortKey(it.name) }

    /**
     * The album of the song playing: the library song's, else the album id the player has (a queue
     * saved before a rescan may hold songs the library no longer knows by that id).
     */
    fun albumOf(
        song: Song?,
        albumId: Long,
        albums: List<Album>,
    ): Album? = albums.firstOrNull { it.id == (song?.albumId ?: albumId) }

    /** The track artist of the song playing: by the library song's artist id, else by name. */
    fun artistOf(
        song: Song?,
        name: String,
        artists: List<Artist>,
    ): Artist? =
        song?.let { s -> artists.firstOrNull { it.id == s.artistId } }
            ?: name.takeIf { it.isNotBlank() }?.let { n -> artists.firstOrNull { normalize(it.name.trim()) == normalize(n.trim()) } }

    /**
     * The artists a song credits, one per name: Navidrome joins them with " • ", tags with "; " or
     * " / ". Commas and "&" stay, as they're part of names ("Tyler, The Creator", "Simon & Garfunkel").
     */
    fun artistNames(artist: String): List<String> =
        artist
            .split(ARTIST_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { normalize(it) }

    /**
     * Each artist the playing song credits, with their page if the library has one: a track
     * artist of that name, else an album artist. A song with one artist keeps [artistOf]'s match.
     */
    fun creditedArtists(
        song: Song?,
        name: String,
        artists: List<Artist>,
        albumArtists: List<Artist>,
    ): List<Pair<String, Artist?>> {
        fun byName(n: String) =
            artists.firstOrNull { normalize(it.name.trim()) == normalize(n) }
                ?: albumArtists.firstOrNull { normalize(it.name.trim()) == normalize(n) }
        val names = artistNames(name)
        return if (names.size <= 1) {
            names.map { n -> n to (artistOf(song, n, artists) ?: byName(n)) }
        } else {
            names.map { n -> n to byName(n) }
        }
    }

    /** A stable id for an album artist (FNV-1a of the name), apart from track artists' ids. */
    fun albumArtistId(name: String): Long {
        var hash = -0x340d631b7bdddcdbL
        for (b in "albumartist/$name".toByteArray()) {
            hash = hash xor (b.toLong() and 0xff)
            hash *= 0x100000001b3L
        }
        return (hash and Long.MAX_VALUE).coerceAtLeast(1)
    }

    /**
     * Track artists. A song crediting several ("Lil Baby • Young Thug") counts for each of them, so
     * each has their own page with their features on it; a name that also has songs of its own
     * shares that artist's id, otherwise it gets one from the name ([trackArtistId]).
     */
    fun artists(all: List<Song>): List<Artist> {
        val albums = albums(all)
        // The id and name of each artist with songs of their own, by normalised name.
        val solo = HashMap<String, Pair<Long, String>>()
        all.forEach { s -> if (artistNames(s.artist).size <= 1) solo.putIfAbsent(normalize(s.artist.trim()), s.artistId to s.artist) }
        val credits =
            all.flatMap { s ->
                val names = artistNames(s.artist)
                if (names.size <= 1) {
                    listOf(Triple(s.artistId, s.artist, s))
                } else {
                    names.map { n -> solo[normalize(n)]?.let { (id, name) -> Triple(id, name, s) } ?: Triple(trackArtistId(n), n, s) }
                }
            }
        return credits
            .groupBy { it.first }
            .map { (id, entries) ->
                val songs = entries.map { it.third }.distinctBy { it.id }
                val albumIds = songs.map { it.albumId }.toSet()
                Artist(
                    id = id,
                    name = entries.first().second,
                    albums = albums.filter { it.id in albumIds }.sortedByDescending { it.year },
                    songs = songs(songs),
                )
            }.sortedBy { sortKey(it.name) }
    }

    /** A song's artists as shown: "Lil Baby, Young Thug, Rylo Rodriguez" (see [artistNames]). */
    fun artistLine(artist: String): String = artistNames(artist).joinToString(", ")

    /** A stable id for a credited artist without songs of their own (FNV-1a of the name). */
    fun trackArtistId(name: String): Long {
        var hash = -0x340d631b7bdddcdbL
        for (b in "artist/${normalize(name.trim())}".toByteArray()) {
            hash = hash xor (b.toLong() and 0xff)
            hash *= 0x100000001b3L
        }
        return (hash and Long.MAX_VALUE).coerceAtLeast(1)
    }

    /** Songs whose title, artist or album contains every word of [query]. */
    fun search(
        all: List<Song>,
        query: String,
    ): List<Song> {
        val terms = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        return songs(all.filter { s -> normalize("${s.title} ${s.artist} ${s.album}").let { text -> terms.all { it in text } } })
    }

    /** Albums whose title or artist holds every word of [query], in the order given. */
    fun searchAlbums(
        albums: List<Album>,
        query: String,
    ): List<Album> = albums.filter { matches("${it.title} ${it.artist}", query) }

    /** Artists whose name holds every word of [query], in the order given. */
    fun searchArtists(
        artists: List<Artist>,
        query: String,
    ): List<Artist> = artists.filter { matches(it.name, query) }

    /** Playlists whose name holds every word of [query], in the order given. */
    fun searchPlaylists(
        playlists: List<Playlist>,
        query: String,
    ): List<Playlist> = playlists.filter { matches(it.name, query) }

    /** Every word of [query] is in [text], ignoring case and accents; a blank query matches nothing. */
    private fun matches(
        text: String,
        query: String,
    ): Boolean {
        val terms = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return false
        val haystack = normalize(text)
        return terms.all { it in haystack }
    }
}

/** "3:05", "1:02:03". */
fun formatDuration(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
