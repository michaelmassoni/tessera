# Health: spec

Package `io.github.michaelmassoni.tessera.health`. Status: v0.1 (2026-12-01). What 0.1 leaves for
later is listed under Roadmap after 0.1.

## Goals

Replaces Google's health app (Google Health, before it Google Fit and the Fitbit app) as the place
to see how you're doing: a dashboard of steps, sleep, heart rate, weight and the rest, with charts
over time, and habits tracked beside them. No account and no cloud. Nothing leaves the phone.

Health data lives in **Health Connect**, Android's on-device health store, so a watch's app, a scale's
app and Tessera Health all read and write the same records, and none of them needs Google's servers.
Health also counts steps itself with the phone's step sensor, so a phone without a watch needs no
other app.

Out of scope for v0.1: workouts with GPS routes, a period tracker (later, see Roadmap), Wear OS,
nutrition logging, medications, goals other than steps and habits, sharing with other people,
any sync off the phone.

### What Health can't fix

Health keeps what it records on the phone. Data that comes from a Google or Fitbit device (Pixel
Watch, Fitbit) reaches Health Connect through Google's app, which has already sent it to Google; the
same goes for Samsung Health and Samsung's servers. To keep health data from Google entirely, use the
phone's own step counting, enter readings by hand, or use a watch or scale whose app writes to Health
Connect without an account (Gadgetbridge for many watches and bands). Settings > Data sources says
this plainly and shows which apps write what.

## Data

Two stores:

- **Health Connect** holds the standard health records. Read and written: steps, sleep sessions,
  resting heart rate, weight, body fat, blood pressure, blood glucose, oxygen saturation and body
  temperature. Read only: distance and active calories. Every record Health writes carries a
  `clientRecordId`, so editing or deleting it changes the same record. Records other apps wrote are
  shown with their app's name and can't be changed here.
- **Health's own file** holds what Health Connect has no type for: habits and their check-ins,
  custom measurements (mood, energy, pain, anything with a number or a 1 to 5 scale), the dashboard's
  layout, goals, and the daily step totals from the phone's sensor before they're written to Health
  Connect. One JSON file (`health.json`), written atomically, as Wallet does: entries made by hand
  stay small even over years. The suite backup covers it.

Readings are never copied out of Health Connect into Health's file: Health Connect stays the single
source, and the suite backup doesn't hold health records (Health Connect has its own export, linked
from Settings).

### Where Health Connect isn't there

Health Connect is built into Android 14 and later. On Android 12 and 13 (our minSdk is 31) it's a
separate app from Google Play. Without it Health still works for habits and custom measurements, and
says once, on the dashboard, that the health records need Health Connect (with a link to install it
when an app store is there). Health doesn't keep its own copy of steps, weight and the rest instead:
two stores of the same records is what Health Connect exists to avoid.

### Steps from the phone

**Count steps on this phone** (offered on Today when no other app writes steps; Settings > Data
sources) uses the step counter sensor (`TYPE_STEP_COUNTER`), which the phone keeps counting at low power. A
periodic WorkManager job (every 15 minutes, and at boot, since the counter restarts at zero after a
reboot) reads the counter and writes the steps since the last read to Health Connect as a
`StepsRecord` for that interval. No foreground service and no notification. When another app also
writes steps, Health Connect's own priority list (in its settings, linked from Health) decides which
source counts; Health adds them up per day with Health Connect's aggregate API, which already avoids
counting the same steps twice.

## Screens

- **Today** (the dashboard): a top bar with today's date and Settings. Then:
  - A card to **connect Health Connect** while Health may read nothing (or to install it on Android
    12 and 13), and a card offering to **count steps with this phone** while that's undecided, the
    phone has a step counter and no other app writes steps.
  - **Habits for today**, as chips to tick off (a tap adds a check-in; a habit done once a day is
    unticked by a second tap), so the daily action is one tap. "All habits" opens the list.
  - **Tiles**: steps (a ring against the goal), then each metric with data in the last 30 days, then
    each custom measurement. A tile shows the value (today's total, or the latest reading with its
    date when not today), how it compares with the user's usual (the median of the 30 days before)
    and a sparkline of the last 14 days.
  - **Add** (an Expressive `FloatingActionButtonMenu`): Weight, Blood pressure, Sleep, Other
    measurement (the other metrics, custom measurements and a new one), New habit.
