# Roadmap to 1.0

Written 2026-11-26 from each app's spec and a check of the code; updated 2026-11-27, 2026-11-29 and
2026-12-16. It replaces [feature-gaps.md](feature-gaps.md) (2026-11-19/20), which is kept as a
record. Strike items through when they ship, with the version.

## Where things stand (2026-12-16)

Every P1 and P2 from the 2026-11-26 review has shipped. Since 2026-11-29 the maintainer has used the
apps daily on their Pixel and bugs have been fixed as they were reported (no open GitHub issues). What
stands between most apps and 1.0 is now outside the code: final icons, the `androidx.pdf` decision,
and the hand accessibility pass. F-Droid submission is separate from 1.0 (decided 2026-12-16).

Shipped since the last update (2026-11-29):

- **Authenticator** 0.1 to 0.1.2 (a pasted `otpauth://` link fills the Enter key form).
- **Wallet** 0.2 (card pictures, logos from Wikidata), 0.2.1.
- **Health** 0.1 to 0.1.2 (Health Connect dashboard, steps, own measurements, habits).
- **Gallery** 0.10.0: opens Pixel Camera's thumbnail (opt-in).
- **Clock** 0.11.0: naps, Expressive alarm details, vibrate by default; 0.11.1: naps under Sleep.
- **Sports** 0.7.0: box score, live scores that keep up during games.
- **Feeds** 0.4.4: says what a refresh brought; 0.5.0: Source & sync page, Test connection for yarr.
- **Music** 0.15.2: Navidrome's generic cover kept out of the art cache; 0.16.0: Test connection.
- **Calendar** 0.12.0: default calendar for new events.

**Checked on the maintainer's phone (2026-12-16):** Gallery motion photos and mid-video trims, MMS
receiving. No issues.

## Next, in this order

1. **Decide `androidx.pdf` for Files.** Still `1.0.0-beta01` on 2026-12-16 (no beta02, RC or
   stable since 2026-08-26). Either accept the beta for Files 1.0 in `decisions.md`, or ship Files
   last and hope for stable.
2. **Real-phone checks still open:** Phone call waiting, Bluetooth and proximity; the Podcasts widget
   on a home screen.
3. **Hand accessibility pass:** TalkBack order and 200% font, wave 1 apps first.
4. **Under consideration (2026-12-16), see below:** Music equalizer and ReplayGain, Phone voicemail
   and call screening, Recorder transcription.
5. **New apps:** Health's next item is the widget (`docs/health.md`, "Roadmap after 0.1"). Wallet's
   Google Wallet importer waits on a Takeout sample. Authenticator needs RFC 4226/6238 test vectors
   and a round-trip test per importer before 1.0 (its tests are among the thinnest, for the most
   security-critical code).

**Waiting on GitHub Support:** purging the old PR refs #90 to #167 after the history rewrite of
2026-11-27.

## Under consideration (2026-12-16)

Researched at the maintainer's request; nothing here is agreed yet.

| App | Item | Feasible? | Notes |
|-----|------|-----------|-------|
| Music | Equalizer | Building (0.17, started 2026-12-16) | `DynamicsProcessing` on ExoPlayer's audio session: ten bands the same on every phone, presets, a limiter; Settings > Equalizer. Doesn't apply while casting. Spec: docs/music.md. |
| Music | ReplayGain | Building (0.17, started 2026-12-16) | Tags or OpenSubsonic's `replayGain`, applied by an audio processor in ExoPlayer's sink so the gain changes exactly at the song boundary (gapless too): Off, Track, Album under Settings > Playback. Spec: docs/music.md. |
| Phone | Voicemail button | Yes | Long press 1 calls voicemail (`TelephonyManager.getVoiceMailNumber`). Small. |
| Phone | Visual voicemail | Maybe | `VisualVoicemailService` plus an OMTP IMAP client; only if the maintainer's carrier offers OMTP visual voicemail (check whether Google's Phone app shows a voicemail tab on that SIM). Needs network access. Several sessions, all testing on the phone. |
| Phone | Call screening (rules) | Yes | `CallScreeningService`: silence or decline unknown numbers, numbers not in Contacts, hidden numbers, or a prefix list, with a notification and an optional SMS reply. |
| Phone | Google-style Call Screen, Hold for Me, call recording | No | All need the call's audio, which Android gives only to privileged system apps (`CAPTURE_AUDIO_OUTPUT`). |
| Recorder | Transcription | Built (0.4, 2026-12-16) | whisper.cpp from source, base.en model (57 MB) downloaded once when turned on. Spec: docs/recorder.md; decision 2026-12-16. Still to check on the Pixel: speed on arm64. |

## What 1.0 means

An app reaches 1.0 when:

1. **Parity:** someone switching from the built-in app (Pixel and Samsung, plus popular
   open-source ones) doesn't miss anything they use every week.
2. **Tested on a real phone:** the maintainer's Pixel, not only the emulator, for anything the
   emulator can't do.
3. **Accessible:** TalkBack order, font scaling to 200% and 48 dp touch targets checked.
4. **No pre-release dependencies** (or an exception accepted in `decisions.md`).
5. **Final icon:** the commissioned human-drawn icon.
6. **No open P1s.**

**Decided 2026-11-26:**

- **1.0 is English-only.** All strings are in `strings.xml` already, so translations can follow.
- **F-Droid:** everything is ready (docs/fdroid.md). Submission waits until about 2027-02-19,
  because F-Droid asks for three months of active development (the first commit was 2026-11-19).
  Until then, releases go out through GitHub and Obtainium only.

