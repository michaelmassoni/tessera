# Roadmap to 1.0

Written 2026-11-26 from each app's spec and a check of the code; updated 2026-11-27 and 2026-11-29. It replaces
[feature-gaps.md](feature-gaps.md) (2026-11-19/20), which is kept as a record. Strike items
through when they ship, with the version.

## Next session: still to do

The 2026-11-27 list shipped on 2026-11-29: ~~Feeds swipe between articles~~ (0.4.0),
~~Recorder trim~~ (0.3.0), ~~Notes images~~ (0.7.0), ~~Gallery drag to select~~ (0.7.0),
~~motion photos~~ (0.8.0), ~~video trimming~~ (0.9.0). The weak spots and additions from the
2026-11-29 review shipped too: ~~Music: every credited artist is an artist~~ (0.15.0),
~~`core:player` shared by Music and Podcasts~~ (Podcasts 0.5.5, smooth seek bar),
~~Podcasts widget and Resume shortcut~~ (0.6.0), ~~app shortcuts~~ (Gallery 0.9.1, Files 0.8.4,
Phone 0.11.1), ~~automated accessibility checks~~ (`core:testing`, see Suite-wide).

Next, in this order:

1. **New apps (agreed 2026-11-29): Authenticator, then Wallet.** Specs first
   (`docs/authenticator.md`, `docs/wallet.md`), then the apps. Authenticator 0.1 and Wallet 0.1 done
   2026-11-29; Wallet 0.2 (card pictures, logos from Wikidata) 2026-11-30. Wallet waits on a Google
   Wallet Takeout sample for a Takeout importer.
2. ~~**Accessibility fixes**~~ from `scripts/accessibility-report.sh` (69 findings in 38 previews on
   2026-11-29: 34 duplicate TalkBack labels, 20 low-contrast texts, 9 small touch targets, 5
   unlabelled items, 1 redundant description). Once the list is empty, make findings fail the build.
   **Done 2026-11-29:** all fixed but Calendar's event grid (accepted in
   `apps/calendar/accessibility-exceptions.txt`); findings now fail the build.
3. ~~Feeds → Podcasts "listen later"~~: dropped 2026-11-29 at the maintainer's request.
4. **Health (agreed 2026-12-01).** 0.1 built 2026-12-01 (`docs/health.md`): Health Connect
   dashboard, phone step counting, own measurements, habits with reminders. Next for it: the list
   under "Roadmap after 0.1" in the spec, starting with the widget.

**Needs checking on the maintainer's phone** (the emulator can't decode video): motion photo
playback (Gallery 0.8.0), trimming a video from the middle (0.9.0, which re-encodes up to the first
key frame), the Podcasts widget on a home screen.

**Waiting on the maintainer's phone:** MMS receiving (sending works); Phone call waiting,
Bluetooth and proximity; delivery reports and swipe to answer on a real carrier.

**Waiting on GitHub Support:** purging the old PR refs #90 to #167 after the history rewrite of
2026-11-27.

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
hold.

**Priority:** P1 is expected by nearly everyone, or broken without it. P2 is common and missed by
many. P3 is nice to have.

## Suite-wide

