# Journal: spec

Package `io.github.michaelmassoni.tessera.journal`. Status: v0.4.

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
- **Photos:** from the system photo picker (no permission), up to 10 at a time. Each is a copy, at most 2048 px
  on its longer side, so deleting the original doesn't take it out of the journal. Shown in a row above the
  text; tapping one opens it full screen, where swiping moves between the day's photos.
- **Highlight:** a line of its own for the best of the day, apart from the question and the text. Optional; one alone is
  a page. The timeline shows it with a star.
- **Question:** a page without text offers a question to start from ("What made you smile today?"), from a list
  in the app. **Another question** shows the next; **Answer** keeps it in a card above
  the text and opens the keyboard; the card's cross removes it. The question isn't part of the text: the timeline and
  search leave it out, Share and the export include it, and without an answer or photos the page isn't kept. Pages
  from before 0.4.0 have it in the text; it's moved out when they're read. Each date starts on its own question. From 25 to 31 December
  they're about the year instead. The first and last day of each month, Valentine's Day, 29 February, Easter Sunday
  (Western), Halloween, Christmas Eve and Day, and New Year's Eve and Day start on one of their own. Holidays whose
  date depends on the country are left out, and so are the seasons. Can be turned off.
- **Past days** can be written and changed; days to come can't.
- **Date:** the title, shortened when Undo and Redo or large text leave less room; TalkBack reads it in full.
- **Menu:** Share (the text), Delete (with Undo). A page with no text, highlight or photos isn't kept.

There's no mood tracking: it was removed in 0.3.0 (docs/decisions.md, 2026-12-30). A day from before then with only
a mood keeps it as its text ("Mood: Good"), so it isn't lost and still counts for the streak. Beside text or photos
the mood isn't shown, and goes when the page is next saved.

A day is the date on the phone's clock, and keeps its date when the time zone changes.

## Streak

For someone who finds it hard to write regularly (reviews/2026-12-24-journal-competitors.md). On top of the
timeline, hidden while searching:

- **The streak:** how many days have a page, in a run up to today. Anything on the page counts, a photo alone too.
  Today isn't missed until it's over. **One missed day in any seven doesn't end it**, and isn't counted; a second
  one leaves the days written since the first. Two in a row end it.
- **Only dates matter:** a missed day filled in later repairs the streak, and never makes it shorter.
- **The last seven days**, with a tick on those written; tapping one opens its page. When today has only photos, **Add a few words**.
- **Reward:** when the streak grows, the number goes up with a spring and a vibration, once the timeline is back in
  sight, never while writing. The badge changes shape for the day at 3, 7, 14, 30 and 50 days, every hundred and
  every 365. "Your longest yet" when it is.
- **No telling-off:** nothing says a streak was lost. After a break it offers a new start, and the longest so far.
- **Off:** Settings > Writing > Streak.

## Screens

- **Timeline (home):** `TesseraSearchTopBar` with Calendar and Settings inside it, then the pages, newest first,
  under a heading for each month. A page shows its day, up to 4 lines and its first photo.
  **Write** (the button) opens today.
- **On this day:** above the timeline, the pages from this date in earlier years, each headed "1 year ago".
  A page of 29 February also shows on 28 February in years without one.
- **Search:** every word typed must be in the page's text or highlight, ignoring case and accents, as you type.
- **Calendar:** a month at a time, by swiping, with the arrows, or with **Go to date**. Written days are filled.
  Tapping a day opens its page. Weeks start on the locale's first day.
- **Highlights:** a year's highlights, from January, under their months; tapping one opens its page, and arrows go to
  other years. The star in the calendar opens it at any time. From 25 December to 14 January a card on the timeline
  offers it: this year's until the 31st, then last year's. Not without any highlights.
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
- **Export:** a zip with a Markdown file for each page (`2026-12-22.md`, the date, highlight and question in front matter) and a `photos`
  folder, readable without Tessera. It warns that it isn't encrypted, and asks to unlock if the lock is on.
- **Import** reads the same zip. A date that already has a page is left as it is, and the message says how many.

## Reminder

Settings > Notifications: **Daily reminder**, off at first, with a time (default 20:00). It asks for
`POST_NOTIFICATIONS` when it's turned on. The notification shows the day's question (or "Write in your journal"
when questions are off) and opens today. With a streak of two days or more the title is "Keep your 12-day streak going".
It isn't shown when today already has a page. The alarm is inexact, so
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
- Pure and unit tested: `Entry`, `Timeline` (months, on this day, search), `Streak`, `MonthGrid`, `Questions`, `Occasion`, `Highlights`, `Reminder`,
  `Sealer`, `JournalStore`, `MarkdownZip`.

## Accessibility

- A page in the timeline reads as its full date, text and photos; a calendar day as its full date and whether
  it's written.
- Each photo's Remove button names the photo's number.
- 48 dp targets; layouts reflow at 200% font size.

## Permissions

- `USE_BIOMETRIC`: the lock.
- `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`: the reminder, and setting it again after a restart.

## First run

See [setup.md](setup.md): the welcome, and the offer to restore a backup.

## Later

See reviews/2026-12-24-journal-competitors.md for what others have. Not yet: sync (Notes' Markdown over WebDAV could be reused, but it would put the text on a server unencrypted,
which needs deciding first), imports from other diaries, formatting, voice, places and weather.
