# Music: spec

Package `io.github.michaelmassoni.tessera.music`. Status: v0.1, first implementation.

## Goals

A music player for the audio files on the device or, since 0.4, a Subsonic-compatible server
(see "Music on a server"). Local music needs no network.
Playback continues in the background with the standard media notification, lock screen
controls, Bluetooth and headset buttons, and Android's output switcher. All of this comes from
a Media3 `MediaSessionService`.

## Permissions

| Permission | Why |
|------------|-----|
| `READ_MEDIA_AUDIO` (`READ_EXTERNAL_STORAGE` with `maxSdkVersion` 32) | Find and play audio files |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keep playing when the app is in the background |

- **Notifications:** the media notification belongs to a media session, which Android exempts
  from `POST_NOTIFICATIONS`, so that permission isn't requested.

## Library

- **Source:** MediaStore audio with `IS_MUSIC = 1`, which skips ringtones, notification sounds
  and recordings.
- **Songs:** every track, sorted by title. Leading "The " and "A " are ignored when sorting.
- **Albums:** a grid of covers. Album art is the system's album thumbnail
  (`ContentResolver.loadThumbnail`). An album shows its tracks in disc and track order.
- **Artists:** a list with album and song counts. An artist shows their albums, then all their
  songs.
- **Search:** title, artist and album, ignoring case and accents.

## Playback

- **Starting:** tapping a song plays it with the rest of the list it was in (album, artist or all
  songs) as the queue.
- **Shuffle all:** a button above the song list.
- **Mini player:** a bar above the navigation shows the cover, title, artist and play/pause,
  with a thin progress line. Tapping it opens the full player.
- **Full player:**
  - Large artwork, title, and the song's artists (0.14.5).
  - Seek slider with elapsed and remaining time.
  - Previous, play/pause and next; shuffle and repeat (off, all, one).
  - A queue sheet where you can jump to any track.
- **Artwork:** the player uses artwork embedded in the file (Media3 reads it); the library uses
  album thumbnails. Embedded art is decoded at the size shown (it is often thousands of pixels
  across), and album thumbnails are kept in memory (16 MB), since lists show the same album many
  times.
- **Audio focus:** pauses for calls and ducks for navigation prompts (Media3 handles audio
  focus). Unplugging headphones pauses ("becoming noisy").
- **Resuming:** `PlaybackService` saves the queue (URI, title, artist, album per track), shuffle and
  repeat to `queue.json` whenever they change. The current track and position go to the small
  `queue-position.json`: when they change, every 10 seconds while playing, when the app is swiped
  away and when the service ends (which waits up to a second for the save). That file names the queue
  it's for, so a position left from another queue is ignored, and a queue saved before 1.0.3 (with the
  position only in `queue.json`) still loads. `QueueStore` (unit tested) encodes and writes both off
  the main thread, in order. When the service starts again it puts the queue
  back, paused. Media3's `onPlaybackResumption` serves the same queue, so Android's media controls
  and Bluetooth "play" resume it too (`MediaButtonReceiver` is declared for that).
- **Progress** is its own flow, ticking twice a second while playing. Only the progress line and
  the seek slider read it, so the rest of the player doesn't recompose with each tick.

## Playlists

- Kept by the app in `playlists.json` (by MediaStore song id), not in MediaStore, whose
  playlists are deprecated and unreliable on Android 12+. Songs that leave the library are
  skipped when shown and stay in the file in case they come back.
- `PlaylistStore` (unit tested) makes and writes edits one at a time, in order. A `playlists.json`,
  `likes.json` or `plays.json` that won't read is renamed to `<name>.unreadable-<time>`, not
  written over.
- **Playlists tab:** New playlist, then every playlist with its song count.
- **Adding:** long-press a song (Songs tab or search) for a sheet with Add to playlist, which
  lists the playlists and New playlist. A song already in a playlist isn't added twice.
- **A playlist:** song count, Play and Shuffle, the songs (long-press to remove one), and Rename
  and Delete playlist in the overflow. Deleting asks first and leaves the songs in the library.

## Widget

- **Now playing (Glance, 4×1, home and lock screen):** album art, title and artist, with
  previous, play/pause and next. The buttons send media button events to Media3's
  `MediaButtonReceiver`, so they work, and resume the saved queue, even when the service isn't
  running. `PlaybackService` writes what's playing to shared preferences and redraws the widget
  as it changes. Tapping elsewhere opens the app.

## Engine (pure Kotlin, unit tested)

