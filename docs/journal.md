# Journal: spec

Package `io.github.michaelmassoni.tessera.journal`. Status: v0.2.

## Goals

A private diary on the phone: one page a day, quick to add to, pleasant to look back on, and closed to
anyone else who picks the phone up. It never uses the network.

It isn't Notes with dates. A note is about something and is filed by label; a page here is about a day, so
there are no titles, labels, checklists or archive, and everything is arranged by date. The maintainer chose
the shape on 2026-12-22 (docs/decisions.md).

## The day

One page for each date, never two. Opening today again later goes back to the same page.

- **Text:** plain, as long as wanted. It saves itself while typing and when leaving. Undo and redo in the top
  bar, for as long as the page is open.
- **Mood:** optional, five faces from Awful to Great. Tapping the chosen one again clears it.
- **Photos:** from the system photo picker (no permission), up to 10 at a time. Each is a copy, at most 2048 px
  on its longer side, so deleting the original doesn't take it out of the journal. Shown in a row above the
  text; tapping one opens it full screen, where swiping moves between the day's photos.
- **Question:** a page without text offers a question to start from ("What made you smile today?"), from a list
  in the app. **Another question** shows the next; **Answer** puts it at the top of the page and opens the
  keyboard. Each date starts on its own question. Can be turned off.
- **Past days** can be written and changed; days to come can't.
- **Date:** the title, shortened when Undo and Redo or large text leave less room; TalkBack reads it in full.
- **Menu:** Share (the text), Delete (with Undo). A page with no text, mood or photos isn't kept.

A day is the date on the phone's clock, and keeps its date when the time zone changes.

## Streak

For someone who finds it hard to write regularly (reviews/2026-12-24-journal-competitors.md). On top of the
timeline, hidden while searching:

- **The streak:** how many days have a page, in a run up to today. Anything on the page counts, a mood alone too.
  Today isn't missed until it's over. **One missed day in any seven doesn't end it**, and isn't counted; a second
  one leaves the days written since the first. Two in a row end it.
- **Only dates matter:** a missed day filled in later repairs the streak, and never makes it shorter.
- **The last seven days**, each with its mood's face or a tick; tapping one opens its page.
- **How was today?** The five faces, until today has a page: one tap is a page. After it, **Add a few words**.
- **Reward:** when the streak grows, the number goes up with a spring and a vibration, once the timeline is back in
  sight, never while writing. The badge changes shape for the day at 3, 7, 14, 30 and 50 days, every hundred and
  every 365. "Your longest yet" when it is.
- **No telling-off:** nothing says a streak was lost. After a break it offers a new start, and the longest so far.
- **Off:** Settings > Writing > Streak. The faces stay until today has a page.

## Screens

- **Timeline (home):** `TesseraSearchTopBar` with Calendar and Settings inside it, then the pages, newest first,
  under a heading for each month. A page shows its day, up to 4 lines, its mood and its first photo. One
  with only a mood shows it larger, beside the day. **Write** (the button) opens today.
- **On this day:** above the timeline, the pages from this date in earlier years, each headed "1 year ago".
  A page of 29 February also shows on 28 February in years without one.
- **Search:** every word typed must be in the page's text, ignoring case and accents, as you type.
- **Calendar:** a month at a time, by swiping, with the arrows, or with **Go to date**. Written days are filled,
  coloured by mood (three colours: bad, okay, good), with the mood's face, so colour is never the only sign.
  Tapping a day opens its page. Weeks start on the locale's first day.
- **Lock:** as in Authenticator.

| Window | Layout |
|--------|--------|
| Compact, medium | One screen at a time |
| Expanded | Timeline or calendar beside the day |

## Privacy

- **Lock:** Settings > Security: Lock with fingerprint or screen lock (off by default), Lock after, Allow
  screenshots (off, which also blanks the recent apps view). The code is Authenticator's, moved to
  `core:settings`.
- **Encrypted on the phone:** every page and photo is sealed with AES-256-GCM. The key is random, made on first
  use, and itself sealed with a key in the Android Keystore, which never leaves the phone. One key for all pages
  rather than the Keystore for each, because the Keystore is slow (years of pages have to open at once). A
  page's date and a photo's name are authenticated with it, so files can't be swapped around. File names are
  dates, so which days were written isn't hidden from someone who can read the app's storage.
- **What the lock doesn't cover:** it closes the screen; it isn't part of the encryption. Someone holding the
  unlocked phone can still make an unencrypted backup from Settings here or from another Tessera app.
- **Notifications** never show what was written.
- **No widget:** a diary doesn't belong on the home screen.
- No `INTERNET` permission. Android's cloud backup and device transfer are off.

## Backups

- **Tessera backups** hold the pages and photos unencrypted (`PortableBackup`), since the key can't leave the
  phone. The list of apps to back up says so.
- **Automatic backups without a password leave Journal out**, like Authenticator, and say so. With a password it's
  in. (An app from before this, running the automatic backups, doesn't know Journal and would include it: all
  the apps have to be updated with Journal's first release.)
- **Export:** a zip with a Markdown file for each page (`2026-12-22.md`, the mood in front matter) and a `photos`
  folder, readable without Tessera. It warns that it isn't encrypted, and asks to unlock if the lock is on.
- **Import** reads the same zip. A date that already has a page is left as it is, and the message says how many.

## Reminder

Settings > Notifications: **Daily reminder**, off at first, with a time (default 20:00). It asks for
`POST_NOTIFICATIONS` when it's turned on. The notification shows the day's question (or "Write in your journal"
when questions are off) and opens today. With a streak of two days or more the title is "Keep your 12-day streak going".
Its buttons, Good, Okay and Bad, set the mood of the day it was about without opening the app (Android asks to unlock
the phone first), and never replace one already chosen; it then shows the streak for 20 seconds. That holds with
the app's lock on too: it adds to the journal but shows nothing from it. It isn't shown when today already has a page. The alarm is inexact, so
it needs no alarm permission and may come a few minutes late; one missed while the phone was off isn't shown.

The timeline offers the reminder once there's a page, until it's answered or set in Settings.

## Data and engine

- `no_backup/journal/`: `key`, `entries/<date>` (sealed JSON with a version, through `DataFile`), `photos/<id>.jpg`
  or `.png` (sealed). Pages are held in memory; photos are read when shown.
- **The key won't open** (Android lost it), or is missing while there are pages: the app says so, keeps every
  file, and writes nothing until a backup is restored.
- **One damaged page** is set aside by `DataFile`; the others are unaffected, and no photos are tidied away.
- **A restore** is built beside the old journal and swapped in whole.
- Photos no page uses are deleted when the app starts, so Undo works until then.
- Pure and unit tested: `Entry`, `Timeline` (months, on this day, search), `Streak`, `MonthGrid`, `Questions`, `Reminder`,
  `Sealer`, `JournalStore`, `MarkdownZip`.

## Accessibility

- A page in the timeline reads as its full date, text, mood and photos; a calendar day as its full date, whether
  it's written and its mood.
- The faces are a group of radio buttons named by mood. Each photo's Remove button names the photo's number.
- 48 dp targets; layouts reflow at 200% font size.

## Permissions

- `USE_BIOMETRIC`: the lock.
- `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`: the reminder, and setting it again after a restart.

## First run

See [setup.md](setup.md): the welcome, and the offer to restore a backup.

## Later

See reviews/2026-12-24-journal-competitors.md for what others have. Not yet: sync (Notes' Markdown over WebDAV could be reused, but it would put the text on a server unencrypted,
which needs deciding first), imports from other diaries, formatting, voice, places and weather.
