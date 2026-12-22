# Roadmap to 1.0

Written 2026-11-26 from each app's spec and a check of the code; updated 2026-11-27, 2026-11-29,
2026-12-16, 2026-12-21 and 2026-12-22. It replaces [feature-gaps.md](feature-gaps.md) (2026-11-19/20), which is
kept as a record. Strike items through when they ship, with the version.

## Since 1.0 (2026-12-22)

- **The suite check** ([reviews/2026-12-22-suite-check.md](reviews/2026-12-22-suite-check.md)): every item has
  shipped but W2.7. All 19 apps were released with automatic backups (docs/backup.md) on 2026-12-22.
- **Calendar** 1.1: guests and answering invitations, birthdays from contacts. **Notes** 1.1: sync as Markdown
  files over WebDAV. **Messages** 1.6: two SIMs. **Podcasts** 1.1: downloads carry on where they stopped.
- **Health** 1.1 to 1.6: widget, Google Health's look, timed and strength workouts with supersets,
  maps for walks, runs, rides and hikes, workout pages, a weekly summary, habits by week.
- **Messages** 1.1 to 1.5.1: Google Messages' look, conversation details, iPhone reactions, drafts,
  one-time codes, swipe actions, blocked numbers, export and import.
- **Phone** 1.1 to 1.1.1: Home, Contacts and Keypad tabs; names for every saved number.
- **Gallery** 1.1 to 1.2: Markup, with pinch zoom.
- **Sports** 1.1: live scores in a foreground service.
- **Authenticator** 1.0.1: test vectors and four import fixes.
- Build: Kotlin 2.5, AGP 9.5.3, Gradle 9.9.4; `scripts/check-changed.sh`; releases in batches
  (docs/decisions.md, 2026-12-21).

## Where things stand (2026-12-16)

Every P1 and P2 from the 2026-11-26 review has shipped. Since 2026-11-29 the maintainer has used the
apps daily on their Pixel and bugs have been fixed as they were reported (no open GitHub issues). On
2026-12-16 the maintainer shipped all 19 apps as **1.0.0** together, with the final hand-drawn icons
(Light by default). The remaining checks below (phone, hand accessibility pass) carry on as
follow-ups. F-Droid submission is separate from 1.0 (about 2027-02-19).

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

0. **Journal**, then **Translate**, the next new apps: see [New apps](#new-apps-2026-12-22). Nothing is written
   for either yet.
1. **`androidx.pdf` for Files:** Files 1.0 ships on `1.0.0-beta01` (accepted 2026-12-16). Move to
   stable when it comes.
2. **Real-phone checks still open:** Phone call waiting, Bluetooth and proximity; the Podcasts widget
   on a home screen.
3. **Hand accessibility pass:** TalkBack order and 200% font, on every app.
4. **Under consideration (2026-12-16), see below:** Music equalizer and ReplayGain, Phone voicemail
   and call screening, Recorder transcription.
5. **New apps:** Health's widget shipped in 1.1.0 (2026-12-19; `docs/health.md`, Widget). Wallet's
   Google Wallet importer waits on a Takeout sample. Authenticator's tests were filled in on 2026-12-19
   (1.0.1): every RFC 4226/6238/4648/7914 vector, codes checked against openssl, every importer
   field by field, and export → import round trips; they found and fixed four import bugs.

**Waiting on GitHub Support:** purging the old PR refs #90 to #167 after the history rewrite of
2026-11-27.

## New apps (2026-12-22)

The maintainer chose both on 2026-12-22 (docs/decisions.md).

**Journal**, a private diary on the phone, comes first. Only that line is decided. The spec (`docs/journal.md`)
comes before any code, and needs answers to:

- How it differs from Notes, so it isn't Notes with dates: one entry a day or several, a calendar view, looking
  back at earlier years, photos, mood, prompts, a daily reminder.
- Whether it locks, and what the lock protects. Authenticator already has a lock and encrypted storage.
- Whether its entries go in backups without a password, given that Authenticator's don't.
- Whether it syncs, now or later. Notes' format (Markdown files over WebDAV, docs/notes.md) could be reused; its
  code moves to `core:*` only when a second app needs it.

Outside its own folder a new app touches `settings.gradle.kts`, `README.md`, `docs/obtainium.json`, `docs/icons/`,
`fdroid/metadata/`, `scripts/fdroid-metadata.sh` and the number of apps in CLAUDE.md. `git grep -il wallet` shows
how an earlier one did it.

**Translate**, translation on the phone with downloaded language models (as Recorder does for speech), comes
after. Research engines, model licences and download sizes before its spec.

## Left over from the suite check

- **W2.7:** measure cold start and scrolling on the Pixel, then decide on baseline profiles. Needs the phone.
- **Not tried on a real phone or server yet:** choosing a SIM with two SIMs; answering an invitation on a server
  that sends them; Notes sync with OpenCloud or Nextcloud, and its images on any real server; automatic backups to
  a synced folder, after a restart, and an encrypted one restored during first-run setup.
- **Recorder:** `TranscriptStore` still writes its own temporary files instead of using `DataFile`.
- **Proposed in docs/decisions.md, for the maintainer:** Notes as Markdown files; `RECEIVE_BOOT_COMPLETED` and
  `POST_NOTIFICATIONS` in every app; Dependabot and guava.

## Under consideration (2026-12-16)

Researched at the maintainer's request; nothing here is agreed yet.

| App | Item | Feasible? | Notes |
|-----|------|-----------|-------|
| Music | Equalizer | Built (0.17, 2026-12-16) | `DynamicsProcessing` on ExoPlayer's audio session: ten bands the same on every phone, presets, a limiter; Settings > Equalizer. Doesn't apply while casting. Spec: docs/music.md. |
| Music | ReplayGain | Built (0.17, 2026-12-16) | Tags or OpenSubsonic's `replayGain`, applied by an audio processor in ExoPlayer's sink so the gain changes exactly at the song boundary (gapless too): Off, Track, Album under Settings > Playback. Spec: docs/music.md. |
| Phone | Voicemail button | Built (1.0, 2026-12-16) | Long press 1 on an empty keypad calls voicemail (`voicemail:` through Telecom). |
| Phone | Visual voicemail | Maybe | `VisualVoicemailService` plus an OMTP IMAP client; only if the maintainer's carrier offers OMTP visual voicemail (check whether Google's Phone app shows a voicemail tab on that SIM). Needs network access. Several sessions, all testing on the phone. |
| Phone | Call screening (rules) | Built (1.0, 2026-12-16) | `CallScreeningService` while default: Ring, Silence or Decline for numbers not in Contacts, hidden numbers and reported spam; repeat callers within 15 minutes ring; a notification for each declined call. A prefix list and an SMS reply are not built. Still to check on the Pixel: a real screened call. |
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
| `androidx.pdf` `1.0.0-beta01` (Files) | Accepted for 1.0 (2026-12-16) | Still the newest on 2026-12-16 (released 2026-08-26). Move to stable when it comes. |
| ~~Final icons~~ | ✅ 1.0.0 (2026-12-16) | `scripts/launcher-icons.sh` turns each glyph into the Colour, Light, Dark and monochrome icons. Traced from the artist's PNGs (the brief asked for SVGs). |
| Performance on a device | Not measured | The 2026-11-22 scan was by reading code. Check cold start and scrolling in Gallery and Music with real libraries. |
| Baseline profiles | On hold | Decided 2026-11-27. |
| F-Droid submission | Ready, waiting | About 2027-02-19 (see above). Not part of 1.0. |
| ~~StrictMode in debug builds~~ | ✅ | `core:settings`. |
| ~~Launcher shortcuts~~ | ✅ | Calendar, Clock, Contacts, Files, Gallery, Messages, Notes, Phone, Podcasts, Recorder, Tasks. |
| ~~Quick Settings tiles~~ | ✅ | Clock (stopwatch, timer), Notes (new note), Recorder. |