- **Metric**: one metric or custom measurement over **Week, Month, Year** (segmented buttons): the
  average (a day, for totals), lowest and highest for the period, a chart (bars for totals and sleep,
  with the goal dashed; a line with points for readings, a band for each day's range and a second
  line for diastolic pressure), then the days (for totals) or the records with time and source app.
  Records Health wrote open the entry sheet to edit or delete.
- **Entry sheet**: a value in the user's units (systolic and diastolic for blood pressure; 1 to 5
  for a scale) and when it was measured, or for sleep when it started and ended. Values outside a
  plausible range aren't saved.
- **Habits**: every habit with its streak and a 13-week grid of days (a contribution graph), archived
  habits under a divider. **Habit**: name, icon, colour from the theme, schedule (every day, certain
  weekdays, or N times a week), a target count per day (default 1), an optional reminder time, and
  the history grid, current and best streak, and completion rate.
- **Measurement types**: custom measurements (name, unit or 1 to 5 scale, decimals), added from
  Settings or straight from Add.
- **Settings**: Goals (daily steps, default 8,000; sleep, default 8 h), Data sources (count steps on
  this phone; Health Connect's own settings, where its permissions, sources and export are; where
  your data goes), Units (weight, temperature, blood glucose, distance; defaulting from the phone's
  country), Measurements (the custom ones, to delete), then the shared Appearance, Backup & import
  and About.

Wider screens get more tile columns (adaptive, 170 dp each).

Charts are drawn with Compose `Canvas`, as Weather's are. They don't move into a shared `core:chart`
in 0.1: Weather's charts (temperature curves, rain bars by hour) share no code with these yet.

## Habits

- A **check-in** is a date, a count and an optional note. A habit with a target of 3 a day is done
  for the day at 3.
- A **streak** counts scheduled days in a row that were done; days the schedule skips don't break it.
  "N times a week" counts weeks instead. Today not done yet doesn't break the streak until the day
  ends.
- **Reminders**: an inexact alarm per habit at its time (no exact-alarm permission), with **Done**
  on the notification to check in without opening the app. No reminder for a habit already done, or
  not due, that day. Alarms are set again after a restart, a time or zone change and an update.
- Habits that a Health Connect record can complete ("Walk 10,000 steps", "Sleep 7 h") count as done
  on any day the record meets the goal; steps and sleep only.

## Widget

A home screen widget (Glance, 3 × 3 by default, resizable) for the day at a glance. Added
2026-12-19 (Roadmap after 0.1).

- **Steps** against the goal at the top: "6,240 / 8,000" and a bar. Tapping it opens Today.
- **Today's habits** below, one row each, in the order Today shows them: the habit's name, a
  checkbox, and "1/3" for a habit with a target above 1. Ticking does what Today's chip does: it adds
  a check-in, or takes back a once-a-day habit that's done. The same habits as Today: scheduled today
  or done today (weekly habits every day), not archived.
  Habits with an automatic goal (steps, sleep) aren't listed: they tick themselves.
- No habits today: "Nothing due today" (as on Today), and tapping it opens the app.
- Anywhere else opens the app. The widget redraws when habits change (in the app, from a reminder's
  Done or from the widget), after each step count, and every 30 minutes so a new day starts clean.
- **Where steps come from.** Health Connect only lets an app read while it's in the background with
  `READ_HEALTH_DATA_IN_BACKGROUND`. With it, the widget reads today's total itself. Without it, the
  widget shows the total Health last read in the foreground, if that was today, and says "Open
  Health to update" when it wasn't. Tapping steps then asks for the permission (Health Connect's
  own screen, which lists only what's missing). Without step access at all, the steps row is left out.