- `Library`:
  - Groups songs into albums and artists.
  - Sort keys ignore articles and accents.
  - Track order uses disc then track number (MediaStore `TRACK` is `disc*1000 + track`).
  - Search.
- `formatDuration`.

## Layout

| Window | Layout |
|--------|--------|
| Compact | Bottom navigation (Songs, Albums, Artists), mini player above it; full player as a full screen |
| Expanded | Navigation rail; the full player opens as a side pane next to the library |

## Accessibility

- **Controls:** every control has a label, and play/pause announces its state.
- **Seek slider:** has a label and supports the standard slider accessibility actions.
- **Song rows:** read "title, artist, duration".

## Music on a server (0.4)

Music can play from a Subsonic-compatible server (Navidrome, Gonic, Airsonic and others) instead
of the files on the phone. Requested by the maintainer, who keeps their music in Navidrome.
Jellyfin has its own API, not Subsonic's, and isn't covered.

- **Choosing:** first-run setup asks where the music is: "On this phone" (as before, asks for
  audio access) or "On a server" (asks for the server's address, username and password, then
  checks them). Settings > Source changes it later. One source at a time: the library,
  search and playlists show that source's music.
- **Library:** every song is fetched with `search3` (an empty query pages through the whole
  library, 500 songs a request), falling back to `getAlbumList2` + `getAlbum` for servers that
  don't allow an empty query. It's saved on the phone (`files/server-library.json`), shown at
  once when the app opens, and fetched again in the background each time it opens. Albums,
  artists, search and the app's own playlists work exactly as with local files. Server
  playlists are shown since 0.5 (see below).
- **IDs:** Subsonic ids are strings. Each becomes a stable 64-bit number (a hash, separate for
  songs, albums and artists), so playlists, the queue and the widget work unchanged; the string
  id is kept in the song's URI (`tessera-subsonic:song/<id>`).
- **Playback:** streamed with `stream`. The URI is turned into the real address only when
  playback opens it, with a new salt and token each time, so the queue file never holds a
  credential. **Streaming quality:** original (default), 320, 192 or 128 kbps (`maxBitRate`;
  the server transcodes).
- **Cache:** played songs are kept in an on-phone cache (Media3 `SimpleCache`, least recently
  played removed first) so replays and an unreliable connection don't need the network.
  A fixed 1 GB (since 0.14; downloads, which are never evicted, live elsewhere); Settings >
  Downloads > Clear cache empties it. Media3 also buffers the next song in the queue, so it's cached
  too.
- **Offline and not cached:** the mini player says "Can't play: no connection to the server" in
  the error colour; pressing play tries again.
- **Art:** `getCoverArt` at the size shown, kept in the image cache and on disk
  (`cache/art/`). Media controllers (notification, lock screen, Bluetooth) are other apps that
  load the artwork URI themselves, so server art is served by `ArtProvider`
  (`content://io.github.michaelmassoni.tessera.music.art/<art id>`): exported, read-only, and
  all it returns is cover images. No address or token ever leaves the app.
  When Navidrome can't read an album's art (say, while a library manager is moving files) it
  answers with its generic cover instead of an error. The app fetches that cover once
  (`getCoverArt` with an empty id), never keeps a copy of it, and shows its own placeholder, so
  the real art appears once the server can serve it again. Copies of the generic cover saved by
  older versions are deleted the first time it is known.
- **Plays:** the server is told what's playing (`scrobble` with `submission=false`) and, once
  half the song or four minutes has played, that it was played, so Navidrome's play counts and
  "recently played" stay right. Failures are ignored.

### Signing in

- **Auth:** Subsonic token auth: `t = md5(password + salt)` with a new random salt per request.
  The password itself is never sent.
- **Stored:** address and username in `shared_prefs/music_server.xml`; the password encrypted
  with an AES-GCM key in the Android Keystore. That file is left out of Tessera backups and
  Android backups: a restored phone asks for the password again.
- **Address:** `https://` by default. `http://` is accepted only for addresses on a private
  network: 10.x, 172.16–31.x, 192.168.x, 100.64–127.x (Tailscale and other CGNAT), loopback,
  IPv6 private and link-local, `.local`, `.lan`, `.home.arpa`, `.ts.net` and single-word names.
  The manifest allows cleartext so those work; the app refuses it for anything else.
  User-installed certificate authorities are trusted, for servers with a private CA.
- **Errors**, in words: can't reach the server, wrong username or password, not a Subsonic
  server, server too old. Wrong credentials later show a "Sign in again" banner; an unreachable
  server keeps the saved library and cached songs playing.