| Item | State | Notes |
|------|-------|-------|
| Real-phone pass | Music and Podcasts in Android Auto: ✅ 2026-11-26. Feeds against yarr: ✅ 2026-11-26. Music Cast: ✅. Phone calls: ✅ (experimental label dropped 2026-11-27). MMS sending: ✅ 2026-11-27. Still to do: MMS receiving; Phone call waiting, Bluetooth and proximity. | |
| Accessibility audit | Partly | TalkBack quick actions done (#147). Every preview is checked by Google's Accessibility Test Framework (`core:testing`); since 2026-11-29 findings fail the build (#190). Still to do: TalkBack order and 200% font by hand on the phone. |
| material3 | ✅ 1.5.0 stable (2026-11-26) | Was `1.5.0-rc01`. |
| Compose 1.13 (BOM 2026.11.01) | ✅ 2026-11-26 | compileSdk 37.1. F-Droid recipes need `platforms;android-37.1`. |
| `androidx.pdf` `1.0.0-beta01` (Files) | Pre-release | Still the newest on 2026-11-29 (no beta02 or stable). Stable when it ships, or accept the beta for Files 1.0 in `decisions.md`. |
| Final icons | Commissioned | `scripts/launcher-icons.sh` turns each glyph into the Colour, Light, Dark and monochrome icons. |
| Baseline profiles | On hold | Decided 2026-11-27. |
| F-Droid submission | Ready, waiting | About 2027-02-19 (see above). |
| ~~StrictMode in debug builds~~ | ✅ | `core:settings`. |
| ~~Launcher shortcuts~~ | ✅ | Calendar, Clock (new alarm in 0.10, timer, stopwatch), Contacts, Messages, Notes, Recorder, Tasks. |
| ~~Quick Settings tiles~~ | ✅ | Clock (stopwatch, timer), Notes (new note), Recorder. |

## Apps

Current versions on 2026-11-30: Authenticator 0.1.1, Calculator 0.4.3, Calendar 0.11.5, Clock 0.10.1,
Contacts 0.7.1, Feeds 0.4.3, Files 0.8.5, Gallery 0.9.2, Messages 0.11.1, Music 0.15.1, Notes 0.7.1,
Phone 0.11.2, Podcasts 0.6.1, Recorder 0.3.1, Sports 0.6.4, Tasks 0.6.3, Wallet 0.2.0, Weather 0.8.6.

Every P1 and P2 on this roadmap has shipped (except the real-phone checks above).

| App | Shipped since 2026-11-26 | Still to do |
|-----|--------------------------|-------------|
| Calculator | ~~cursor editing, paste~~ (0.4) | |
| Clock | ~~gradual alarm volume~~ (0.7), ~~New alarm shortcut~~ (0.10), ~~tiles~~ | |
| Weather | Complete for its spec. Radar stays out (no free source). | |
| Sports | Complete for its spec. WNBL has no source. | |
| Recorder | ~~trim a recording~~ (0.3) | |
| Tasks | Complete for daily and medication use. | |
| Music | ~~Genres~~ (0.13; Folders removed in 0.13.2 at the maintainer's request), ~~offline downloads~~ (0.14), liked hearts, swipe the album art to skip | |
| Calendar | ~~search events~~ (0.10) | |
| Files | ~~background copies and moves, zip, bookmarks~~ (0.7), archives open in Files (0.8) | |
| Podcasts | ~~new-episode notifications~~ (0.5) | |
| Feeds | Works against yarr. ~~Swipe between articles~~ (0.4) | |
| Notes | ~~links, colours, reminders~~ (0.5), ~~images~~ (0.7) | |
| Contacts | ~~photos, merge duplicates, several addresses~~ (0.5), ~~share as a QR code~~ (0.7) | |
| Gallery | ~~search~~ (0.6), ~~drag to select~~ (0.7), ~~motion photos~~ (0.8), ~~video trimming~~ (0.9), ~~shortcuts~~ (0.9.1) | Motion photos and mid-video trims on a real phone |
| Messages | ~~search inside messages, contact photos~~ (0.7), ~~links~~ (0.9), ~~retry a failed SMS, delivery reports, select part of a message~~ (0.11) | MMS receiving on a real phone. RCS is out of scope (no open API). |
| Phone | ~~recents search, reply with message, dual SIM~~ (0.9), ~~copy and paste~~ (0.10), ~~swipe to answer~~ (0.11) | Real-phone: call waiting, Bluetooth, proximity |

## Order

1. **Next session list** above: Authenticator, Wallet, accessibility fixes.
2. **Real-phone checks:** MMS receiving; Phone call waiting, Bluetooth and proximity.
3. **Suite polish:** full accessibility audit.
4. **1.0 gate:** `androidx.pdf` stable (or the exception), final icons, F-Droid submission (about
   2027-02-19). Ship in waves: Calculator, Clock, Weather, Sports, Recorder and Tasks first.