- Colours from the wallpaper (Glance's dynamic theme), dark with the system.
- Accessibility: each checkbox is named "<habit>, Done today" or "<habit>, Not done today" (Today's
  chip words); the steps row reads
  "6,240 of 8,000 steps".

## Imports and exports

Settings > Backup & import > **Export habits and measurements**: a zip of `habits.csv`,
`checkins.csv` and `measurements.csv`. Health Connect's records aren't in it: Health Connect exports
them itself (Settings > Data sources > Health Connect).

## Permissions

- **Health Connect permissions**: read for each metric above, write for the ones Health writes, and
  `READ_HEALTH_DATA_HISTORY` where Health Connect offers it (otherwise it gives only the 30 days
  before access was granted). Asked from Today's Connect card, in Health Connect's own screen.
  Health Connect requires a privacy screen from every app that asks: `PrivacyActivity`, which says
  what this spec's Goals say.
- `READ_HEALTH_DATA_IN_BACKGROUND` (Health Connect, where it offers it), so the widget can show
  today's steps without the app open. Asked with the others, and from the widget's steps row when
  missing. Without it the widget shows the last total the app read.
- `ACTIVITY_RECOGNITION`, for the phone's step counter, asked when **Count steps on this phone** is
  turned on.
- `POST_NOTIFICATIONS`, for habit reminders, asked when the first reminder is set.
- `RECEIVE_BOOT_COMPLETED`, to read the step counter after a reboot and reschedule reminders.
- **No `INTERNET`.** Nothing in Health uses the network. (WorkManager adds `WAKE_LOCK`,
  `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE` to the merged manifest for its own scheduling.)

## Dependencies

- `androidx.health.connect:connect-client` 1.1.0 (stable; Apache 2.0, part of AndroidX and open
  source, so F-Droid builds it).
- WorkManager, already in the catalog.

## Edge cases

- A reboot mid-day: the counter starts at zero again; the job stores the last value and the boot time,
  and a counter lower than the last value means a reboot, so it counts from zero.
- Days with no data show "No data" in a tile instead of zero, except steps when the phone is counting.
- Time zones: days follow the record's own zone offset (Health Connect stores it), so a flight doesn't
  split one night's sleep across two days.
- Sleep that crosses midnight belongs to the morning it ends.
- A Health Connect permission revoked in Android's settings: the tile says so with a button to grant
  it again, and nothing else breaks.
- Units: stored in SI as Health Connect does; shown in the user's units, entered in them too.
- A habit's schedule changed: past days keep the schedule they had, so old streaks don't change.

## Accessibility

- Every chart has a text alternative: the period's average, range and latest value as the chart's
  description, and the record list below it as real text.
- Tiles are one button each, labelled with the metric, value and comparison ("Steps, 6,240, below
  your usual 8,100").
- Habit chips say whether they're done ("Read, done today", "Stretch, not done").
- The habit grid is decorative for TalkBack; the streak and completion rate say the same in words.
- Chart colours come from the theme and are never the only cue: lines carry points, sleep stages are
  labelled.

## Tests

Unit tests: streaks, best streak, completion and the grid for each schedule (including skipped days,
week-based habits, schedule changes, automatic goals); step counter deltas across restarts; daily
grouping by time zone and sleep crossing midnight; chart buckets and the usual; unit conversions;
the CSV export. Screenshot tests for each screen, including first run and no Health Connect. Health
Connect itself is tested on the emulator (API 37 has it built in): connecting, writing, reading back
and deleting a reading.

## Roadmap after 0.1

Decided with the maintainer on 2026-12-01: their data is the phone's steps and readings entered by
hand (no watch or scale), they track nothing else in Google's app today, and there's no Takeout
export to test an import with. So 0.1 leaves out what only a watch would fill, and the rest waits:

- ~~A **widget**~~ Built 2026-12-19, see Widget above.
- Earlier days on Today; a Day span on Metric; touching a chart to read a value.
- Heart rate through the day, sleep stages, respiratory rate, exercise sessions: worth showing once a
  watch writes them.
- Choosing and ordering Today's tiles.
- Imports: Loop Habit Tracker's CSV; Google Fit / Fitbit data from Takeout, once a sample is in hand.
- Long press on a habit chip for a count or a note.
- **Cycle tracking:** periods and symptoms, written to Health Connect's menstruation records; its own
  lock (the device credential) and left out of the dashboard unless turned on.
- Workouts: start one, time it, write an exercise session.
- Wear OS tile for habits.
