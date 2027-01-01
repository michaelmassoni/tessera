# Health: spec

Package `io.github.michaelmassoni.tessera.health`. Status: v0.1 (2026-12-01). What 0.1 leaves for
later is listed under Roadmap after 0.1.

## Goals

Replaces Google's health app (Google Health, before it Google Fit and the Fitbit app) as the place
to see how you're doing: a dashboard of steps, sleep, heart rate, weight and the rest, with charts
over time, and habits tracked beside them. No account and no cloud. Nothing leaves the phone; only a walk's map downloads tiles (Routes).

Health data lives in **Health Connect**, Android's on-device health store, so a watch's app, a scale's
app and Tessera Health all read and write the same records, and none of them needs Google's servers.
Health also counts steps itself with the phone's step sensor, so a phone without a watch needs no
other app.

Out of scope for v0.1: a period tracker (later, see Roadmap), Wear OS,
nutrition logging, goals other than steps and habits, sharing with other people,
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
  resting heart rate, weight, body fat, blood pressure, blood glucose, oxygen saturation, body
  temperature and exercise sessions (workouts). Read only: distance and active calories. Every
  record Health writes carries a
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

- **Today** (the dashboard; redesigned 2026-12-20 after Google Health's current look): a top bar
  titled **Today**, with an **Edit** tonal button (Editing Today, below) and Settings. No date: the detail pages say which day they show. Then:
  - A card to **connect Health Connect** while Health may read nothing (or to install it on Android
    12 and 13), and a card offering to **count steps with this phone** while that's undecided, the
    phone has a step counter and no other app writes steps.
  - A **workout in progress** card while one runs (see Workouts), to go back to it.
  - **Tiles**, in the order and sizes the user chose (see Tiles).
  - **Log** and **Start**, two wide tonal buttons. Log opens a sheet: Weight, Blood pressure, Sleep,
    Workout (one done earlier), Other measurement (the other metrics, custom measurements and a new
    one), New habit. Start opens the workout picker. No floating Add button: Log replaces it.
  - **Habits for today**, on a raised surface below, as chips to tick off (a tap adds a check-in; a
    habit done once a day is unticked by a second tap), so the daily action is one tap. "All habits"
    opens the list.
- **Editing Today** (changed 2026-12-20 at the maintainer's request: in place, by dragging, not a
  list): Edit turns Today into its edit mode, with **Done** and **Reset** (the default back) in the
  top bar instead of Edit and Settings; Log, Start and the habits step aside. Each tile:
  - **press and hold, then drag** to move it: the tile under the finger is outlined, and on release
    the dragged tile takes its place;
  - a **resize handle** in its corner: drag outward to make it bigger, inward to make it smaller, or
    tap to go through its sizes (Small, Ring where there's a goal, Wide);
  - a **remove** badge in the other corner.
  Under the tiles, **Add tiles**: a chip for each tile not shown. Back or Done leaves edit mode.
  With TalkBack each tile offers the same as actions (move earlier or later, each size, remove).
- **Metric**: one metric or custom measurement, laid out like Google Health's detail page.
  - Connected buttons for **D, W, M, 3M, Y**. Day shows hourly bars for totals (steps, distance,
    calories; read from Health Connect when shown) and the day's readings as points (readings open
    on Week, totals on Day); sleep and
    workouts start at W. Week is the locale's calendar week, Month the calendar month (a bar a day),
    3M the 13 weeks to the current one (a bar or point a week: its days' average) and Year the
    calendar year (a month each, as before).
  - The period's name ("Today", "Yesterday", "This week", "14 – 20 Dec", "December 2026", "2026")
    with previous and next, and **back to today** once moved away. Next stops at the current period.
  - A **headline**: the day's total or latest reading, or the period's average ("6,855 a day").
    With a goal (steps, sleep): "6,240 of 8,000 steps" and how far is left ("1,760 to go", "Goal
    reached"), with a progress arc beside it.
  - The **chart**: value labels on the right, hour or date labels underneath, the goal dashed (bars
    for totals, sleep and workouts; a line with points for readings, a band for each day's range and
    a second line for diastolic pressure). Average, lowest and highest under it, except on Day.
  - Then the days (for totals) or the records with time and source app, newest first. The overflow
    menu has **Add entry** for metrics Health writes. Records Health wrote open the entry sheet to
    edit or delete.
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

### Tiles

Three sizes, after Google Health's dashboard:

- **Ring**: a large ring filling toward a goal, half the width and as tall as three small tiles,
  which stack beside it. Only for what has a goal: **steps** (today against the step goal), **sleep**
  (last night against the sleep goal) and **habits** (today's habits done, "3 of 5"; a tile of its
  own that opens the habit list).
- **Small**: a pill with the icon in a circle, the name and the value. With a goal it fills from the
  left toward it.
- **Wide**: the full width, with the value, how it compares with the user's usual (the median of
  the 30 days before) and a sparkline of the last 14 days. Suits weight and blood pressure, whose
  trend says more than one reading.

Colours come from the theme by kind, never hard-coded: activity (steps, distance, calories,
workouts, habits) the primary container, sleep and custom measurements the tertiary, body and vitals
the secondary. The chart on the metric's page uses the same colour. A tile with no data is grey
(the surface container).

The default: steps as a ring, then each metric with data in the last 30 days and each custom
measurement as small tiles. A metric that gets data later joins the end as a small tile unless the
user removed it. Phones lay tiles out in two columns; wider screens place each group (a ring and the
small tiles beside it, a pair of small tiles, a wide tile) in adaptive columns of at least 340 dp.
The layout lives in Health's own file.

### Workouts

**Start** on Today opens the **Start activity** page (the Workout page; Strength workouts, below). Its **Timed activity**
section lists Walk, Run, Cycle, Hike, Swim, Yoga and Other workout; strength training is logged set
by set instead. The **timed workout screen** shows the type and the time since it began, large, with Pause
or Resume, Finish and Discard. The start and the pauses are saved in Health's own file, so the timer
carries on when the app closes or the phone restarts, with the live notification (below). Walk, Run, Cycle and Hike also map their route (Routes, below). Today shows a card while it runs. **Finish** writes a Health Connect exercise session
(start, end, type, with its pauses as pause segments), then shows it (After Finish, below). Starting asks for Health Connect's exercise
permission first if it's missing.

**Exercise** is also a metric (named Workouts before 1.5.0): minutes a day from every exercise
session, any app's, walks and strength workouts alike, each listed with its type and the type's
icon. Its tile shows today's minutes, as Steps does (a day's sum, not the latest day with any).
Strength workouts alone are on the Workout page's History. "Active minutes" was left alone: in
Google's apps it means any brisk movement, measured, not logged sessions. Log > Workout enters one done earlier (type, start and end), like sleep.
One recorded with Start reads "Recorded in Health", one typed in "Entered in Health". Editing a
recorded one keeps its route, pauses and distance. A strength workout is in Health Connect under an
id of its own, so saving it again replaces it and deleting it in History takes it out of Exercise.

### Routes

Added 2026-12-20 (docs/decisions.md). **Walk, Run, Cycle and Hike** are outdoors: their screen
follows Google Health's, a map on top and three figures below it.

- **Map**: OpenStreetMap, drawn by MapLibre from OpenFreeMap's vector tiles (no key, no account),
  in the theme's colours: the background, parks, water, buildings, paths and roads come from the
  colour scheme, so the map follows the wallpaper and dark mode. Street names only, from zoom 15.
  The route is a primary-coloured line and a dot marks where you are. The map follows the dot until
  you move it; then a button ("Back to your location") brings it back. Attribution (OpenFreeMap,
  OpenMapTiles, OpenStreetMap) is shown on the map as text, in the theme.
- **Duration, Distance and Pace** below it, as Google's labels: "Distance (km)" or "(mi)" in the
  primary colour; pace as minutes a kilometre or mile, averaged over the active time; a ride shows
  **Speed** (km/h or mph) instead. "–" (read "Not yet") until 10 m have been covered. Units follow
  Settings > Units.
- **Recording**: a location foreground service from Start to Finish or Discard, so GPS carries on
  with the screen off; it shows the live notification, which adds the distance ("Walk · 1.24 km",
  updated every few seconds). Fixes come from the GPS through Android's `LocationManager` (no Play
  Services), once a second. A fix less accurate than 25 m is left off the route (it still moves the
  dot), as are fixes under 4 m from the last one (standing still) and jumps faster than 180 km/h. A
  jump that repeats three times means the earlier fix was the wrong one (a stale first fix), so the
  route starts again there in a new line, without the jump's distance.