- **Test connection** (0.16, asked for by the maintainer): an outlined button under the fields,
  on the setup page and in the Settings sign-in dialog, checks what's in the form without saving
  anything or switching source. It sends one `ping` with the same token auth and HTTP client as
  everything else (asking for the local network first, as Connect does). While it runs the button
  shows a progress indicator and "Testing…", and the fields are locked; the result appears as
  supporting text under the button (a live region, so TalkBack reads it), with a tick in the primary
  colour or a warning sign in the error colour:
  - **Works:** "Connected to Navidrome 0.53.3." from OpenSubsonic's `type` and `serverVersion`
    (the commit hash in brackets dropped); a server without them gives its Subsonic API version.
  - **Wrong username or password:** Subsonic error 40 (or 41, 44).
  - **Can't reach the server** (no route, refused, unknown host), or **timed out** (no answer in
    20 seconds), told apart.
  - **Secure connection failed:** any TLS error (untrusted, expired or wrong-name certificate, or a
    plain-http server at an `https://` address).
  - **Not a Subsonic server:** a page that isn't a Subsonic reply, or a 404 for `/rest`.
  - **HTTP error** with its code, for any other answer outside 2xx without a Subsonic body (a
    proxy's 401, a 502 from a stopped backend).
  - And as for Connect: address problems (not an address, http:// on the internet), server too
    old, local network refused, any other Subsonic error.

  Editing a field clears the result, and Connect replaces it with Connect's own. The mapping is
  `ConnectionCheck` (pure, unit tested with fakes for each outcome); `SubsonicClient` is tested
  against MockWebServer for the HTTP side (status codes, a non-Subsonic page, a timeout, a TLS
  handshake against a plain-http server, a closed port).

### Permissions (server)

| Permission | Why |
|------------|-----|
| `INTERNET` | Only to reach the server the person adds. Nothing else is contacted. |
| `ACCESS_LOCAL_NETWORK` | Android 17 asks before an app reaches the local network. Asked for at sign-in, and once on launch, when the server is on it; the notice above the library says when it was refused. Also used for casting (below). |

## Player, queue, playlists and lyrics (0.5)

Asked for by the maintainer after using 0.4 with their Navidrome library.

- **Playing from:** the player's top bar says where the queue came from: "Playing from album /
  petal", playlist, artist, search, or "your library / All songs". It travels as the queue's
  playlist metadata (`Player.playlistMetadata`), so it survives the app being closed.
- **Shuffle reorders the queue:** turning shuffle on moves the song playing to the top and
  shuffles the rest, in the queue itself, so the queue shows what plays next. Turning it off puts
  back the order from before, with songs added meanwhile at the end. It works the same whichever
  controller turns it on (the notification, Bluetooth). ExoPlayer is given an unshuffled shuffle
  order, and the service reorders with moves so the song never stops (`QueueOrder`, unit tested).
  Starting a new queue with shuffle on shuffles it around the song tapped.
- **Queue:** drag a song by its handle to move it; swipe it away to remove it; tap to play it.
  TalkBack has Move up, Move down and Remove actions. Songs' long-press menu adds **Play next**
  and **Add to queue**.
- **Go to album and artist (0.8):** the full player's overflow menu has **Go to album** and **Go to
  artist**, and tapping the artists under the title lists them and the album (0.14.5; the menu is
  the dependable target; the names are small). Either closes the player and opens the page over
  the current tab. The page is found from the library song (`Library.albumOf` / `artistOf`), else
  by the album id and artist name the player has, so a restored queue still links; with no match
  the entry isn't shown. Artist means the track artist, as shown. A song's long-press menu (Songs,
  search, playlists, an album, an artist) has the same two entries, less the page you're on.
- **Playing from (0.9):** the "Playing from album Fold" title at the top of the full player is a
  button: it closes the player and opens that album, artist or playlist (all songs: the Songs
  tab; search: not a button). The queue keeps the source's id (`PlayingFrom.id`, also in the
  session's playlist metadata and `queue.json`); a queue saved before 0.9 is matched by name, only
  when one album, artist or playlist has it (`sourceId`, unit tested).
- **Swipe up (0.9):** dragging the mini player up brings the full player up with the finger; let go
  a quarter of the way up (or flick) and it opens, less and it drops back. Dragging the open player
  down still needs to go a quarter of the way (or a flick) to close it.
- **Explicit (0.8):** an "E" badge after the title of a song the server marks explicit (OpenSubsonic
  `explicitStatus`), in song lists and the full player; TalkBack reads "Explicit". Music on the
  phone has no badge: MediaStore has no explicit field, and reading every file's tags isn't worth it.
- **Landscape (0.8):** when the window is wider than tall (at least 560dp), the full player puts
  the art on the left at the full height and the title, seek bar, controls and lyrics card beside
  it, centred, scrolling if they don't fit. Content is kept clear of a display cutout. In a short
  window (under 480dp tall) the library uses a navigation rail instead of the bottom bar. The open
  album, artist or playlist page survives rotation.
- **Save to playlist:** a button beside the song title (ticked when the song is in one of your
  playlists) opens the playlists with checkboxes: tick to add, untick to remove, or make a new one.
- **Server playlists:** with a server, the Playlists tab shows the server's playlists (`getPlaylists`
  then `getPlaylist` for each, saved with the library). Creating, renaming, deleting, adding and
  removing songs happen on the server (`createPlaylist`, `updatePlaylist`, `deletePlaylist`); the
  change shows at once and the server's playlists are read back after. **Smart playlists**
  (Navidrome's `.nsp`, marked `readonly`) and other people's shared playlists can be played but not
  changed: they say "Can't be edited here", have no edit menu, and aren't offered when adding
  songs. Playlists kept on the phone are for music on the phone.
- **Lyrics:**
  - **From the server first:** OpenSubsonic `getLyricsBySongId` (Navidrome reads lyrics from the
    file's tags or a `.lrc` file next to it), then the older `getLyrics`. Synced lyrics are
    preferred.
  - **Online, if turned on:** LRCLIB (lrclib.net), an open lyrics database with no key or account.
    Off until the person turns it on, from the lyrics card ("Look up lyrics online", which says
    what's sent) or Settings > Lyrics. It's sent the song's title, artist, album and length, and
    nothing else, with a User-Agent naming the app. The exact match (`/api/get`) is tried first,
    then `/api/search`, taking a record within 5 seconds of the song's length (synced first).
  - **Cached** in `cache/lyrics/`. Lyrics are kept; "none found" is kept for a week, and is
    forgotten when online lyrics are turned on. A failure to reach anything isn't remembered.
  - **On the player:** a Lyrics card under the controls shows the line being sung (bold) and the
    next, or the first lines of unsynced lyrics. It follows the song without drawing every frame:
    it waits until the next line is due, and corrects itself each time the player reports the
    position (twice a second).
  - **Full lyrics:** tapping the card opens every line. The line being sung is highlighted and
    kept about a third of the way down; after the person scrolls, following resumes 4 seconds
    later. Tapping a synced line plays from there. Says where the lyrics came from.
  - Not yet: lyrics embedded in local files (MediaStore doesn't expose them).

## Browsing and motion (0.6)

- **Opening albums and artists:** the page slides in a little and fades in; the album cover (or
  artist picture) moves from where it was tapped to the page header (a shared element). Back
  reverses it, and a predictive back gesture shrinks the page as the finger moves. Switching tabs
  cross-fades. While the bigger cover loads, the one already shown stands in, so it never flashes
  the placeholder.
- **Sorting:** a chip above each page. Songs: A to Z, artist, album, recently added, recently
  played. Albums: A to Z, artist, year, recently added, recently played. Artists: A to Z,
  recently added, recently played. Playlists: A to Z, recently played. Remembered per page.
  - Recently added: MediaStore `DATE_ADDED`, or the server's `created`.
  - Recently played: the server's `played`, or this phone's own history (`files/plays.json`,
    written by the playback service as each song starts), whichever is later.
- **Grid or list:** Albums, Artists and Playlists each switch between a grid of covers and a list,
  remembered per page. Playlists show their first song's cover.
- **Album artists:** on by default, the Artists page lists album artists (each album once, under
  the artist it's credited to: the album artist tag, else its most common track artist), so
  featured artists and compilations don't each become an artist. A chip switches back to every
  track artist. Album artists come from MediaStore `ALBUM_ARTIST` or the server's
  `displayAlbumArtist`.
- **Player sheet:** tapping the mini player slides the player up from the bottom. Dragging down
  (from its top bar, or anywhere once its content is scrolled to the top) moves it with the
  finger; let go past a quarter of the way or with a downward flick and it slides away, otherwise
  it springs back. A predictive back gesture lowers it as the finger moves.
- **Shuffle and repeat** show "on" as a filled circle, not just a tint, so it reads in dark theme.
- **Shuffle is immediate:** the service reorders the queue with at most four changes (everything
  but the song playing taken out and put back in the new order). One move per song had sent the
  whole queue to the app for every move, which took seconds for a long queue.

## Android Auto (0.7)

Music is an Android Auto media app (`automotive_app_desc.xml`, `<uses name="media"/>`); no Google
library is involved. `PlaybackService` is a Media3 `MediaLibraryService`, so the car browses it:

- **Browse:** Playlists, Albums (a grid of covers), Artists (album artists unless turned off) and
  Songs, down to songs; playlists, artists and Songs start with Shuffle. The tree is `BrowseTree`
  (pure, unit tested), built from the server's saved library or the phone's music, and rebuilt
  when the car connects.
- **Picking a song** plays its album, playlist or artist from there, with "Playing from" set.
  Shuffle entries queue the list already shuffled.
- **Voice:** "play <album>" plays the album; "play <artist>" shuffles the artist; anything else
  plays the matching songs; just "play music" shuffles everything. The car's search screen lists
  matching songs.
- **Covers** reach the car through `ArtProvider`, which serves server covers and, for music on
  the phone, the system's album thumbnails (`…/local/<album id>`), since the car can't read
  MediaStore itself.
- **Installing outside the Play Store:** Android Auto hides such apps until you allow them: in the
  Android Auto app, tap the version number in Settings ten times to unlock developer settings,
  then turn on "Unknown sources".
- **The root is answered at once (0.10.2):** Android Auto connects as a legacy
  (`android.media.browse`) browser, and Media3 holds the main thread until `onGetLibraryRoot`
  returns. The root used to wait for the library to load, which resumes on the main thread, so
  it never came and the car showed a spinner for good. The library now loads in the background
  and `onGetChildren` waits for it.
- Checked on the emulator by browsing the service with a Media3 `MediaBrowser` (sections, grid
  hint, covers readable by another app, picking a song, voice search, shuffle) and, since 0.10.2,
  with the framework `MediaBrowser` from another app, the path Android Auto takes. A Media3
  browser alone missed the spinner. Not run in the Desktop Head Unit: Android Auto isn't on the
  AOSP emulator.

## Car controls, likes and Recent (0.12)

- **Now-playing buttons** beyond play and skip, for Android Auto and the media notification:
  **Like** (heart), **Shuffle** and **Repeat** (off → all → one). They're custom session commands
  (`onConnect` adds them to Media3's defaults; `onCustomCommand` runs them) shown as media button
  preferences in the overflow slots, rebuilt whenever shuffle, repeat, the song or a like changes.
- **Likes:** a server song's like is its Subsonic **star** (Navidrome shows it as a favourite), so
  it's the same in Navidrome and other clients. `likes.json` keeps this phone's changes on top of
  the server's `starred` until a library refresh shows the server agrees; one that couldn't be
  sent (offline, in the car) is sent again after the next refresh (`LikeStore.sync`). Songs on the
  phone have no server and MediaStore's favourite flag needs a consent dialog per change (useless
  in the car), so for them `likes.json` is the record. `Likes` (pure, unit tested) decides.
- **Heart in the player:** beside save to playlist; filled and in the accent colour when liked.
- **Car root (Auto shows at most four tabs):** **Recent** (Recently played albums, then Recently
  added albums, 12 of each, under Auto's group headings), **Playlists** (Liked songs and All songs
  first, then the playlists), **Albums**, **Artists**. Liked songs plays last liked first, with
  Shuffle. The Songs tab moved into Playlists as All songs.

## Now playing in lists, album options, smooth progress (0.11)

Asked for by the maintainer alongside casting.

- **The song playing is marked** in every song list (Songs, search, album, artist, playlist): the
  row is highlighted, its title is in the primary colour, and a level-bars icon sits beside the
  length. TalkBack adds "playing now".
- **Album and artist pages have More options** in the top bar: Play next, Add to queue, Shuffle
  (albums), Add to playlist (or a new one) and, for an album, Go to artist. Albums also get a
  Shuffle button beside Play. The sheet is the song one (`SongsOptions`), for many songs at once.
- **The seek bar and the mini player's progress move smoothly.** The player is still sampled
  twice a second; between samples `Progress.at` carries the position on from the last sample
  every frame while playing (`rememberSmoothProgress`), so they glide instead of jumping.

## Casting (0.11)

Asked for by the maintainer: cast to Chromecasts, Google TVs, Nest speakers and TVs with Cast
built in. Google's Cast SDK (and Media3's cast module) needs Google Play Services, which Tessera
doesn't use (docs/decisions.md, 2026-11-26), so Music speaks the Cast protocol itself, like
other open-source senders do.

- **The Cast button** is under the playback controls, on the left (since 0.11.2). It opens "Cast to": the devices found on the
  Wi-Fi (TV or speaker icon, by what the device says it can do), "Searching…" while looking, and
  a hint about the same Wi-Fi when nothing turns up. Picking one moves playback there: the queue,
  the song, the position and whether it was playing. While casting the sheet shows the device,
  its volume and "Stop casting", the button shows as connected, and the player says "Casting to
  <device>".
- **What plays where:** the TV runs Google's Default Media Receiver (the stock player with art,
  title and progress). Music on the phone keeps the queue, so shuffle, repeat, the queue sheet,
  Next and Previous work as always, and the next song is sent when one ends.
- **The audio comes from the phone.** Music runs a small web server on the Wi-Fi while casting
  and the cast device fetches each song from it. That serves files on the phone and server songs
  (through the same cache as playing on the phone), so the cast device needs no Subsonic
  password and needn't reach the server itself (a Tailscale-only server still works). Each song
  and cover gets a random, unguessable address, and only the cast device's address may connect.
  The server stops with the cast session.
- **Controls everywhere:** the notification, lock screen, Bluetooth and Android Auto control
  what's casting (the session switches to a remote Media3 player). The phone's volume keys set
  the cast device's volume.
- **Stopping:** "Stop casting", or the cast device going away (switched off, another phone
  taking over, Wi-Fi lost), brings playback back to the phone, paused where it was.
- **Staying awake:** while a cast session is connected, Music holds a partial wake lock and a
  Wi-Fi lock so the phone keeps serving audio and answering the device's heartbeat with the
  screen off.
- **Security:** cast devices use self-signed TLS certificates, so the connection is encrypted
  but the device isn't authenticated (as with other open-source senders). It only ever receives
  song addresses on the phone, never a password.
- **Where it lives:** `core:cast` since Podcasts got casting too (Podcasts 0.3); Music gives it a
  `CastContent` that serves the song and cover through `ServerPlayback`'s data source.
- **Engine (unit tested):** `CastMessage` (the protobuf frame, hand-encoded: no protobuf
  library), `CastProtocol` (the JSON messages and status parsing), `MediaServer` (HTTP with
  byte ranges, tokens and the allowed address) and `RemoteQueue` (what plays next, with repeat).

- **Checked:** unit tests cover the frame, the messages, the media server (ranges, HEAD, unknown
  lengths, the allowed address) and `RemotePlayer` (advancing, repeat, queue edits, errors,
  volume); `CastSession` runs against a fake receiver with a self-signed certificate (launch,
  load, pause, heartbeat, another phone taking over, the device going away). On the API 37
  emulator: the permission prompt, "Allow" from the sheet after a refusal, mDNS queries going out
  while the sheet is open and stopping when it closes, and "No devices found". Not checked on a
  real Chromecast or TV from here: the emulator can't see devices on the Wi-Fi.

### Permissions (casting)

| Permission | Why |
|------------|-----|
| `ACCESS_LOCAL_NETWORK` | Android 17 asks before an app finds or talks to devices on the Wi-Fi: finding cast devices, controlling them and serving them audio. Asked for when the Cast button is first tapped; Music works without it, only casting doesn't. |
| `WAKE_LOCK` | Keeps the phone serving audio to the cast device with the screen off. Held only while casting. |
| `ACCESS_WIFI_STATE` | The Wi-Fi lock (the same). |

### Not yet

- Cast devices in Android's own output switcher (needs a `MediaRoute2ProviderService`).
- Speaker groups (they appear like any device, but untested).
- DLNA / UPnP renderers.

## Player layout (0.11.2)

Asked for by the maintainer, after the way other players lay it out:

- **Top bar:** only Close on the left, "Playing from" in the middle and More options (go to album,
  go to artist) on the right.
- **Under the controls:** the Cast button on the left, with "Casting to <device>" beside it while
  casting, and the queue on the right. No share button.

## Genres (0.13)

The Songs tab has a **Genres** chip beside the sort (another tab would crowd the bar). It opens a
list, then a page of that genre's songs with Shuffle all; the player says "Playing from genre"
and goes back to it. (0.13.0 also had Folders; removed in 0.13.2 at the maintainer's request.)

- **Genres** come from the genre tag (MediaStore `GENRE`; a server's OpenSubsonic `genres`, else
  `genre`). Spellings that differ only in case or spacing are one genre, shown as the most common
  spelling; "Rock; Pop" and "Rock/Pop" put a song under both. Untagged songs aren't listed.
- Songs in a genre play album by album, in track order. `Groups` (unit tested).

## Out of scope for v0.1

- Lyrics.
- Equalizer (added in 0.17).
- Gapless tuning.
- Tag editing.

## First run

See [setup.md](setup.md) for what music asks for the first time it opens.

## Search per tab (0.13.3)

The search bar searches the tab it is on: "Search your songs" lists songs (title, artist or
album), "Search your albums" albums (title or artist), "Search your artists" artists and "Search
your playlists" playlists, shown as that tab shows them (list or grid). Every word must match,
ignoring case and accents. While typing, the settings button becomes a clear button; Back clears
the search. Each tab keeps its own search.

## Small touches (0.13.5)

- Tapping the player in Quick Settings, the notification or the lock screen opens Music on the
  full player (the session activity, `OPEN_PLAYER`).
- The current song's mark is three bars that move while it plays and rest when paused.
- The player's title is one line; a long title scrolls sideways to show the rest.
- The explicit "E" sits before the artist (player and song lists), not after the title, as Spotify shows it.

## Downloads (0.14)

For listening without a connection (a road trip): albums, playlists and Liked songs from a
server can be downloaded. Songs on the phone (local library) need nothing.

- **Download** sits beside Play and Shuffle on an album, a playlist and Liked songs (now the first
  entry in Playlists). On: every song downloads; filled once all are on the phone, with "3 of 12
  downloaded" underneath until then. Off: the songs are deleted, except those another download
  still needs.
- **Kept in step:** after each library refresh, a downloaded playlist's new songs download and its
  removed ones are deleted; liking or unliking a song does the same for Liked songs.
- **On the phone:** `files/downloads/<account>/`, one file per song named by its server id, never
  evicted. Playback uses the file before the network, so it plays with no connection. Files are
  written as `.part` and renamed when complete.
- **Backups** leave the songs out (they can be gigabytes) but hold what was chosen to download.
  Restoring leaves the songs on the phone alone, also with an older backup that has songs in it; the
  next library refresh then downloads what's missing and deletes what the restored choices don't
  need. On a new phone that follows signing in to the server again.
- **In the background:** WorkManager foreground work (dataSync) with a progress notification and
  Cancel; one pass at a time, a new pass replacing a running one. Wi-Fi only by default. A song that
  fails is tried again on the next pass. Notifications are asked for the first time a download is
  turned on (Android 13+).
- **Seeing it:** a small mark before the artist on downloaded songs, and a **Downloaded** chip on
  Songs, Albums and Playlists (once anything is downloaded). Offline, a card says so and songs that
  aren't downloaded are faded (they still play if they happen to be cached).
- **Settings > Downloads** (server only): Download over Wi-Fi only, Download quality (Original,
  320, 192 or 128 kbps; default 320), Remove all downloads (with the space they use; confirmed
  first), and Clear cache (the 1 GB play cache).
- Engine: `Offline` (what the pins need, what to fetch and delete; unit tested).

## Song rows (0.14.1)

In song lists the playing song's moving bars sit before its title (as Spotify shows them), and every
song has a heart on the right, beside its length: an outline, filled once liked; tapping it likes or
unlikes the song (0.14.2). TalkBack reads "Liked" on the row and offers the heart as a "Like" toggle.

## Swipe the art to skip (0.14.3)

On the player, swipe the album art left for the next song or right for the previous one (always the previous
song, unlike the Previous button, which first restarts a song more than a few seconds in). The art follows the
finger; past a quarter of its width, or a quick flick, it slides off and the song changes, otherwise
it springs back. TalkBack gets Next and Previous as actions on the art.

## Artists line and credits (0.14.5)

Under the title the player shows only the song's artists, separated by commas, scrolling sideways
when they don't fit (as the title does). A server joins several artists into one name (Navidrome
uses " • "), and tags use "; " or " / "; `Library.artistNames` splits on those but never on commas
or "&", which are part of names ("Tyler, The Creator"). Tapping the line opens a sheet (as Spotify
does) listing each artist, then the album, each opening its page; an artist the library has no page
for (matched by name: a track artist, else an album artist) is listed but not tappable. With several
artists, the menu's **Go to artist** opens the same sheet.

Album, artist and playlist grid captions sit inset from the cards' rounded corners, which clipped
the first letter of the second line.

## Every credited artist is an artist (0.15)

A song crediting several artists (a server joins them, "Lil Baby • Young Thug"; tags use "; " or
" / ") now counts for each of them in the Artists tab, Android Auto and search: each has a page
listing their own songs and the ones they feature on, and their albums. A name that also has songs
of its own shares that artist's page (and id); one that only features gets a page with an id made
from the name (`Library.trackArtistId`). The combined credit no longer has a page of its own.
"Album artists" (the Artists tab's chip) is unchanged: albums stay under the artist they're
credited to.

Everywhere a song's artists are shown (song rows, the mini player, the queue, the notification,
Android Auto, the widget, album artists in grids and lists) they read "Lil Baby, Young Thug"
(`Library.artistLine`): the player's media item carries the commas, so every screen that reads it
agrees. The full player's artists sheet (0.14.5) now links every artist.

## Equalizer and ReplayGain (0.17)

Asked for by the maintainer on 2026-12-16 (docs/roadmap.md, "Under consideration"). Both change
only Music's own sound, never other apps', and neither applies while casting (the cast device
fetches the file and plays it itself).

### ReplayGain

Songs mastered at different loudness play at about the same level, from tags written by a tagger
(foobar2000, MusicBrainz Picard, `rsgain`, `loudgain`) or measured by the server.

- **Settings > Playback > ReplayGain:** Off (the default, so nothing changes until it's chosen),
  Track (every song at the same loudness) or Album (each album as a whole, keeping its quiet and
  loud songs as the artist meant; songs without an album gain fall back to their track gain).
- **Where the numbers come from:** a server song uses OpenSubsonic's `replayGain` (Navidrome
  measures it on scan); otherwise the file's own tags, read as the song starts playing:
  `REPLAYGAIN_TRACK_GAIN`, `REPLAYGAIN_ALBUM_GAIN` and their `_PEAK`s, from Vorbis comments
  (FLAC, Ogg), ID3 `TXXX` frames (MP3) and iTunes `----` atoms (M4A), any case; Opus's
  `R128_TRACK_GAIN`/`R128_ALBUM_GAIN` (Q7.8 dB against −23 LUFS, raised 5 dB to ReplayGain's
  −18 LUFS reference). The LAME header's ReplayGain field is ignored: few encoders fill it in.
- **Songs without tags** play as they are.
- **No clipping:** a song is never raised past the point where its peak would clip (gain is
  capped at 1/peak). Without a peak tag the gain is applied as tagged, and samples are clamped
  rather than wrapping around.
- **Exactly at the boundary:** the gain changes with the first sample of the next song, also
  between gapless songs, because it's applied in ExoPlayer's audio pipeline (an audio processor
  told which queue item each stretch of audio belongs to), not with the player's volume.
- Changing the setting applies to the song already playing.
- Engine: `ReplayGain` (reading tags, choosing the gain; unit tested) and `ReplayGainProcessor`
  (applies it to 16-bit and float PCM; unit tested).

### Equalizer

- **Settings > Equalizer:** a switch (off by default), a preset, and ten bands from 31 Hz to
  16 kHz, each −12 to +12 dB in 1 dB steps.
- **Presets:** Flat, Bass boost, Bass reducer, Treble boost, Treble reducer, Vocal, Rock, Pop,
  Jazz, Classical, Dance, Hip-hop, Acoustic and Custom. Moving a band turns the preset
  into Custom; Custom remembers its own bands, so trying a preset and going back loses nothing.
- **Sound:** Android's `DynamicsProcessing` effect (API 28, so on every phone Music supports) on
  ExoPlayer's audio session: a ten-band pre-EQ, the preset's input gain lowered by its highest
  boost (so a boost doesn't simply make everything louder), and a limiter at −1 dBFS so what's
  left can't clip. The bands are the same on every phone (Android's older `Equalizer` effect
  offers whatever bands the phone has, often five). Changes are heard at once.
- **A phone without the effect** (it's in AOSP, but a vendor could remove it): the page says
  "This phone doesn't offer an equalizer" and the controls are hidden.
- **Bands** are horizontal sliders, one per row with the frequency and the level ("60 Hz",
  "+3 dB"), so they keep 48 dp touch targets and read well with TalkBack (each slider is named
  after its frequency and says its level) and at 200% font. Disabled while the switch is off.
- Engine: `Equalizer` (bands, presets, the custom curve, input gain; unit tested).

### Settings

`settings.xml` (backed up with the rest): `replay_gain` (Off, Track, Album), `eq_on`,
`eq_preset`, `eq_custom` (ten levels). The playback service listens for changes, so the sound
changes while the settings page is open.

### Not yet

- A pre-amp, and a level for songs without tags.
- Applying either while casting.