**Decided 2026-11-27:** the remaining P3s not listed under "Next session" are dropped: unit
converter, timer starter widget, Tasks subtasks, Android Auto showing the chosen icon, Podcasts
widget, Miniflux and FreshRSS in Feeds, notes from the lock screen, ringtone per contact, Gallery
slideshow and hidden albums, Messages voice messages, Phone speed dial. Baseline profiles are on
hold. (The Podcasts widget shipped anyway in 0.6.0, on 2026-11-29.)

**Priority:** P1 is expected by nearly everyone, or broken without it. P2 is common and missed by
many. P3 is nice to have.

## Suite-wide

| Item | State | Notes |
|------|-------|-------|
| Real-phone pass | Mostly done | ✅ Music and Podcasts in Android Auto, Feeds against yarr, Music Cast, Phone calls (2026-11-26/27), MMS sending (2026-11-27), MMS receiving, Gallery motion photos and trims (2026-12-16). Still to do: Phone call waiting, Bluetooth and proximity; Podcasts widget. |
| Accessibility audit | Partly | TalkBack quick actions done (#147). Every preview is checked by Google's Accessibility Test Framework (`core:testing`); findings fail the build since 2026-11-29 (#190). Still to do: TalkBack order and 200% font by hand on the phone. |
| material3 | ✅ 1.5.0 stable (2026-11-26) | |
| Compose 1.13 (BOM 2026.11.01) | ✅ 2026-11-26 | compileSdk 37.1. F-Droid recipes need `platforms;android-37.1`. |
| `androidx.pdf` `1.0.0-beta01` (Files) | Pre-release | Checked 2026-12-16: still the newest (released 2026-08-26). Decide: accept for Files 1.0 or wait. |
| Final icons | Delivered 2026-12-16, in the apps for review | `scripts/launcher-icons.sh` turns each glyph into the Colour, Light, Dark and monochrome icons. Traced from the artist's PNGs (the brief asked for SVGs). |
| Performance on a device | Not measured | The 2026-11-22 scan was by reading code. Check cold start and scrolling in Gallery and Music with real libraries before 1.0. |
| Baseline profiles | On hold | Decided 2026-11-27. |
| F-Droid submission | Ready, waiting | About 2027-02-19 (see above). Not part of 1.0. |
| ~~StrictMode in debug builds~~ | ✅ | `core:settings`. |
| ~~Launcher shortcuts~~ | ✅ | Calendar, Clock, Contacts, Files, Gallery, Messages, Notes, Phone, Podcasts, Recorder, Tasks. |
| ~~Quick Settings tiles~~ | ✅ | Clock (stopwatch, timer), Notes (new note), Recorder. |

## Apps

Current versions on 2026-12-16: Authenticator 0.1.2, Calculator 0.4.3, Calendar 0.12.0, Clock 0.11.1,
Contacts 0.7.1, Feeds 0.5.0, Files 0.8.5, Gallery 0.10.0, Health 0.1.2, Messages 0.11.1,
Music 0.16.0, Notes 0.7.1, Phone 0.11.2, Podcasts 0.6.1, Recorder 0.3.1, Sports 0.7.0, Tasks 0.6.3,
Wallet 0.2.1, Weather 0.8.6.

| App | State | Still to do before 1.0 |
|-----|-------|------------------------|
| Calculator | Complete for its spec | Icon |
| Clock | Complete; naps (0.11) | Icon |
| Weather | Complete for its spec. Radar stays out (no free source). | Icon |
| Sports | Complete; box score (0.7). WNBL has no source. | Icon |
| Recorder | Trim (0.3), transcription with whisper.cpp (0.4) | Icon; transcription on the maintainer's Pixel (arm64 speed) |
| Tasks | Complete for daily and medication use | Icon |
| Music | Genres, offline downloads, Test connection (0.16) | Icon. Equalizer and ReplayGain under consideration. |
| Calendar | Search (0.10), default calendar (0.12) | Icon |
| Files | Background copies, zip, bookmarks, archives (0.8) | Icon; `androidx.pdf` decision |
| Podcasts | Widget (0.6), new-episode notifications | Icon; widget on a real home screen |
| Feeds | Swipe between articles (0.4), Test connection (0.5) | Icon |
| Notes | Links, colours, reminders, images (0.7) | Icon |
| Contacts | Photos, merge, QR (0.7) | Icon |
| Gallery | Search, drag to select, motion photos, video trimming, Pixel Camera thumbnail (0.10). Checked on the phone 2026-12-16. | Icon |
| Messages | Search, links, delivery reports (0.11). MMS checked on the phone 2026-12-16. RCS is out of scope (no open API). | Icon |
| Phone | Recents search, dual SIM, swipe to answer (0.11) | Icon; call waiting, Bluetooth, proximity on the phone. Voicemail button and call screening under consideration. |
| Authenticator | 0.1: codes, imports, app lock, encrypted backup | Test vectors and importer tests; time in daily use |
| Wallet | 0.2: cards, pictures, logos | Google Wallet importer (needs a Takeout sample) |
| Health | 0.1: dashboard, steps, habits | Widget, then the spec's "Roadmap after 0.1" |

## Order

1. `androidx.pdf` decision; remaining phone checks; hand accessibility pass on wave 1.
2. Decide the items under consideration, and spec the agreed ones in each app's doc.
3. Authenticator tests, Health widget.
4. **1.0 gate:** final icons. F-Droid submission (about 2027-02-19) follows on its own schedule and doesn't hold back a 1.0. Ship in waves: Calculator,
   Clock, Weather, Sports, Recorder and Tasks first; then Notes, Contacts, Calendar, Files, Feeds,
   Music, Podcasts, Gallery, Messages, Phone; Authenticator, Wallet and Health when they've had
   time in use.