- **Pauses** break the line: nothing is recorded while paused, and the gap isn't counted.
- The fixes are appended to a file in no-backup storage (a location history isn't something to copy
  to a new phone), so the route survives the app closing; the app starts recording again when
  opened if the system ended it.
- **Finish** writes the exercise session with its route (Health Connect's exercise route), and the
  distance as a distance record with its own id. Without those two Health Connect permissions the
  session is saved without them. Starting an outdoor workout asks for them if missing, after
  location.
- **Location refused**: the map card says "Allow location to map your route, distance and pace" with
  **Allow** (Android's app settings once Android stops asking); the timer works as before, with
  Duration alone. **Location off**: "Turn on location to map your route" with **Location settings**.
  Before the first fix: "Finding your location…".
- Wide screens put the map beside the figures and buttons.

### Workout page

Tapping a workout on the Exercise page opens its own page, whichever app recorded it:

- The day, the times, and where it came from (Recorded in Health, Entered in Health, or "From
  Strava").
- **The map** of its route, fitted to the whole route (drag and zoom; the button fits it again).
  Health's own routes show at once. Another app's route needs Health Connect's consent for that
  session: "Its route was recorded by another app" with **Show route**, which asks.
- **Figures**, those it has: Duration (moving, less pauses), Distance, Pace or Speed, **Climb**
  (metres or feet up, from the route's altitude: a climb counts once it is 3 m above its last low,
  so GPS wobble isn't), Calories (Health Connect's active calories over the session), and **Avg and
  Max heart rate**.
- **Heart rate**: a watch's readings during the workout, through Health Connect, as a line from
  lowest to highest. Without permission to read heart rate the page offers **Show heart rate**,
  which asks for just that.
- **Splits**: each kilometre or mile with its pace and a bar as long as it was quick against the
  quickest; time between segments (pauses, lost signal) isn't counted, and a last part under a
  tenth isn't listed.
- **Edit** (Health's own workouts) opens the sheet as before; deleting from it closes the page.

### After Finish

Added 2026-12-30 at the maintainer's request. **Finish** on a timed workout opens the workout page of
what was just saved (its map, figures and splits), headed "Workout saved", with **Done** at the foot.
Done and back go to Today; Edit works as on the workout page. The buttons are off while it saves.
If it can't be saved, Today says so and the workout is kept, paused. If Health may write exercise but
not read it, Today says "Workout saved" instead. Strength workouts keep their own Save workout screen.

### Weekly summary

**Your week**: last Monday-to-Sunday week against the week before, opened from the card at the foot
of Today or from Monday's notification. Arrows step back through earlier weeks. Cards, those with
data: Steps a day (and days the goal was met), Sleep a night, Exercise in all (and how many
workouts), Distance, Resting heart rate and Weight (the week's last against the last before it),
each with "12% more than the week before" (or 20 min, 2 bpm, 0.3 kg), or "About the same" within a
little; then each habit's days done of the days it asked for (a weekly habit: its target). Wide
screens put the cards in columns.

**The notification**: Monday at 9 (an inexact alarm, set again after a restart, a time change and
an update), "Your week in Health", opening that week. **Settings > Notifications > Weekly summary**
turns it off.

### Weight reminder

Added 2027-01-01 at the maintainer's request. **Settings > Notifications > Weight reminder**, off by default, with its
time (08:00 to start with) under it while it's on. Turning it on asks for notifications; refused, it stays off.

- **The notification**, "Log your weight", comes every day at that time (an inexact alarm, which Android may hold for up to an hour,
  as with habit reminders), on its own channel. Not on a day that already has a weight from any app; seeing that in the background needs
  `READ_HEALTH_DATA_IN_BACKGROUND`, and without it the reminder comes anyway.
- **Log** takes the weight in the notification, in the unit set in Settings, saves it to Health Connect with the time
  it was sent, and shows "Saved · 72.4 kg" for 5 seconds. On a locked phone it asks to unlock first.
- What isn't a weight, or can't be saved, leaves the notification there with the reason.
- **Tapping it** opens Health with the weight sheet. Logging a weight in the app takes the notification away.

### Strength workouts

Added 2026-12-20 at the maintainer's request, after Hevy (the gym log the maintainer uses). Only its
logging: no accounts, feed, followers, sharing, photos, gyms or coaching. Everything stays on the
phone in Health's own file.

**Workout page** (Start on Today), titled **Start activity**. Top to bottom:

- **Workouts**, with **New routine** beside the heading: **Start empty workout**, then the routines as
  one-line cards, so a few of them leave the timed activities in view: the name, **Start** and a ⋮ menu
  (Edit, Duplicate, Delete, which asks first). The exercises aren't listed; Edit shows them.
- **Timed activity** (above) and **History**.

While a workout is in progress, Start empty workout and a routine's Start ask to finish or discard it
first, and Today shows the "in progress" card (as for a timed workout).

**Routine editor**: a name, then the routine's exercises in order. Each has its planned sets
(type, weight, reps, or time and distance for those kinds), a rest time (Off, 15 s to 2 min in
15 s steps, then 30 s steps to 5 min) and a note. **Add exercises** opens the picker. An exercise's ⋮ menu: Move
up, Move down, Replace, Remove. Save is disabled until there's a name and an exercise.

**Exercise picker**: `TesseraSearchTopBar`, then filter chips for equipment and muscle, then
**Recent** (exercises used before, most recent first) and **All exercises** A to Z, each row with
its photo, name and main muscle. Tapping rows selects several; **Add (n)** adds them in that order.
**New exercise** makes one: name, equipment, main muscle and type (below). An exercise's type can't
change afterwards (its history and records depend on it), so the type can only be chosen when making
it. The library's exercises can be renamed (an exercise's ⋮ > Rename on its page); imports from Hevy
use that to keep Hevy's names.

**Exercise types** and the columns they log:

| Type | Columns | Records |
|---|---|---|
| Weight & reps | KG, REPS | Heaviest weight, best est. 1RM, best set volume, best session volume |
| Bodyweight reps | REPS | Most reps in a set, most reps in a session |
| Weighted bodyweight | +KG, REPS | Heaviest added weight, most reps in a set |
| Assisted bodyweight | −KG, REPS | Most reps in a set |
| Duration | TIME | Longest time |
| Distance & duration | KM, TIME | Longest distance, longest time, best pace |

Estimated 1RM is Epley's, weight × (1 + reps ÷ 30), from sets of 1 to 12 reps; past 12 reps it's
not estimated. Volume is weight × reps; assisted and bodyweight sets add none.

**Logging a workout** (Hevy's layout):

- Top bar: collapse (back), the title, a rest-timer button, **Finish**. Under it **Duration**
  (ticking), **Volume** and **Sets** (ticked sets only).
- Each exercise: its photo and name (tap for its page), ⋮ (Move up, Move down, Replace, Rest timer,
  Remove), then **Rest: <time or Off>** and **Note** chips. A routine's note for the exercise shows
  pinned above the sets.
- The sets table: **SET | PREVIOUS | KG | REPS | ✓**. SET is the number, or W, D or F for a warm-up,
  drop set or failure set; tapping it picks the type or removes the set. **PREVIOUS** is the same
  exercise's set at the same position (by number, warm-ups counted separately) in the last finished
  workout that had it, as "50 kg × 12"; tapping it copies it in. The KG and REPS fields show the
  previous values (or the routine's planned ones when there's no previous) as hints. **✓** ticks the
  set; ticking with an empty field takes its hint, and a set with nothing to log can't be ticked.
  A ticked row is tinted with the tone colour, and its fields stay editable.
- **Add set** copies the last set's type and values as hints.
- Below the last exercise: **Add exercise**, then **Discard workout** (asks first).
- An empty workout shows "Add an exercise to start your workout" above Add exercise.

Ticking a set starts the **rest timer** when the exercise has one and the next set isn't a drop set.
A bar above the bottom edge counts down with −15 s, +15 s and Skip. At zero the phone plays the
notification sound and vibrates, and the bar goes. With the screen off the countdown is a
notification (`setChronometerCountDown`) from a short foreground service (`shortService`) that lives
only for the rest, so the sound comes on time without an exact-alarm permission. Android lets a short
service run for three minutes, so after a longer rest the countdown still ends on screen but no alert
sounds with the screen off (an exact alarm would fix it, at the cost of that permission).

The workout (start, pauses, every field typed and ticked) is saved to the file on each change, so it
carries on when the app closes, is killed or the phone restarts.

**Records.** When a ticked set beats the exercise's best from every earlier workout and from the
sets ticked before it in this one, a banner slides down from the top: the exercise's photo and name
and "🏆 Heaviest weight · 60 kg" (one line per record broken). It stays 3 s, with a haptic confirm
and, if Settings allows, a short sound; TalkBack reads it (a polite live region). The set's number
becomes a trophy. Warm-up sets never set records. An exercise's first workout sets its bests
quietly: a record needs an earlier best to beat. Records are worked out from the history each time,
never stored, so editing or deleting a workout keeps them right. Session records (best session
volume, most reps in a session) are checked when the workout is finished.

Set records (the heaviest weight lifted for each number of reps) are shown on the exercise's page
but don't pop up, as in Hevy.

**Finish** opens **Save workout**: the title (the routine's name, or "Workout"), a "How did it go?"
note, Duration, Volume and Sets, the records broken, and **Started** and **Ended** (editable), then
**Save** and **Discard workout**. Ticking Finish with unticked sets that have values asks whether to
drop them. Saving writes a Health Connect exercise session (type strength training, with pauses) as
the timed workouts do, if Health Connect is there. When the workout came from a routine and its
exercises or set counts differ, **Update "<routine>"?** offers to save them (and their last weights
and reps as the plan).

**History**: finished workouts, newest first, each with its title, date, duration, volume and the
exercises' best sets. A workout's page lists every set; its ⋮ offers Edit (the logging screen,
without the timer) and Delete. Deleting one also removes its session from Health Connect.

**Exercise page**: the photo, the muscles and equipment, then a chart of each of the type's records
(one point per workout, over 3 months, a year or all time), the records, the set records, and the
history of that exercise's sets by workout. Its ⋮ > Rename renames it.

**Library**: free-exercise-db (github.com/yuhonas/free-exercise-db, public domain under the
Unlicense), about 870 exercises. `scripts/exercise-db.sh` trims it to name, equipment, muscles and
type, and turns the first photo of each into a 240 px WebP (about 5 MB in all), committed under
`assets/`. Its types: category cardio is Distance & duration, stretching is Duration, equipment
"body only" is Bodyweight reps, the rest Weight & reps; a few are set by hand (assisted pull-ups).

**Import from Hevy** (Settings > Workouts). Hevy's export (Profile > Settings > Export & Import
Data > Export workouts) is a CSV with the header
`title, start_time, end_time, description, exercise_title, superset_id, exercise_notes, set_index,
set_type, weight_kg (or weight_lbs), reps, distance_km (or distance_miles), duration_seconds, rpe`,
dates as "15 Dec 2026, 12:59" in local time and set types `normal`, `warmup`, `dropset`, `failure`.
Rows become workouts by start time. Exercise titles go through a table of Hevy's names to library
exercises (renamed to Hevy's name); an unknown title becomes a new exercise, its type from the
columns it uses. A workout whose start time is already in the history is skipped, so importing
twice adds nothing. The export has no routines; the result says so ("Imported 18 workouts and 27
exercises. Routines aren't in Hevy's export"). Supersets come through (`superset_id`, numbered per workout); RPE is ignored.

### Live notification

Added 2026-12-20 at the maintainer's request. While a workout is in progress an ongoing notification
follows it. A strength workout's looks like Hevy's (changed 2026-12-20 at the maintainer's request): a
quiet, low-importance notification in the Silent section, not an Android 16 Live Update, whose large
card and full-width buttons were too heavy. A timed activity's is a Live Update (2026-12-30).

- **Strength:** the current exercise (the first unticked set, in the order they're done, supersets in
  rounds) as the title, "Set 2/4 · 50 kg × 12 reps" (the set's values or hints), and the exercise's
  photo, round. **Complete set** ticks that set as the app would, starting the rest. During a rest:
  "Rest" with the countdown, "Next: Bench Press · Set 3/4 · …", **+15 s** and **Skip rest**. When every set is ticked:
  "All sets done".
- **Timed:** the type and its time (and distance outdoors), with **Pause** or **Resume**. On Android 16
  QPR1 and later it asks to be a Live Update: a chip in the status bar with the time (or "Paused"),
  and a card near the top of the lock screen and shade. Android 17 shows Duration, Distance and Pace
  (or Speed) side by side in it (`MetricStyle`). Its channel has default importance without sound or
  vibration, so earlier versions don't put it among the silent notifications either.

Tapping it opens the workout. It's a plain ongoing notification, updated when the workout changes
(the system draws the ticking time), so nothing runs in the background between sets; the rest's
short service shows the same notification. After a restart it comes back. The end of a rest is a
separate notification on its own channel (sound and vibration, gone after 15 s).

### Supersets

Added 2026-12-20 at the maintainer's request, as in Hevy. An exercise's ⋮ menu (in a workout or the
routine editor) has **Add to superset**, which opens a sheet: "Superset Bench Press with…" and the
other exercises, those already in a superset marked with its colour and name. Picking one puts both
in a superset (joining the other's, if it has one). **Remove from superset** takes it out; a superset
left with one exercise ends, as it does when an exercise is removed or dropped at Finish.

Each exercise in a superset shows "Superset 1" (2, 3…) beside its chips, in a theme colour per
superset (tertiary, secondary, primary in turn). Its sets are done in rounds: set 1 of each, then set
2 of each; the current set (the notification's) follows that order, and the rest timer starts after
the round's last exercise, not between them. Supersets are kept in routines ("Update routine?" counts
a change), finished workouts and their pages, and come in from Hevy.

**Settings > Workouts**: Weight unit (kg or lb; the file stores kg), Default rest time for new
exercises (Off), Record sound (on), Import from Hevy.

Later: routine folders, warm-up and plate calculators, RPE, and an export of workouts in
Hevy's CSV format.

Charts are drawn with Compose `Canvas`, as Weather's are. They don't move into a shared `core:chart`
in 0.1: Weather's charts (temperature curves, rain bars by hour) share no code with these yet.

## Habits

- **Once a day or a number a day.** A habit done once a day (the target is 1) is a tick: on its page
  a single check button, which a second tap takes back. A number a day ("8 glasses of water") is a
  counter, − and +, and a day is done at the target; a day part done shows faded in the history.
- **Weekly habits ("3 days a week") count days, not check-ins**: two check-ins on one day are one
  day. Their page shows **This week**: "1 of 3 days done" (or "Done for this week") and Monday to
  Sunday with the days done filled and today ringed, never "Not done today". Today's chip and the
  widget read "Go gym 1/3", and once the week's target is met the habit leaves Today until Monday.
  The third figure is **Last 4 weeks**, weeks that met the target ("2 of 4 met"); this week counts
  once it has met it. Daily habits keep **Last 30 days**, the share of scheduled days done.
- **History** is a contribution graph across the page's width (as many weeks as fit, up to a year):
  a column per week, Monday at the top, months along the top and Mon, Wed and Fri down the side.
  Done days are filled; missed days, and every day not done for a weekly habit, are a stronger grey
  that shows on light and dark; days that aren't the habit's, or before it was added, are fainter;
  days to come are blank. Today is ringed until done. A weekly habit gets a bar under each week
  that met its target.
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

## Medications

Added 2026-12-30 at the maintainer's request (docs/decisions.md): medications and supplements, checked off
each day, with reminders and a history of the days they were and weren't taken. Tracking came first (1.9), then
Critical reminders (1.10), then as-needed medications and stock (1.13). The page is titled
**Medications & supplements**; reminders speak of a "dose", which suits both.

Health records and reminds. It gives no dosing advice, checks no interactions and has no list of drugs.
Tasks' reminders (docs/tasks.md) stay as they are.

- **Medication or supplement** is the first choice when adding one (it starts as the last one added). The words
  follow it, and only a medication can be Critical. It can be switched in Edit.
- **Each** has a name, a form (capsule, tablet, softgel, gummy, powder, liquid, drops, sachet, spray, inhaler, patch,
  injection, other), a reminder level and a note ("with food").
- **The amount each time** has a unit beside it, from those that suit the form: powder in g, mg, mcg or scoops;
  capsules in capsules, mg, mcg, g or IU. When it counts capsules and the like, there is also an optional
  **strength of each** ("500 mg"); an amount in mg says that already, so the field isn't shown. With two or more
  set times, "Different amounts at different times" gives each its own.
- **Its days**: every day, certain weekdays, every N days, or as needed. **Its doses**: at set times, one
  or more a day, each with an amount (halves allowed); or at **any time**, so many times a day, like creatine once
  a day. A change applies from today; earlier days keep what they had.
- **Courses**: a first day and, if known, a last one. **Stop** ends the course (today, if a dose was answered
  today; otherwise yesterday) and **Start again** begins another. Days outside a course are never missed.
- **A dose** is taken, skipped or not answered; one not answered is missed once its day is over. An answer keeps
  the time and amount (and its unit) it was given with, even when the plan changes. Answers are set, never counted, so a double
  tap can't record two.
- **An any-time dose** is on the list all day, under "Any time" after the timed ones, and is missed only once the
  day is over (and, like the others, can be answered for 6 hours more). Several a day are numbered "1 of 2".
- **As needed** (a painkiller): no days, times or reminders, and never missed. It has a **Take** button instead of a
  tick, which records a dose now; two taps within a minute are one dose. It says when it was last taken. Doses taken
  at other times are added, or taken out, on their day in the calendar.
- **Days before it was added** have "No record" rather than being missed. When the first day is in the past,
  saving offers to mark the earlier days as taken; they can also be filled in one by one.

**Screens**

- **Today**: a Medications card above Habits, once there is a medication: today's doses under their times. A tap
  ticks one off or takes it back; its ⋮ menu has **Skip** and **History**. A time with two or more to take has
  **Take all**. Those
  taken as needed come last, each with **Take**; ⋮ has **Take back the last dose** if that was today. Last night's unanswered doses stay for 6 hours after their time, so a 22:00 dose can be answered
  after midnight (it still belongs to the day before). Log > **New medication or supplement** adds one, titled "New medication" or "New supplement".
- **Medications & supplements** (the card's See all): the same list for today, then every medication, those
  stopped under a heading of their own.
- **A medication**: a calendar month with previous and next, each day marked taken, partly taken, skipped,
  missed, no record or still to take, by symbol as well as colour, with a key below. Tapping a day up to today
  opens its doses, to correct them. Then the doses taken in the last 30 days, and its courses. Edit; ⋮ has Stop
  or Start again, and Delete (which removes its history, and says so).
- **Widget**: today's doses, above the habits, each a checkbox; skipped ones and as-needed medications aren't listed.

**Reminders**

- **Normal**: an inexact alarm at each dose's time, as for habits, so it can come up to an hour late. Doses at the same time
  share one notification, "Time for your 08:00 dose", with **Taken** and **Skip** for all it lists. It opens
  the Medications page. It goes, or lists what's left, once doses are answered elsewhere. On a locked phone
  that hides sensitive notifications it doesn't name them.
- **Any-time doses** remind once, at a time chosen for them (20:00 to start with), if they aren't taken by then:
  "You have a dose left to take today".
- One missed while the phone was off shows after the restart, while the dose is still on the list.
- **Critical** (chosen per medication): exact, on a channel of its own at high importance, with its sound played as an
  alarm so silent mode doesn't mute it. It alerts again every 10 minutes (or 15 or 30: Settings > Notifications)
  for two hours, until **Taken** or **Skip**. **Snooze** hides it for 10 minutes, then the repeats start over.
  Swiping it away or opening Health isn't an answer, so it comes back. After the two hours the last one stays,
  without sound. Ten minutes is the least: a phone in Doze allows an app about one exact alarm every 9 minutes.
- Critical and Normal doses at the same time have a notification each.
- **When something is in the way**, Today and the medication's page show a card with a button to the setting:
  notifications off, the Critical channel off or silent, or exact alarms not allowed. Without exact alarms it
  falls back to the inexact one, which can be an hour late.
- Known limit: nothing reminds while the phone is off, or after a restart until it's first unlocked (Health's
  data is encrypted until then).

**Stock** (optional, on a medication's own page, so the page for adding one stays short)

- **Track stock** asks how much is left. Doses taken from then on come off it, and one taken back returns; doses filled
  in for earlier days don't count. **Refill** adds to it, **Change** sets it again or stops tracking.
- It counts in the dose's unit, or for weights any of g, mg and mcg: a 500 g tub covers doses in mg. If the dose's
  unit is later changed to one it can't count, it says so instead of guessing.
- The page says what's left and about how many days that covers, from the doses planned; for one taken as needed,
  how many doses. Nothing about days when it outlasts the course, or a year.
- **Running low**: one notification when 7 days are left (or 3, 14 or 30: Settings > Notifications), or that many doses
  for one taken as needed. It comes again only after a refill has run down. It's independent of the reminder level,
  has its own channel, and doesn't name the medication on a locked phone that hides sensitive notifications. The list
  of medications says "Running low" too.
- Export: `medications.csv` has `stock` and `stock_unit`, what's left on the day.

**Data**: `medications.json` in the app's files (version 2: each dose and answer has its unit; version 1, from
1.9 and 1.10, is upgraded when read), apart from `health.json` so ticking a dose rewrites less. The
suite backup carries it, and Export has `medications.csv` and `doses.csv`.

## Widget

A home screen widget (Glance, 3 × 3 by default, resizable) for the day at a glance. Added
2026-12-19 (Roadmap after 0.1).

- **Steps** against the goal at the top: "6,240 / 8,000 steps" and a bar. Tapping it opens Today.
- **Today's doses** (Medications), then **today's habits** below, one row each, in the order Today shows them: the habit's name, a
  checkbox, and "1/3" for a habit with a target above 1. Ticking does what Today's chip does: it adds
  a check-in, or takes back a once-a-day habit that's done. The same habits as Today: scheduled today
  or done today (weekly habits every day), not archived.
  Habits with an automatic goal (steps, sleep) aren't listed: they tick themselves.
- No habits today: "Nothing due today" (as on Today), and tapping it opens the app.
- **Settings**, each widget its own, when it's placed and from the launcher's widget settings: show the "Today"
  heading and steps (both on), list everything, only habits, or only medications and supplements, and hide habits
  or medications and supplements once ticked off (both off). With everything
  hidden it says "All done for today". What's hidden can be unticked in the app. The shared page with a live
  preview (docs/decisions.md, 2026-12-31); the preview shows steps as last read.
- A tick sends the launcher one update, as each one repaints the steps bar: steps aren't read again for it, and
  an update that changes nothing shown isn't sent.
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

Settings > Backup & import > **Export Health's own data**: a zip of `habits.csv`,
`checkins.csv`, `measurements.csv`, `medications.csv` and `doses.csv`. Health Connect's records aren't in it: Health Connect exports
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
- `POST_NOTIFICATIONS`, for habit, medication and weight reminders, the weekly summary, the live workout notification and the rest timer, asked when the first reminder is set or the first
  strength workout starts.
- `SCHEDULE_EXACT_ALARM`, only for Critical medication reminders, which are no use an hour late. Asked from the card
  shown once a medication is Critical; nothing else in Health uses exact alarms.
- `POST_PROMOTED_NOTIFICATIONS`, so a timed activity can be a Live Update (a normal permission, never asked).
- `FOREGROUND_SERVICE`: the rest timer's short service (type `shortService`, which needs no other
  permission), only during a rest (Strength workouts).
- `RECEIVE_BOOT_COMPLETED`, to read the step counter after a reboot and reschedule reminders.
- `ACCESS_FINE_LOCATION` (with `ACCESS_COARSE_LOCATION`, which Android asks alongside it) and
  `FOREGROUND_SERVICE_LOCATION`, only to map a walk, run, ride or hike (Routes): asked when one
  starts, used only while it runs, never in the background otherwise. No background location.
- Health Connect's `READ_HEART_RATE`, for a workout's heart rate (Workout page): asked with the
  others, and from the workout page's **Show heart rate**.
- Health Connect's `WRITE_DISTANCE` and `WRITE_EXERCISE_ROUTE`, so an outdoor workout's distance
  and route are saved with it. Asked with the others, and when an outdoor workout starts without them.
- **`INTERNET`, only for the workout map's tiles** (OpenFreeMap, Routes). Nothing else in Health
  uses the network, and no health data is sent: the tile requests carry only the map area shown.
  (WorkManager adds `WAKE_LOCK`, `ACCESS_NETWORK_STATE` and `FOREGROUND_SERVICE` to the merged
  manifest for its own scheduling.)

## Dependencies

- `androidx.health.connect:connect-client` 1.1.0 (stable; Apache 2.0, part of AndroidX and open
  source, so F-Droid builds it).
- WorkManager, already in the catalog.
- `org.maplibre.gl:android-sdk` 13.8.0 (stable; BSD-2-Clause, with okhttp and timber, Apache 2.0),
  for the workout map. Its native library is about 13 MB for each ABI, so Health ships 64-bit only (arm64-v8a and
  x86_64; docs/decisions.md 2026-12-21). Tiles from OpenFreeMap
  (free, no key, OpenStreetMap data under the ODbL, attributed on the map).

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
- A walk with GPS that never gets a fix (indoors, location off): the timer and the session are saved
  as before, without a route or distance.
- The phone's first fix is stale or wrong: see Routes (a jump that repeats starts a new line).
- The system ends Health mid-walk: the timer carries on from the file; the route resumes when Health
  is opened again (a location service can't start itself from the background), with a gap.
- A workout left running for a day: it stays open (Hevy does the same); Finish lets the date and the
  duration be corrected before saving.
- An exercise deleted from a routine or replaced mid-workout keeps its earlier history; a custom
  exercise with history can be renamed but not deleted.
- Weights typed in lb are stored in kg to 0.001 kg, so switching units back shows the same number.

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
the week's figures for a weekly habit (days, not check-ins; Last 4 weeks; off Today once met); a
workout's splits (kilometres and miles, pauses left out, a short last part), climb (wobble ignored)
and heart rate; the weekly summary (averages over days with data, the week before, weight against
the last before, habits by schedule, Monday 9 o'clock); the weight reminder (its next time, weights typed in kg and lb, what it refuses); the CSV export. Strength: the Previous column, each record type (warm-ups left out, a record beaten twice in one
workout), Epley 1RM, volume, routine updates, unit round trips, the Hevy import (the maintainer's export
kept out of git, plus written samples) and the workout file round trip. Routes: great-circle distance, the jitter, accuracy and
jump filters (and a repeated jump starting a new line), pauses splitting the line and leaving out
their fixes, pace and speed in kilometres and miles, and the route file round trip. Screenshot tests for each screen, including first run and no Health Connect. Health
Connect itself is tested on the emulator (API 37 has it built in): connecting, writing, reading back
and deleting a reading. Medications: each day's state, courses, changed plans, days before it was added,
answering twice, doses after midnight, the next and the missed reminder, clock changes and time zones;
Critical repeats, their end after two hours, snoozes and repeats past midnight.

## Roadmap after 0.1

Decided with the maintainer on 2026-12-01: their data is the phone's steps and readings entered by
hand (no watch or scale), they track nothing else in Google's app today, and there's no Takeout
export to test an import with. So 0.1 leaves out what only a watch would fill, and the rest waits:

- ~~A **widget**~~ Built 2026-12-19, see Widget above.
- ~~Earlier days and a Day span on Metric~~ (2026-12-20); touching a chart to read a value.
- Heart rate through the day, sleep stages, respiratory rate, exercise sessions: worth showing once a
  watch writes them.
- ~~Choosing and ordering Today's tiles~~ (2026-12-20, Editing Today).
- Imports: Loop Habit Tracker's CSV; Google Fit / Fitbit data from Takeout, once a sample is in hand.
- Long press on a habit chip for a count or a note.
- **Cycle tracking:** periods and symptoms, written to Health Connect's menstruation records; its own
  lock (the device credential) and left out of the dashboard unless turned on.
- ~~Workouts: start one, time it, write an exercise session~~ (2026-12-20). 
- ~~Strength workouts after Hevy: routines, set logging, records, Hevy import~~ (2026-12-20).
- Wear OS tile for habits.