## Apps

Current versions on 2026-12-16: every app is 1.0.0.

| App | State at 1.0 | Still to do |
|-----|-------|------------------------|
| Calculator | Complete for its spec | |
| Clock | Complete; naps (0.11) | |
| Weather | Complete for its spec. Radar stays out (no free source). | |
| Sports | Complete; box score (0.7). WNBL has no source. | |
| Recorder | Trim (0.3), transcription with whisper.cpp (0.4) | Transcription on the maintainer's Pixel (arm64 speed) |
| Tasks | Complete for daily and medication use | |
| Music | Genres, offline downloads, Test connection (0.16), equalizer and ReplayGain (0.17) | |
| Calendar | Search (0.10), default calendar (0.12) | |
| Files | Background copies, zip, bookmarks, archives (0.8) | Stable `androidx.pdf` when it comes |
| Podcasts | Widget (0.6), new-episode notifications | Widget on a real home screen |
| Feeds | Swipe between articles (0.4), Test connection (0.5) | |
| Notes | Links, colours, reminders, images (0.7) | |
| Contacts | Photos, merge, QR (0.7) | |
| Gallery | Search, drag to select, motion photos, video trimming, Pixel Camera thumbnail (0.10), Markup (1.1: pen, highlighter, arrows, boxes, text, redact; Edit and Share from other apps). Checked on the phone 2026-12-16; Markup on the emulator only. | |
| Messages | Search, links, delivery reports (0.11). MMS checked on the phone 2026-12-16. RCS is out of scope (no open API). | |
| Phone | Recents search, dual SIM, swipe to answer (0.11); call screening and voicemail on long press 1 (1.0) | Call waiting, Bluetooth, proximity on the phone. A real screened call on the phone. |
| Authenticator | 0.1: codes, imports, app lock, encrypted backup | Time in daily use (tests done 2026-12-19) |
| Wallet | 0.2: cards, pictures, logos | Google Wallet importer (needs a Takeout sample) |
| Health | 1.6: dashboard, steps, habits, widget, workouts, maps, weekly summary | The spec's remaining roadmap |

## Order

1. Remaining phone checks; hand accessibility pass.
2. Decide the items under consideration, and spec the agreed ones in each app's doc.
3. ~~Authenticator tests, Health widget~~ (both 2026-12-19).
4. ~~**1.0**~~ All 19 apps shipped 1.0.0 together on 2026-12-16, not in waves. F-Droid submission
   (about 2027-02-19) follows on its own schedule.

## Build order (history)

Moved from CLAUDE.md on 2026-12-21.

1. Calculator, Clock, Files
2. Contacts, Notes
3. Gallery, Calendar, Music
4. Phone, Messages (need a real device for testing)
5. Weather, Sports (added 2026-11-21 at the maintainer's request)
6. Tasks (added 2026-11-22)
7. Recorder (added 2026-11-23)
8. Feeds (added 2026-11-26)
9. Podcasts (added 2026-11-25)
10. Authenticator, then Wallet (added 2026-11-29)
11. Health (added 2026-12-01)
