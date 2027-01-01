# Decision log

Newest first. Each entry records the date, the decision, the reason and its status. `Proposed`
entries wait for the maintainer's sign-off. Agreed changes to the founding decisions are recorded
here.

## 2027-01-01: Phone's incoming call screen matches the ongoing one (Accepted)

The maintainer asked for it after the ongoing call page. The gesture is the same (up answers, down declines, a tap only
says what to do); what's new is how it looks: a panel, a button that changes shape and colour as it's dragged, and
wide buttons for a second call and for Reply with message.

A quick swipe could spring back instead of answering: the movement of the release itself wasn't counted. It is now.

## 2027-01-01: Phone's call screen in Material 3 Expressive (Accepted)

The maintainer asked for the ongoing call page to be modernised.

- **One panel for an ongoing call:** mute, keypad, audio and hold as a `ButtonGroup` of shape-changing toggles, above
  a full-width Hang up. On is the primary colour and a squarer shape, so it doesn't rely on colour alone.
- **The keypad opens in the panel** instead of replacing the controls, so mute stays in reach during a phone menu.
- **The caller's photo is shown**, as the spec always said, in a cookie shape (`Avatar` takes a `shape`). It moves only
  until the call connects: a call can last hours, and motion would cost battery.
- **Two panes when wider than tall**, where the picture used to be dropped.
- **Answering is unchanged:** swipe for one call, buttons for a second.

## 2027-01-01: Health's home and Start pages are more compact (Accepted)

The maintainer asked for it: the top of Today was mostly white space, and a few saved routines pushed the timed
activities off the screen.

- **Today's title is the top bar's**, with Edit beside Settings, instead of "Health" above a second heading. While
  editing, Reset and Done take their place, so Done stays in reach while the tiles scroll.
- **Start opens "Start activity"**, not "Workout", since it starts walks and runs too.
- **Routines are one-line cards** in a "Workouts" section, without their exercises (Edit shows them), and Start empty
  workout is in that section. A saved plan is still called a routine.
- **"Workout" is no longer a timed activity**: the maintainer doesn't use it, and it read like the section above. One done
  earlier can still be logged with Log.

## 2026-12-31: Connected buttons replace segmented buttons everywhere (Accepted)

The maintainer asked for it after the settings pages changed. `ConnectedChoice` (`core:design`) is the one component for a
choice of a few short options, and is used wherever outlined segmented buttons were: Authenticator's key details,
Calendar's invitations, Clock's sleep modes, Files' archive format, Gallery's editor modes, Health's 1 to 5 scale and
medications, and Sports' games and standings.

## 2026-12-31: Settings are grouped tiles in every app (Accepted)

The maintainer liked the new widget settings page and asked for the same, current Material 3 Expressive look in every
app's own settings. They were flat rows on the page.

- **Rows that belong together go in a `SettingsGroup`**, on every settings page: tiles with a small gap, as Android 16's
  Settings shows them. The group rounds its own outer corners, so a row that comes and goes needs no index.
- **What isn't a row** (a slider, a progress bar) goes in a `SettingsTile`; explanations go under the group as a
  `SettingsNote`. The page brings the side margins.
- **The theme choice is `ConnectedChoice`**, not outlined segmented buttons.
- **Sync's "how often" uses `ChoiceSetting`**, like every other choice, instead of a dialog of its own.

## 2026-12-31: Widget settings share one page with a live preview (Accepted)

The maintainer asked to see a widget while changing its settings, instead of saving, looking and going back, and
preferred Calendar's page (cards, a Save button) to the plain lists with a Done text button.

- **One page for every widget with settings** (Calendar's month, Tasks, Weather, Health): `WidgetSettingsScreen` in
  `core:settings`, with `WidgetSettingsSection` groups and `WidgetAppearanceSection` (background, opacity, theme). Use it
  for any new one.
- **The preview is the real widget**, drawn with the unsaved settings at the size it has on the home screen, and stays
  in view while the settings scroll (beside them when wide). It's drawn under a throwaway Glance id, so the placed
  widget changes only on Save.
- **Material 3 Expressive's current look:** `SettingsGroup` draws each row as a tile with a small gap between them, as
  Android 16's Settings does, and `ConnectedChoice` replaces the older outlined segmented buttons. Rows are tiles only
  inside a `SettingsGroup`.
- **It sits on the phone's wallpaper**, through a clear part of the window, which needs no permission. Opacity and
  Transparent can't be judged on a plain colour.
- **It's only a picture:** taps on it do nothing (they would tick real tasks), and TalkBack reads it as one item.
- **Transparent and Follow app** are the names everywhere, as in Calendar, not None and Same as Tessera.

## 2026-12-30: As-needed medications and stock in Health (Accepted)

The last part of the medications plan the maintainer approved.

- **As needed is a choice of How often**, without times or reminders. It's taken with a **Take** button, not a tick, as
  it can be taken again. The button isn't called Log, since Today has a Log button for everything else.
- **Two taps within a minute are one dose**, so a double tap can't record two.
- **Not on the widget**, which lists what's due.
- **Stock is on the medication's page**, not the New/Edit page, which was cut down for asking too much at once.
- **What's left is worked out**, never stored: the amount last set, less the doses taken since. Correcting a dose can't
  make it drift.
- **One notification when it runs low**, on its own channel: 7 days' worth, or 7 doses for one taken as needed.

## 2026-12-30: How Claude works with the maintainer (Accepted)

CLAUDE.md didn't say what needs asking, and two of its rules disagreed: read all of this log, but don't read whole
large files. The maintainer chose:

- **Up to an open PR without asking.** One question then covers merging and releasing. This doesn't change when a
  release is tagged ("Visible changes release at once", 2026-12-21).
- **Approval before building** for a new feature's or app's design, and for text that is part of an app's content.
- **Search this log** for what's being changed instead of reading all of it. It could miss a related entry filed
  under another topic.
- **Small unrelated fixes** get their own PR unasked. Larger ones are reported and left alone.
- **The emulator** is for changes that can be seen or used; tests cover the rest.
- **Several tasks in one session** are fine when the maintainer asks for them.

## 2026-12-30: Local checks run once per PR, not before every commit (Superseded 2026-12-31)

**Superseded 2026-12-31:** `scripts/check-changed.sh` no longer has to run locally at all. CI runs the same script on
every PR and main doesn't accept a merge without it, so the local run only repeated it, and took far longer than CI
when a shared module changed. Locally, run just the changed modules' tasks while working. The maintainer asked for this.

CLAUDE.md said both "before every commit" and "once, before the PR". The maintainer chose once per PR.

- **Run `scripts/check-changed.sh` once, before opening the PR.** CI runs the same script on every PR. This replaces
  "before a commit or PR" in "Check what a branch changes before a PR" below (2026-12-21).

## 2026-12-30: Medication amounts have a unit, and the page asks less at once (Accepted)

The maintainer found the New page still confusing: too many form chips, Strength and Amount hard to tell apart, Amount
in the wrong place, and no milligrams for powder.

- **Form and How often are dropdowns.** Material's exposed dropdown menu around `TesseraTextField`.
- **Amount each time sits under the form, with a unit dropdown.** Powder is one form again; g, mg, mcg and scoops are
  its units. This replaces "Forms people know, each saying what it counts" below.
- **Strength is "of each capsule"**, and asked only when the amount counts capsules and the like.
- **Each dose and answer keeps its unit**, so changing it later doesn't rewrite past days. The file is version 2;
  Health 1.10 and older won't open it.

## 2026-12-30: Medication or supplement, more forms, and doses for any time (Accepted)

The maintainer's feedback on Health 1.9: "New medication or supplement" wrapped as a title, the forms were odd (puff,
unit, dose; no powder or gummy), and creatine is taken once a day at no set time.

- **Medication or supplement is the first choice** on the page, and the title and wording follow it.
- **Forms people know**, each saying what it counts. Those saved by 1.9 keep their meaning: puff is Inhaler, unit is
  Injection, dose is Other.
- **Any time** is a choice for the whole medication, not each dose, which keeps the page simple. It reminds only if
  a dose is left at a time the user picks. As-needed medications and stock move to the release after.

## 2026-12-30: Health tracks medications and supplements (Accepted)

The maintainer asked to record supplements: when they're on one, a check each day, and which days were missed, with
stronger reminders for people whose medication is critical. Medications were out of scope for Health 0.1.

- **Their own type, not habits.** A habit has one reminder, no last day, and can't tell skipped from missed.
- **In a file of their own**, `medications.json`. Health Connect's medical records hold imported health records,
  not a daily checklist.
- **"Medication", with "Medications & supplements"** as the page's title.
- **Critical reminders repeat until answered**, for two hours, without Clock's full-screen alarm. They need
  `SCHEDULE_EXACT_ALARM`, asked only when a medication is first made Critical. Normal ones stay inexact, like habits'.
- **In steps:** tracking (1.9), Critical (1.10), then as-needed medications and stock.
- Tasks can still remind of medication; it has no history of missed days.

## 2026-12-30: Journal has no mood tracking (Accepted)

The maintainer didn't like it: Journal is for writing, with photos if wanted. The faces are gone from the page, the
timeline, the calendar and the reminder. This replaces "A mood alone counts" and "The reminder can set a mood" below
(2026-12-24), and the mood in the first version (2026-12-22).

- **A day with only a mood keeps it as text** ("Mood: Good"), so no day disappears and no streak breaks. Beside text or
  photos it's no longer shown, and goes when the page is next saved.

## 2026-12-30: Health's timed activities are Live Updates; strength stays quiet (Accepted)

On 2026-12-20 the live workout notification was made quiet and low-importance, like Hevy's, because a Live
Update's card was too heavy. The maintainer now wants a walk and the like to be a Live Update:

- **Timed activities** (Walk, Run, Cycle, Hike, Swim, Yoga, Other) ask for promotion and have their own channel
  at default importance, without sound. Android 17's `MetricStyle` shows the time, distance and pace.
- **Strength workouts stay as they were**: they change with every set and have buttons for it, which is where
  the large card was in the way.

## 2026-12-24: Journal counts a streak that forgives a missed day (Accepted)

The maintainer asked for Journal to be easy to keep up and for a streak to feel rewarding, after a check against
other journals (docs/reviews/2026-12-24-journal-competitors.md). The details are ours to change:

- **One missed day in seven is forgiven**, and filling a day in repairs the streak. A strict count makes one bad
  evening cost weeks, and people whose streak broke tend to carry on less.
- **A mood alone counts.** A small page is better than none.
- **The reminder can set a mood** without opening the app, also when the app is locked: it writes, and shows nothing.
- **On by default**, with a switch, since a count is pressure for some.
- **Still no widget:** the spec rules it out; whether one with only faces and the streak is fine is open.

## 2026-12-22: Journal is a page a day, locked and encrypted, and left out of backups anyone can read (Accepted)

The maintainer settled the open questions before the spec (docs/journal.md):

- **One page a day**, not several entries: a paper diary, and clearly not Notes. With photos, mood, On this day,
  and a daily reminder and questions, in the first version.
- **An optional lock, and pages sealed** with a key only this phone has, like Authenticator.
- **Backups:** manual ones include it, unencrypted, and say so. Automatic ones without a password leave it out, as
  they do Authenticator.
- **Sync** is left for later.

As built:

- **The lock moved to `core:settings`** (`AppLock`), as a second app needs it. It now remembers when the app was
  left: before, if Android ended Authenticator in the background, it could open again unlocked, however long
  after. A picker or settings page opened from the app still doesn't lock it, but for 5 minutes at most.
- **One random key seals the pages**, and the Keystore seals that key. Authenticator seals its one file with the
  Keystore directly; for thousands of pages that's too slow.

## 2026-12-22: Automatic backups: an optional password, and one app that runs them (Accepted)

- **Password:** automatic backups land in a folder that's often copied elsewhere, so this settles what the
  2026-11-29 entry on Authenticator's keys left open. The maintainer chose an optional password that
  encrypts them. Without one they still run, but leave Authenticator out and say so. Manual backups stay
  as they are, unencrypted.
- **One app runs them:** Tessera has no central app, so it's the one they were turned on in, and the others
  show that.
- **Format:** our own small one (docs/backup.md, Encrypted backups) built from Android's own PBKDF2 and
  AES-GCM. A zip's own encryption is either broken or needs a library, and so do age and Argon2.

## 2026-12-22: Every app gets RECEIVE_BOOT_COMPLETED and POST_NOTIFICATIONS (Proposed)

Automatic backups can be turned on in any app, so `core:settings` declares both for all of them, also for
those that had neither, such as Calculator. The first is granted at install and keeps the schedule after a
restart. The second is asked for only when automatic backups are turned on, and is only used to say that a
backup failed. The alternative is to offer automatic backups only in apps that already have both.

## 2026-12-22: Calendar can show contacts' birthdays, and may read contacts for it (Accepted)

The maintainer added a birthday to a contact and expected it in Calendar. Google Calendar makes those events
itself; a CalDAV server may or may not (Nextcloud does, OpenCloud doesn't). The maintainer asked for them as an
option read from the contacts.

**Decision:** an option in Calendar, off at first, that asks for `READ_CONTACTS` when it's turned on. It keeps a
read-only local calendar in the system database, rather than mixing birthdays into the app's own views, so
widgets and other calendar apps get them too. Its colour is fixed until the person picks another, like any
calendar's.

## 2026-12-22: Notes sync as Markdown files over WebDAV (Proposed)

There's no standard for syncing notes. The choices were:

- **Markdown files in a folder (chosen):** readable and editable in any editor, on the server's own web page and
  in Obsidian or Nextcloud Notes, with images as plain files. It works on any WebDAV server. What Markdown has no
  place for is front matter.
- **VJOURNAL over CalDAV:** reuses the calendar sync, and jtx Board reads it, but hardly anything else does, not
  every server stores it, and images would have to be inside the text.
- **Nextcloud's Notes API:** Nextcloud only.

The folder is always `Notes`, to keep setup to one sign-in. Nothing is merged line by line: when both sides
changed, both versions are kept.

## 2026-12-22: Recorder's transcripts are in backups, filed by their audio's hash (Accepted)

The maintainer chose to keep transcripts in Tessera backups and match them to their recordings. They
were filed by MediaStore id, which differs between phones, so a restored one could show on the wrong
recording. They're now filed by the size and SHA-256 of the audio: name, length and size together are
cheaper but can be the same for two recordings, and a rename breaks them. Only recordings of exactly the
right size are ever read. Waveforms stay by id and leave the backups.

Recorder still sees only recordings its own install made (2026-11-23), so transcripts don't yet show on
recordings copied to another phone.

## 2026-12-22: Dependabot sees stable androidx releases; guava is held past a vulnerability (Proposed)

- **Dependabot:** it had offered no androidx library but Compose since it was set up. It waits 3 days after a
  release and drops versions without a known date, and Google's Maven repository only dates the newest
  version, usually an alpha. `androidx.*` now skips the wait. The limit of open PRs is 15 instead of 5:
  at the limit the weekly search doesn't run at all.
- **guava** is held at a fixed version by one constraint in `build-logic` (`AndroidCommon.kt`), because the
  libraries that bring it ask for vulnerable ones. Remove it when they all ask for 33.7.2 or later.
- **`core:testing` is left out of the library list** GitHub gets: it holds test tools, which no app ships.
- **ktlint stays at 1.8.0:** 2.0.0 has new Maven coordinates and new formatting rules, so it's a change of its own.

## 2026-12-22: Workflow actions are pinned to commits; GitHub gets the list of shipped libraries (Accepted)

From the suite check of 2026-12-22:

- **Actions are pinned to a commit**, with the version in a comment, which Dependabot keeps up to date.
  A tag can be moved to other code, and the release workflow holds the signing key.
- **`dependencies.yml` sends GitHub the libraries in each app's release build** when a build file changes
  on main. Before, GitHub listed only the actions, so Dependabot's alerts covered no library. Build and
  test tools are left out: they aren't in the apps, and their alerts would bury the ones that matter.
  It's a workflow of its own because it needs write access.
- **Releases don't run lint.** The workflow and an entry below said `assembleRelease` runs
  `lintVitalRelease`; `checkReleaseBuilds = false` has stopped it since 2026-11-19. That stays: `check`
  runs all of lint, with warnings as errors, on every PR and on main.
- **The Actions cache stays as it is.** It sits above 10 GB because each run on main saves about 2 GB,
  and GitHub drops the oldest first. A run with a full cache takes about 7 minutes, an empty one 24.

## 2026-12-22: Every store keeps its file through DataFile (Accepted)

Each app had its own copy of "write a temporary file, then rename it". None synced to disk first, so a
power cut could leave an empty file, and Tasks, Feeds, Podcasts, Sports and Weather read a file they
couldn't make sense of as empty and then wrote over it.

**Decision:** a store that keeps someone's data in a text file reads and writes it through `DataFile`
(`core:settings`):

- A write goes to a temporary file, is synced to disk, then renamed over the old one. Only what's
  rewritten every few seconds (Music's queue position) or can be fetched again skips the sync, with a
  comment saying so.
- A file that can't be decoded is renamed to `<name>.unreadable-<time>` and the store starts empty.
- A file that can't be read just now, or that a newer version of the app wrote (for the stores with a
  version number), stays where it is, and nothing is written over it until it reads.
- Backups carry set-aside files, and restoring one doesn't delete those on the phone: they may be the
  only copy. Pictures aren't tidied away while an unreadable note or card might still name them.

Authenticator's vault only writes through it: one that won't open is reported and left alone.

## 2026-12-22: Journal and Translate are the next candidate apps (Accepted)

The maintainer chose them from the suggestions in the suite check of 2026-12-22. Neither starts until
the bugs and missing features in that check are done (docs/reviews/2026-12-22-suite-check.md). Each gets
its own spec first, and Translate needs research into engines, model licences and download sizes.

## 2026-12-22: Widget R8 rules are shared, and CI builds release APKs (Accepted)

Health 1.1.0 to 1.6.1 shipped a widget whose habit buttons couldn't work: R8 had removed the
constructor Glance calls by reflection. Calendar had the same bug in 0.5 and got keep rules, which
were then copied into each new widget app; Health and Podcasts were missed. No check could see it,
because CI never ran R8 before a tag.

**Decision:** the rules live in `build-logic/glance-rules.pro` and apply to every app. CI on main
builds every release APK (`assembleRelease` instead of `compileReleaseKotlin`) and
`scripts/check-widget-callbacks.sh` checks the widget classes in them; the release workflow runs the
same check before it publishes. PRs still only compile release Kotlin, to stay quick.

## 2026-12-21: One page transition for every app (Accepted)

An audit on 2026-12-21 found five kinds of page change across the suite: Settings slid and faded
both ways; Music, Podcasts and Tasks slid only the new page, with hard-coded tweens; Wallet,
Authenticator, Health and Setup used Compose's default fade and zoom; Notes and Contacts cross-faded;
and Calendar, Clock, Files, Gallery, Messages, Sports, Weather, Recorder, Feeds and Phone switched
instantly. Only Music and Podcasts previewed the back gesture.

**Decision:** every app changes pages through `TesseraPageTransition` (`core:design`), following
Material's transition patterns and timed by the theme's `motionScheme`:

- Deeper and back (a list into an item, Settings into a category): shared axis X. Both pages move a
  quarter of the width the same way and cross-fade.
- Pages at the same level (navigation bar tabs, Clock's and Phone's tabs): fade through. The new
  page fades in growing from 92%. Picking another tab from a page deep in the last one fades too.
- Given an `onBack`, the back gesture previews leaving the page: it shrinks to 90%, moves away from
  the edge and rounds its corners, then slides away at that size when released.
- A `TesseraSearchTopBar` on both pages is one shared element: switching between Music's tabs, the
  bar stays still and only its hint fades in.
- Two-pane layouts on wide screens don't slide; overlays (sheets, dialogs, Gallery's viewer and
  editor, the full player) keep their own motion.

Each page keeps the state it was shown with while it leaves, so a folder or conversation sliding
away still shows itself. Status: accepted by the maintainer.

## 2026-12-21: Visible changes release at once, invisible ones wait (Accepted)

Amends the batching in the next entry, the same day. The maintainer tests each visible change on
their phone as soon as Obtainium picks up the release, so batching those by the day only delays
that. Invisible changes don't need testing on the phone, so they can wait.

**Decision:** a change you can see or use in the app is tagged right after its PR merges. A change
you can't see (refactors, tests, dependency and build updates, internal fixes) is bumped but left
untagged and ships with that app's next visible change; `release.sh bump` already adds it to the
pending version's changelog. To keep the time to the phone short, `release.sh tag` no longer waits
for main's full CI run: it refuses only when that run has failed. The PR's CI has already checked
the changed apps on the merged tree, and main's run still catches a clash between PRs.

## 2026-12-21: Release in batches; PR CI checks what changed; worktrees share .android (Accepted)

An audit on 2026-12-21 found Health released five versions (1.2.0 to 1.6.0) and Messages six (1.1.0
to 1.5.1) in two days. Each was its own PR, changelog, tag, release run, reproducibility rebuild and
update notice for Obtainium users, and F-Droid's bot will skip most of a burst like that anyway.
CI ran the full check twice per change (on the PR and again on main), and each release ran the
app's `check` a third time. A new worktree got its own `.android`, so a new debug key (installs over
the emulator's apps failed) and no AVDs. Six finished worktrees (about 9 GB) and 20 merged branches
were left behind.

**Decision:**

- **Releases in batches.** Each PR that changes an app still runs `scripts/release.sh bump`. While the
  app's version is untagged, a bump adds its note to that version's changelog (and turns a pending
  patch into a minor when asked) instead of making a new version. `scripts/release.sh pending` lists
  untagged apps and `scripts/release.sh tag` with no apps tags them all. Tag once at the end of a
  working day; tag at once only for a fix users are waiting for. (Amended the same day, above:
  visible changes are tagged at once.)
- **PR CI runs `scripts/check-changed.sh`**, which now includes `compileReleaseKotlin`, for the apps
  and modules the PR changes; a push to main runs the full `assembleDebug check compileReleaseKotlin`.
  This replaces "CI still runs the full check on every PR" in the entry below. A clash between two
  PRs that each pass shows up on main, before anything is tagged.
- **The release workflow only builds** (`assembleRelease`; corrected 2026-12-22: no lint, `check` runs it): the tagged
  commit already passed its PR's check, and main's full run catches a clash between PRs. Don't tag
  a commit whose main run failed.
- **One PR per change:** an unrelated fix (Music's flaky TLS test, fixed inside Health 1.5.0's PR)
  gets its own PR.
- **`nix develop` points `ANDROID_USER_HOME` at the main checkout's `.android`**, so every worktree
  shares the debug key and AVDs. GitHub deletes merged branches (repository setting), and a session
  removes its worktree once its PR is merged.

## 2026-12-21: Check what a branch changes before a PR; ccache for local native builds (Accepted)

The full `./gradlew assembleDebug check` before each PR built and tested all 20 apps: 21 minutes
for a Sports-only fix, most of it Recorder's whisper.cpp, which Gradle's build cache doesn't
cover and which each new worktree compiled from scratch. Sports' own check took about 3 minutes.
CI runs the full check on every PR anyway.

**Decision:** before a commit or PR, run `scripts/check-changed.sh`. It checks the apps and modules
the branch changes, plus the apps using a changed `core:*`, and runs everything when the build
setup, `core:design`, `core:settings` or `core:testing` changed. CI still runs the full check on
every PR. `nix develop` also provides ccache, and Recorder's debug C++ compiles through it, with
one cache for every worktree. Release builds never use it, so CI's and F-Droid's reproducible
builds are unchanged. We considered building only x86_64, without ggml's CPU variants, for local
debug builds and rejected it: debug would then differ from release, and ccache already saves most
of the time. Agreed by the maintainer on 2026-12-21.

## 2026-12-21: Sports watches a live game in a foreground service (Accepted)

Reverses the "not a foreground service" call in docs/sports.md (0.7). The maintainer saw a Kings
vs Heat score stuck at 9:26 in the 2nd while about 2 minutes were left; locking, unlocking and
expanding didn't help. Two causes: back-to-back 9-minute WorkManager runs use up JobScheduler's
quota for any app not in the "active" bucket, and once no job runs Android freezes the cached
process, so the screen-on receiver that was meant to bring the score back never hears the screen
come on (Android 14+ queues a frozen app's runtime broadcasts).

**Decision:** while a followed game is live, `LiveService`, a `specialUse` foreground service
whose notification is the live score itself, checks every 15 s with the screen on, every minute
with it off and straight away when the phone wakes. It stops when no followed game is live.
Android lets it start from the background only when the app's battery use is Unrestricted, so the
app asks for that once (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`), when live scores are turned on,
and Settings offers it again. Without it the service still starts from the app, or from a Refresh
button on the live score (a notification tap may start one), and otherwise WorkManager watches as
before. `specialUse`, not `dataSync`: polling a score isn't a data transfer, and `dataSync` has a
6-hour daily limit that a long day of games would hit. Agreed by the maintainer on 2026-12-21.

## 2026-12-21: Health ships for 64-bit devices only (Accepted)

MapLibre's native library made Health's APK about 60 MB, half of it the 32-bit copies. Health now
ships arm64-v8a and x86_64 (the emulator) only, as Recorder already did; the filter moved from
`tessera.android.native` into its own convention plugin, `tessera.android.abi64`, which both use.
A phone with a 32-bit-only system can't install it: almost no phone on Android 12 or later (our
minSdk) is one, apart from some low-memory Android Go models, and Android 14 no longer allows new
32-bit-only devices.

## 2026-12-20: Health maps walks, runs, rides and hikes; MapLibre with OpenFreeMap (Accepted)

At the maintainer's request, Health's Walk, Run, Cycle and Hike record a GPS route and show it on a
map with distance and pace, as Google Health does (docs/health.md, Routes). Swim, Yoga and Other
stay timer-only. This changes two of Health's rules: it had no network access and no location.

- **Map:** MapLibre Native for Android (`org.maplibre.gl:android-sdk`, BSD-2-Clause, stable), with
  vector tiles from OpenFreeMap (OpenStreetMap data, no key or account). Chosen by the maintainer
  over a route drawn with no map behind it (no network, but only the route's shape) and over
  osmdroid (archived, raster tiles that can't follow the theme, and OpenStreetMap's tile policy
  discourages heavy app use). The style is built from the colour scheme, so the map follows dynamic
  colour and dark mode. MapView is a View, embedded with `AndroidView`: there is no Compose map
  that doesn't wrap one.
- **Network:** Health gains `INTERNET`, used only for map tiles; no health data is sent.
- **Location:** precise location while an outdoor workout runs, through a `location` foreground
  service and the platform `LocationManager` (no Play Services). No background location.
- **Size:** MapLibre's native library is about 10 to 14 MB for each of the four ABIs, so the
  universal release APK grows from about 10 MB to about 60 MB (native libraries are stored
  uncompressed). It comes as a prebuilt AAR from Maven Central, as it does for StreetComplete on
  F-Droid. Health ships 64-bit only (2026-12-21 below), so it is about 37 MB.

## 2026-12-19: Gallery Markup; ink colours are the drawing's own (Accepted)

At the maintainer's request, Gallery's editor gains Markup (docs/gallery.md, Markup): pen,
highlighter, arrows, boxes, text, redact and pixelate, opened from the viewer, from
`ACTION_EDIT` and from the share sheet. It stays in Gallery, not a new app, because it reuses the
editor's crop, undo and saving.

- **Ink colours** (black, white, red, yellow, green, blue) are fixed, like Notes' note colours: they
  are part of the saved picture, so they can't follow the theme. The tool UI around them uses theme
  tokens.
- **Pixel screenshots:** a Pixel's screenshot Edit button is pinned to Google Markup by SystemUI's
  `config_screenshotEditor` (`com.google.android.markup/.AnnotateActivity` on the maintainer's Pixel
  8a, 2026-12-19), with no chooser and no fallback: on the emulator, pinning the setting to a disabled
  editor crashed SystemUI's screenshot process. No redirect is built (an accessibility-service
  hand-off like the camera one was judged unreliable and janky). On a Pixel, Markup is reached from
  Share; on other phones the screenshot Edit button offers Gallery.

## 2026-12-16: Every app ships 1.0.0 together (Accepted)

At the maintainer's request, all 19 apps go to 1.0.0 at once with the final icons, instead of the
waves in `docs/roadmap.md`. The checks still open (Phone call waiting, Bluetooth and proximity on
the phone, the Podcasts widget on a home screen, the hand TalkBack and 200% font pass) continue
after 1.0. Files 1.0 ships on `androidx.pdf` `1.0.0-beta01`, accepting the pre-release (see
2026-11-25); it moves to stable when one comes.

## 2026-12-16: Light is the default app icon; Custom removed (Accepted)

At the maintainer's request, with the final hand-drawn icons: every app now starts on the
**Light** icon (the app's colour on a pale tint), and Settings > Appearance offers Light, Colour
and Dark, in that order. Replaces the icon styles of 2026-11-19.

- **Custom is removed.** It was a pinned home-screen shortcut, so it never showed in the app list
  and some launchers badged it. Three built-in styles are enough. A shortcut already pinned keeps
  working (it opens MainActivity); the app no longer updates it.
- **The aliases keep their names.** Colour stays `.LauncherDefault`: renaming an alias drops the
  icon from home screens. Manifests now enable `.LauncherLight` instead, and `<application>`
  (system Settings, Android Auto, accounts) uses `ic_launcher_light`.
- **Stored choices carry over.** "Default" and "Custom" read as Colour, the icon those users saw
  in the app list; no choice means Light. Users who never chose see their icon turn Light once,
  after the update; some launchers drop it from the home screen when they do.

## 2026-12-16: F-Droid submission is not part of 1.0 (Accepted)

The maintainer took F-Droid out of the 1.0 checklist. An app reaches 1.0 on the criteria in
`docs/roadmap.md` (parity, real-phone testing, accessibility, no pre-release dependencies, final
icon, no open P1s) and ships through GitHub and Obtainium; F-Droid submission still waits for
about 2027-02-19 (three months of development) but no longer holds back a 1.0.

## 2026-12-16: Recorder transcribes with whisper.cpp; the suite's first native code (Accepted)

At the maintainer's request, Recorder 0.4 transcribes recordings on the phone with whisper.cpp
(MIT), pinned as a git submodule at `apps/recorder/src/main/cpp/whisper.cpp` (tag v1.9.6) and built
from source with the NDK and CMake. Chosen over Android's own on-device recognizer (Google's
speech service: absent on AOSP and GrapheneOS, and unconfirmed for recorded audio) and over
sherpa-onnx (needs ONNX Runtime, much harder for F-Droid to build from source).

- **NDK r30 (30.0.16248370) and CMake 4.1.2**, pinned in the version catalog and the Nix shell.
  F-Droid's recipe for Recorder gets `submodules: true` and `ndk:`.
- **Network:** the maintainer chose an in-app download of the model (base.en, Q5, 57 MB) over
  picking a file by hand. Recorder gains `INTERNET`, used only for that download, after the person
  asks for it, from a pinned Hugging Face revision checked against its SHA-256.
- **ABIs:** arm64-v8a, with ggml's CPU variants chosen at run time (so older ARMv8.0 phones work
  and newer ones get dot-product and FP16 code), and x86_64 for the emulator. Elsewhere the app
  works without transcription.
- **Reproducible builds:** source paths are mapped out of the binaries (`-ffile-prefix-map`) and
  the toolchain is pinned, so the release workflow's rebuild in another folder must still match.
- A `core:speech` module waits until a second app (Phone voicemail, Notes dictation) needs it.

## 2026-12-01: Health joins the suite; Money, Scanner and a family tree app don't (Accepted)

At the maintainer's request, the suite now goes beyond the apps a phone ships with. **Health**
replaces Google's health app so health data stays off Google's servers: a dashboard of Health
Connect records (steps, sleep, heart rate, weight and more) with habits tracked beside them. It
reads and writes Health Connect, Android's on-device store, so other apps share the same records;
it counts steps with the phone's own sensor; it has no network access. It uses AndroidX's
Health Connect client (`androidx.health.connect:connect-client` 1.1.0, stable, Apache 2.0). See
docs/health.md.

Considered the same day and dropped: **Money** (the maintainer uses a self-hosted Actual Budget,
whose sync protocol would be a large client to build and maintain), **Scanner** (camera apps
already read QR codes and documents) and a **family tree** app (outside the suite's purpose).

## 2026-11-30: Gallery can take over Pixel Camera's thumbnail (Accepted)

At the maintainer's request. Pixel Camera sends its thumbnail to Google Photos by package name, so no
intent filter can catch it. Of the known workarounds, a stand-in app under Photos' package name can't
be installed beside the Pixel's system Photos, and an LSPosed hook needs root, so Gallery 0.10 adds
the third: an opt-in accessibility service, off until the user turns it on in Android's settings. It
receives window-change events only (which app and activity is in front), with no window content and
no network, and acts only on Google Photos (or Android's "paused" notice for it) straight after a
camera app. Google Photos must stay installed, enabled or paused. Accessibility services are
powerful, so the spec and the service's description say exactly what it sees. See docs/gallery.md.

## 2026-11-30: Wallet finds logos on Wikidata (Accepted)

At the maintainer's request, Wallet 0.2 adds card pictures, and a logo found by the shop's name. The
maintainer chose Wikidata over a bundled icon set (Simple Icons: offline but mostly tech brands, few
retailers) and over photos only. So Wallet gets the `INTERNET` permission, used only by Find logo:
the name searched for goes to Wikidata and the logo comes from Wikimedia Commons, both run by the
non-profit Wikimedia Foundation, with no key or account. Nothing else in Wallet uses the network;
logos in Google Wallet links (on issuers' servers) aren't fetched. See docs/wallet.md, Logos.

## 2026-11-29: Accessibility findings: what counts (Accepted)

The accessibility pass (roadmap) fixes findings in the apps rather than hiding them, with two
exceptions `core:testing` stops reporting, because they aren't contrast problems:

- **Text in a disabled control.** WCAG 1.4.3 exempts inactive components; Material fades them on
  purpose (Recorder's Save before a trim, Sign in before the fields are filled).
- **Text fields.** The framework estimates text colour from pixels, and in an outlined field the
  border (`outline`, 3:1 as a control boundary should be) outweighs short text. The label and text
  are `onSurfaceVariant` and `onSurface`, well over 4.5:1.

Other rules the pass settled: repeated buttons in a list name their item ("Play <episode>",
"Mark <task> done"); a caption that repeats a button's label is hidden from TalkBack; empty text
isn't left for TalkBack to land on; faded text stays at 4.5:1; avatar initials are decoration.

With the list empty, findings now fail the build. A module accepts what it can't fix in
`accessibility-exceptions.txt`, each with its reason. The first: Calendar's event grid, where a
block's size is the event's length and its share of overlapping time (a 30-minute event, two
overlapping events in a phone's week column), as in Google Calendar; every event is also a
full-size row in Schedule and the day sheet.

## 2026-11-29: Wallet, core:barcode and card colours (Accepted)

Wallet 0.1 (docs/wallet.md) as built:

- **core:barcode:** the second app to scan moved Authenticator's scanner (CameraX viewfinder, ZXing
  reading from camera frames and pictures, the scan screen with its camera permission) and
  Contacts' QR drawing into a shared module, as the 2026-11-29 Authenticator entry planned. It reads
  and draws every ZXing type, turns camera frames upright so level bar codes read, keeps Codabar's
  start and stop letters, and draws codes on whole pixels so stacked codes (PDF417) have no seams.
  Authenticator and Contacts use it unchanged in behaviour.
- **CSV** moved from Authenticator into `core:settings` (`Csv`), which Wallet's Catima import and
  export also use.
- **Card colours:** a pass's or Catima card's own colour is the issuer's brand, so it's drawn as
  is, with black or white text, whichever has more contrast (WCAG). This is a third exception to
  "don't hard-code colours" (CLAUDE.md). Cards without one take a theme container colour.
- **Storage:** plain JSON in the app's files, in the suite backup. Loyalty numbers aren't secrets
  (they're printed on the card), so no Keystore sealing; Android's cloud backup stays off as in the
  other apps.
- **"Add to Google Wallet" links** are read without checking the JWT's signature (that needs
  Google's keys over the network, and Wallet has no network permission). Links that only name a
  pass held on Google's servers are explained, not fetched.
- **Google Wallet Takeout** isn't read: its format is unconfirmed. Moving cards one by one by
  screenshot works today; a Takeout importer waits for a sample export from the maintainer.
- **Catima's password-protected exports** (zip AES) aren't read in 0.1; Java's zip reader refuses
  them and Wallet asks for an export without a password.

## 2026-11-29: Authenticator scans with CameraX and ZXing; its backups carry the keys unsealed (Accepted)

Authenticator 0.1 (docs/authenticator.md) as built:

- **Scanning:** CameraX 1.7 (`camera-core`, `camera2`, `lifecycle` and the Compose viewfinder
  `camera-compose`; Apache-2.0, no Play Services) for the camera, and ZXing `core` (already used by
  Contacts) to read QR codes, from camera frames and from screenshots. Google's ML Kit scanner is
  ruled out (Play Services). ZXing is pure Java, so it adds no native code to reproducible builds.
  When Wallet needs the same scanner, it and Contacts' QR drawing move into a `core` module.
- **Storage:** the accounts are one file sealed with a Keystore key in `no_backup/`. Android's cloud
  backup and device transfer are off for the app, so no key reaches Google.
- **Tessera backups:** a Keystore key can't leave the phone, so a copy of the sealed file would be
  useless after a restore. `core:settings` gained `PortableBackup`: an app's `Application` that
  implements it writes a portable copy into the backup (`portable/`) and takes it back on restore.
  Authenticator's portable copy is the accounts in plain JSON, so its backups (and "Back up all
  Tessera apps") hold every key unencrypted; Settings says so. A password-protected backup would
  need a password prompt in the middle of the suite backup, which runs across apps without one.
  Revisit if that matters more than one-tap backups.
- **Imports** are read in plain Kotlin, including Aegis's scrypt and 2FAS's PBKDF2 encryption (no
  crypto library); the sample exports in its tests come from Aegis's own importer tests (GPL-3.0).
- **App lock** uses Android's own `BiometricPrompt` (fingerprint, face or the screen lock), no
  library.

## 2026-11-29: Authenticator and Wallet join the suite (Accepted)

At the maintainer's request, after the 2026-11-29 review. **Authenticator** replaces Google
Authenticator: TOTP and HOTP codes, offline, stored encrypted with a key in the Android Keystore,
in the suite's backups. **Wallet** replaces Google Wallet's loyalty cards and passes: a card's
barcode shown full-brightness at the till. Neither uses the network.

Settled with the maintainer the same day: both **scan with the camera** by default (a scanner
isn't a camera app, so the 2026-11-19 decision to drop Camera stands). Authenticator also takes a
screenshot of a QR code or a key typed in, and imports from the common authenticators (Google
Authenticator's transfer QR codes, Aegis, 2FAS and the like). Wallet also imports what it can from
Google Wallet and opens "Add to Google Wallet" links and `.pkpass` files. The details, and what
can't be done (Microsoft's work-account QR codes, passes held only on Google's servers), are in each
app's spec.

## 2026-11-29: Screenshot tests also check accessibility (Accepted)

Every preview's screenshot test also runs Google's Accessibility Test Framework
(`roborazzi-accessibility-check`, Apache-2.0, test-only) through `core:testing`. Findings are
written to reports rather than failing the build, because the first run found 69 across 38
previews; once they're fixed, findings will fail the build.

## 2026-11-29: Gallery trims videos with Media3 Transformer (Accepted)

The roadmap's video trimming uses `androidx.media3:media3-transformer`, the same Media3 release as
the players (Apache-2.0, no Play Services). It runs with trim optimisation on, which Media3 still
marks `@ExperimentalApi`: the frames are copied as they are where the cut allows, and only the
stretch up to the first key frame is re-encoded. Without it every trim would re-encode the whole
video (slower, and a generation of quality lost). If a later Media3 changes the API, trimming falls
back to a plain re-encode. Saving always makes a new video; the original is never changed.

## 2026-11-27: F-Droid with reproducible builds; GitHub releases stay (Accepted)

The maintainer asked for F-Droid releases while keeping Obtainium working. F-Droid will publish our
own signed APKs (reproducible builds with `Binaries` and `AllowedAPKSigningKeys`) rather than
signing its own, so F-Droid and GitHub installs are interchangeable. Every release must therefore
rebuild byte for byte; the release workflow checks that, and `build-logic/reproducible-rules.pro`
pins an R8 nondeterminism found in Music. Store listings live in each app's `fastlane/` folder.
Podcasts, Sports and Weather carry the NonFreeNet anti-feature. Details: docs/fdroid.md.

## 2026-11-27: Files uses Apache Commons Compress for tar archives (Accepted)

The maintainer asked for compression formats other than zip and for archives to open when
tapped. Zip stays on `java.util.zip`; .tar and .tar.gz use `org.apache.commons:commons-compress`
(Apache-2.0, pure Java, already in F-Droid builds), with gzip from `java.util.zip`. It brings
commons-io and commons-lang3; R8 strips what Files doesn't use. 7z and rar are not offered: 7z
needs the xz library on top and rar is proprietary.

## 2026-11-27: Note colours are fixed hues tinted onto the theme (Accepted)

**Decision:** Notes has ten named colours (red to grey). Each is a fixed hue in code, blended into
the theme's `surface` (22% in light themes, 30% in dark) for the note's card and editor.

**Reason:** People pick a note colour by name and expect it to stay that colour, which dynamic-
colour roles can't give (they change with the wallpaper and there are only a few of them). Blending
into the surface keeps the theme's text colours readable in light and dark. It's the second
exception to "no hard-coded colours", after launcher icon backgrounds.

## 2026-11-26: compileSdk 37.1 and Compose 1.13 (Accepted)

**Decision:** Compile against Android 37.1 (`platforms;android-37.1`, a stable SDK platform) and
move to the Compose BOM 2026.11.01 (Compose UI 1.13.0, material3 1.5.0). targetSdk stays 37.

**Reason:** Compose 1.13 requires compileSdk 37.1. Staying on Compose 1.12 would block every later
BOM update, and 1.13 deprecates the value-based text fields with `VisualTransformation` and the
`TextFieldValue` `BasicTextField`, which are errors here. Better migrated before the Notes and
Messages work on the roadmap touches the same screens.

**Consequences:**

- The Nix dev shell, CI and release workflows install `platforms;android-37.1` beside 37.0 (the
  emulator image and targetSdk). F-Droid build recipes need the same platform.
- Password fields use `core:design` `TesseraPasswordField` (Material's `OutlinedSecureTextField`);
  Messages' recipient field is state-based with an `OutputTransformation` for the number layout;
  the Notes checklist rows use `TextFieldState`.

## 2026-11-26: Asking for the local network only when the server is on it (Accepted)

- **Context:** on Android 17, apps targeting SDK 37 need the runtime permission
  `ACCESS_LOCAL_NETWORK` (the Nearby devices group) for any connection to the local network.
  Without it, connections time out silently. Music's Subsonic sign-in to a server on the local
  network failed with "Can't reach the server", and so would yarr in Feeds and CalDAV or CardDAV
  in Tasks, Calendar and Contacts.
- **Decision (maintainer asked for the fix; asking in context was proposed by Claude):** apps that
  talk to a server the person chooses declare the permission. They ask for it in context, not during first-run setup in general: when signing in,
  if the address is on the local network (by its name, or by what it resolves to), and once on
  launch for an account made before. Servers on the internet never trigger the question. A refusal
  is explained in place (the sign-in form, Sync now in Settings, Feeds' sync notice and Music's
  library notice), with a way to the app's system settings. The helpers are in `core:settings`
  (`LocalNetwork`, `rememberLocalNetworkAccess`, `AskForLocalNetwork`, `LocalNetworkDenied`).
- **Consequences:** people using a server on the internet never see the question. Tailscale and
  carrier-NAT addresses (100.64.0.0/10) count as local, so they may be asked when Android
  wouldn't need it; that's harmless. A public name that resolves to one (a reverse proxy reached over
  Tailscale, or split DNS at home) counts too, because the address is resolved before deciding,
  both at sign-in and when explaining a failed sync. Podcasts and Weather reach only the internet and don't
  declare it.

## 2026-11-26: Music casts with its own Cast client, not Google's SDK (Accepted)

- **Context:** the maintainer asked for casting to Chromecasts and TVs. Google's Cast sender SDK
  and Media3's `media3-cast` both need Google Play Services, which the privacy rules forbid.
- **Decision (maintainer):** Music implements the open Cast v2 protocol itself: mDNS discovery
  through `NsdManager`, TLS to port 8009, a hand-encoded protobuf frame, and the Default Media
  Receiver (`CC1AD845`) for playback. The phone serves the audio over HTTP while casting (files
  on the phone and server songs alike); the maintainer chose casting both over server-only.
  DLNA was offered and left for later.
- **Consequences:** no proprietary code and F-Droid stays happy. Cast devices aren't
  authenticated (their certificates are self-signed and the device-auth check needs Google's
  root), which other open-source senders accept too; the device only ever gets addresses on the
  phone. On Android 17 Music asks for `ACCESS_LOCAL_NETWORK` when Cast is first tapped. Cast
  doesn't appear in Android's output switcher yet.
- **Shared (same day):** when Podcasts got casting too, the client moved to `core:cast` (the
  engine, the remote player and the Cast button and sheet). Each app hands it a `CastContent`
  that turns a queue item into what the device plays, and switches its media session itself.

## 2026-11-26: Settings as a list of categories (Accepted)

- **Context:** each app's settings page had grown into one long scroll: the app's own sections,
  then about 15 shared rows (Appearance, App icon, Backup, About). Even apps with no settings of
  their own opened on a full page, and Clock and Weather showed long columns of radio buttons.
- **Decision (maintainer, after a sweep of all apps):** settings open on a list of categories,
  each with an icon, title and a summary of its current values, and each opening its own page
  (at most two levels). The app's categories come first, then the shared ones:
  - **Appearance:** theme plus the app icon picker (no separate App icon category).
  - **Backup** (titled **Backup & import** when the app has its own formats): back up and restore
    this app or all Tessera apps, plus the app's import and export (OPML in Feeds and Podcasts,
    JSON in Notes) under "Import & export".
  - **About.**
  Apps with only one or two settings still nest them in a category, so every app works the same
  way. Choices with more than three options are a row that opens a dialog (`ChoiceSetting`).
  `SettingsCategory.intent()` opens a category directly (Calendar and Contacts open Sync from
  their system account screen).
- **Consequences:** `TesseraSettingsActivity.AppSettings()` is replaced by `categories()` and
  `importExport`. Every app changed, so every app gets a release.

## 2026-11-26: Feeds, an RSS reader that syncs with yarr (Accepted)

The maintainer reads feeds in yarr on their NAS and asked for a Tessera app that works with it or
imports from it. They picked the name Feeds and "sync plus local".

- **yarr's own JSON API, not its Fever API.** Fever works only when yarr runs with `-auth`, and it
  can't add or remove feeds or folders. The JSON API works with or without a login (a cookie from
  `/login`) and covers everything the web page does, including readability ("Full article").
  Fever (and Google Reader for Miniflux and FreshRSS) can come later behind the same sync code.
- **jsoup** (MIT, Maven Central) parses feeds and article HTML. Feeds in the wild are often broken
  XML, which strict parsers reject, and articles are shown natively in Compose rather than in a
  WebView (no View-based UI), so the HTML has to be parsed into blocks anyway.
- **Article content is stored apart** from the article list (`files/articles/`), so marking one
  read doesn't rewrite megabytes of JSON.
- **Refresh defaults to every hour** (the DAV apps default to 4) and uses the shared sync settings
  from `core:dav`.
- **Podcasts** (a separate app, built alongside) has its own feed parser for now; one shared
  `core:feed` module can follow once both are merged.

## 2026-11-25: Podcasts app (Accepted)

The maintainer asked for a podcast app to join the suite, kept simple in the manner of Apple
Podcasts and the old Google Podcasts (they aren't a heavy podcast listener).

- **Finding shows: Apple's iTunes Search API and fyyd**, searched together, plus "Add by URL"
  (a feed or an Apple Podcasts link) and OPML import. Both directories are keyless; only the
  search words are sent. Apple's is the most complete directory (AntennaPod uses it too); fyyd is
  an open one. Searching a proprietary service makes the app NonFreeNet on F-Droid, which the
  maintainer accepted. Podcast Index was set aside because it needs an API key in the app.
- **No sync server in 0.1** (gPodder / Nextcloud gPodder Sync can come later).
- **Streaming, manual downloads and automatic downloads of new episodes on Wi-Fi**, into the
  app's own external folder (no storage permission). Downloads are WorkManager foreground work
  (`dataSync`).
- **Cleartext HTTP is allowed** in this app only: many feeds and audio files are still plain
  HTTP.
- **Our own feed parser** (SAX through `javax.xml`, streaming), no new dependency. Feeds, built
  at the same time, has its own (XmlPullParser); a shared `core:` module for both can be
  considered later.
- Icon colour 7B3FB5 (violet, between Clock's and Gallery's hues).

## 2026-11-25: Files gets a PDF viewer, on androidx.pdf 1.0.0-beta01 (Accepted)

Files opened PDFs only through another app, and with none installed it said so. The maintainer
chose a viewer inside Files over a separate Documents app (as Files by Google does): one less
icon, and other apps' PDFs (mail, browser, Messages) open in it too. Scanning stays out: the
maintainer uses Papra for that.

- **Library:** `androidx.pdf` (`pdf-compose` for the `PdfViewer` composable, `pdf-document-service`
  for `SandboxedPdfLoader`). It parses PDFs in an `isolatedProcess` service, so a malicious file
  can't reach the app's data, and backports rendering to minSdk 28. Apache 2.0, no Play
  Services (the OCR add-on, `pdf-ocr-play-services`, is not used).
- **Pre-release exception:** it has no stable release; 1.0.0-beta01 is the first beta and the
  Compose API is `@ExperimentalPdfApi`. Move to stable when it ships.
- **Views inside:** `PdfViewer` wraps the library's own `PdfView` (a View) in `AndroidView`. Our
  code stays Compose; this is the same as using any Compose component built on a View, and
  writing a renderer, text selection and zoom ourselves isn't worth it.

## 2026-11-23: Weather fills BOM's gaps from Open-Meteo; no pollen outside Europe (Accepted)

The maintainer noticed no visibility, pressure, air quality or pollen for Melbourne.

- **Visibility and pressure:** BOM's API has neither. For BOM places, the Open-Meteo forecast
  already fetched for the hours past BOM's three days now also supplies visibility and pressure
  for BOM's own hours, and pressure now. BOM's values stay the source for everything it has.
- **Air quality** was a bug, not a gap: it (and warnings) loaded only after a network fetch, so a
  fresh cached forecast never showed them. They now load on every open.
- **Pollen:** Open-Meteo's pollen (CAMS Europe) covers Europe only. Australia's real pollen counts
  (AusPollen / Melbourne Pollen, University of Melbourne and AirHealth) have a JSON feed behind
  their sites, but their terms forbid reproducing the forecasts without written permission.
  Google's Pollen API needs a key with billing, which Tessera can't ship. The maintainer chose to
  skip pollen for Australia for now; asking AusPollen for permission is the way to add it later.

## 2026-11-23: Phone stays "experimental" until call waiting is tested on a real phone (Accepted)

The review for lifting the label found one gap a daily dialler can't have: with a second call,
the screen showed the held call, so hang-up could end the wrong one, and there was no swap.
Phone 0.7 adds call waiting (Hold & answer, End & answer, Swap). The emulator's modem can't hold a
call or take a second one, so the label goes once the maintainer has tested, on their Pixel: call
waiting both ways and swapping, Bluetooth audio, and the screen turning off at the ear.

## 2026-11-23: Sports' live score as an Apple Sports-style card, not a Live Update (Accepted)

The maintainer asked for the live score to look like Apple Sports' lock-screen card: logos and big
scores at the sides, the clock between, names under the logos (right-aligned for the home team),
the situation and last play below. Android promotes a notification to a Live Update (the status
bar chip, the pinned place on the lock screen) only with a standard layout, so a custom one can't
be both. The maintainer chose the layout.

- The notification is a RemoteViews layout (collapsed and expanded) in the system's frame
  (`DecoratedCustomViewStyle`), like Clock's widget: notifications can't be Compose. Text uses the
  system's notification styles, so light and dark follow the shade.
- `POST_PROMOTED_NOTIFICATIONS` is dropped; the setting is now "Live scores".
- ESPN's last play and football's down and distance are read for it.

## 2026-11-23: Calendar, Contacts and Tasks sync with your own server, without DAVx5 (Accepted)

The maintainer asked for Tessera to replace DAVx5, with DAVx5's sync settings (they use "every 4
hours, and immediately on local changes" for contacts, calendars and tasks), calendar colours with
a picker and hex codes, and both of DAVx5's contact group methods. Spec: docs/sync.md.

- **`core:dav`** holds what the three apps share: the WebDAV client, discovery, iCalendar and
  vCard text, the sign-in form and setup page, the encrypted account and the Sync settings.
- **Calendar and Contacts sync into Android's own databases** through an account and sync adapter
  per app, as DAVx5 does, so every app sees the data and edits anywhere are picked up. Each app
  signs in on its own: sharing one sign-in would mean passing a password between apps.
- **Intervals as DAVx5's** (manual, 15 min to once a day; default 4 hours), immediately on local
  changes (on by default) and Wi-Fi only, scheduled with WorkManager.

## 2026-11-23: Recorder app (Accepted)

The maintainer asked for a voice recorder in the spirit of Pixel Recorder, as the next app after
Tasks (an authenticator was considered and deferred: the maintainer keeps 2FA in Bitwarden).

- **Recordings are shared files** in `Recordings/Tessera` (MediaStore), not in the app's private
  storage, so Files, other players and backup or sync tools see them. No storage permission is
  needed for the app's own files. The cost: after a reinstall Android no longer counts the old
  files as the app's, so v0.1 doesn't list them (they stay in the folder).
- **AAC in .m4a** through MediaRecorder: every phone and computer plays it, and the media server
  closes the file properly even if the app is killed.
- **A foreground service of type microphone**, started only from the app's own screens (Android
  14+ refuses one started from the background); the Quick Settings tile opens the app to record.
- **No network permission.** Transcription is left out of v0.1: on-device speech models are large.
- During a call Android silences other apps' microphones; the recording carries on (that stretch
  is silent) rather than pausing itself, which could leave it paused for good.

## 2026-11-22: Tasks app with its own CalDAV sync (Accepted)

The maintainer asked for a Tasks app modelled on Google Tasks, for simple daily tasks and
repeating medication reminders, used mostly from a home-screen widget. It syncs VTODOs over CalDAV
itself ("option C"), not through DAVx5 and the OpenTasks provider, so it needs no other app and
works the same with or without DAVx5. A list can also stay on the phone only.

- **Network:** `INTERNET`, only to the server the person adds. Plain `http://` only for private
  and Tailscale addresses. `ServerAddress` (that check) moved from Music into `core:settings`, and
  `SecretBox` (the Keystore-encrypted password) with it, now that two apps need them.
- **OkHttp** for WebDAV: `HttpURLConnection` can't send PROPFIND, REPORT or MKCALENDAR. It's
  Apache-2.0 and on F-Droid.
- **Exact alarms** (`SCHEDULE_EXACT_ALARM`, asked in setup) so medication reminders come on time.
  Without it Android may deliver a reminder up to an hour late, and the list says so with a
  button to allow it.
- Tested against Radicale, which OpenCloud uses for CalDAV.

## 2026-11-22: Android Auto for Music and Messages only (Accepted)

The maintainer asked for Android Auto where it makes sense. Android Auto accepts third-party
media, messaging (through notifications), navigation, points of interest and a few other
categories; calendars, tasks, notes and the rest aren't allowed. Phone calls already reach the
car through Telecom whichever dialer is default. So: Music (a MediaLibraryService) and Messages
(its existing MessagingStyle notifications). Neither needs a Google library.

## 2026-11-22: Music looks up lyrics on LRCLIB, only if turned on (Accepted)

The maintainer asked for lyrics like Spotify's. Lyrics come from their server first; most
libraries have none, so Music can also ask LRCLIB, an open, keyless lyrics database. It's off by
default and sends only the song's title, artist, album and length. Shuffle now reorders the queue
itself (Media3 shuffle orders are invisible to the queue). The Reorderable library (Apache 2.0)
is used for dragging songs in the queue.

## 2026-11-22: Music plays from Subsonic servers (Accepted)

The maintainer keeps their music in Navidrome (HTTPS, reached over Tailscale), so Music 0.4 adds
a Subsonic-compatible source, chosen in first-run setup or Settings. Music now has `INTERNET`,
used only for the server the person adds. Plain http is allowed by the network security config
but refused by the app outside private networks and Tailscale; user-installed CAs are trusted
for self-hosted servers with a private CA. An exported, read-only `ArtProvider` serves cover art
to media controllers. Jellyfin (not Subsonic) is out of scope. See docs/music.md.

## 2026-11-22: First-run setup for every app but Calculator (Accepted)

The maintainer agreed: a shared setup (welcome, one page per permission, restore) on fresh
installs only; apps that can't work without a permission block on a "needs access" screen;
"Restore all" from any app's setup covers the others; optional features stay in Settings. See
docs/setup.md.

## 2026-11-22: Phone labels spam from your own reports; no community list yet (Accepted)

The maintainer chose: a community spam list if a popular, trusted one exists; label only (never
silence or reject); reports stay on the phone. No list met that bar (Yet Another Call Blocker's
database is a proprietary app's service; no downloadable Australian list), so Phone 0.5 labels
numbers the person reported, and caller location comes from libphonenumber's offline data. A
list can be added later behind the same label.

## 2026-11-22: Backups are files, per app and for the whole suite (Accepted)

The maintainer asked for backup and restore and left the design to Claude. Each app backs up its
own data to a file the person picks (SAF), and "Back up all Tessera apps" puts every app's backup
in one file, collected through the existing signature-checked settings provider. No cloud and no
new permissions. Android's own providers (contacts, calendar, messages, call log) aren't
included: they belong to the system and have their own export paths. See docs/backup.md.

## 2026-11-22: Clock's widget is a RemoteViews layout, not Glance (Accepted)

A clock widget must show the current minute. Glance has no `TextClock`, and redrawing a Glance
widget every minute would wake the app 1,440 times a day. The Clock widget is therefore a plain
`AppWidgetProvider` with an XML RemoteViews layout (`widget_clock.xml`). It's the only XML layout
in the suite and is allowed as a resource. Other widgets keep using Glance.

## 2026-11-21: Sports joins the suite, with scores from ESPN (Accepted)

**Decision:** Add a Sports app (the maintainer asked for it, after Apple Sports). Scores, fixtures
and standings come from ESPN's public JSON (`site.api.espn.com`), which the maintainer chose over
TheSportsDB (live scores need a paid key) and league-specific APIs (a key each). Leagues: NBA, WNBA,
NBL, AFL, NRL, MLB, NFL. Live Updates for followed teams' games are in v0.1.

**Reason:** ESPN is keyless and covers every requested league but one, with live scores. It's
undocumented and unofficial, so the app reads it behind a `ScoreSource` interface, and F-Droid
would mark it NonFreeNet. The WNBL isn't on ESPN; it needs another source later.

**Status:** Accepted (maintainer, 2026-11-21).

## 2026-11-21: Weather joins the suite; the Bureau for Australia, Open-Meteo elsewhere (Accepted)

**Decision:** Add a Weather app (the maintainer asked for it). It is the first Tessera app that
uses the network, which docs/weather.md justifies. Places in Australia get the Bureau of
Meteorology's issued forecasts and observations, through the API its own app uses; everywhere
else, and whenever BOM fails, forecasts come from [Open-Meteo](https://open-meteo.com) (open
source, keyless, CC BY 4.0, credited). Place search uses Open-Meteo. Only rounded coordinates or
a 6-character geohash are sent. Location is optional (`ACCESS_COARSE_LOCATION` through the
platform `LocationManager`, not Play Services).

**Reason:** The maintainer trusts the Bureau's forecasts. Weather 0.1 used Open-Meteo alone,
and its notes said Open-Meteo includes BOM's ACCESS-G model: that was wrong. Checked on
2026-11-21, Open-Meteo's `bom_access_global` had returned no data for at least 30 days, so its
Australian forecasts come from global models. BOM's app API is undocumented and Australia-only,
hence the Open-Meteo fallback.

**Amended 2026-11-21 (Weather 0.3):** for the day details, an Australian place also fetches
Open-Meteo, whose hours fill only what BOM's three-day hourly forecast doesn't cover (BOM's own
hours always win; the screen credits Open-Meteo for them). The maintainer asked for every day to
open an hour-by-hour view, which BOM alone can only give for three days.

**Status:** Accepted (maintainer, 2026-11-21).

## 2026-11-19: Messages is a full default SMS app (Accepted)

**Decision:** Messages 0.2 can be the default SMS app. It receives SMS and MMS, notifies, records
what it sends, and deletes, marks read and blocks. The maintainer asked for delete and mark as
read, and Android only allows those for the default app.

**How MMS works without hidden APIs:** Android moves the bytes (`SmsManager` downloads and sends
over the carrier's MMS connection). The app decodes and encodes the PDUs itself
(`engine/Pdu.kt`, unit tested) and writes the messages through the public `Telephony` provider.

**Risk:** MMS behaviour varies by carrier and can't be tested on the emulator. Until it's been
tested on a real phone, it stays opt-in through the "Set as default" banner, and the previous
messaging app can be made default again at any time.

**Pin and archive** are kept in the app's own preferences, because the message database has no
field for them.

## 2026-11-19: Launcher and Camera are dropped from the suite (Accepted)

**Decision:** Tessera no longer includes a launcher or a camera. The modules, specs and CameraX
catalog entries are removed; the last versions are in git history (tags `launcher-v0.1.1` and
`camera-v0.1.0`).

**Reason:** the maintainer doesn't need them. The suite focuses on the apps that replace Google's
defaults where there's a clear gap.

## 2026-11-19: Keyboard is dropped from the suite (Accepted)

**Decision:** Tessera no longer includes a keyboard. The module, spec and dictionary script are
removed; the last version is in git history (tag `keyboard-v0.2.0`).

**Reason:** in testing on a real phone, fast typing dropped keys and felt laggy. A keyboard has to
match a mature system keyboard to be worth switching to, and the maintainer chose not to pursue it.

## 2026-11-19: Keyboard dictionary and autocorrect (Superseded: Keyboard dropped)

**Decision:** The keyboard ships an English dictionary built from SCOWL (which words exist) and
FrequencyWords (how common they are), and corrects typos offline. Auto-capitalisation applies to
sentence starts in every ordinary text field unless turned off.

**Reason:**

- **Two sources:** FrequencyWords alone strips apostrophes and contains subtitle typos ("helo"),
  so it can't say which words are real. SCOWL is the list spell checkers use, but has no
  frequencies.
- **Licences:** SCOWL's licence is permissive. FrequencyWords' content is CC BY-SA 4.0, which is
  one-way compatible with GPLv3. Attribution is in `assets/en.dict.NOTICE` and on the keyboard's
  settings screen.
- **Capitalisation:** many apps (including Compose text fields by default) don't set
  `TYPE_TEXT_FLAG_CAP_SENTENCES`, so following only the field gave no capitals in most apps.

**Privacy:** the keyboard still has no network permission. Learned words are stored only in the
keyboard's own preferences, and nothing is learned in incognito fields.

## 2026-11-19: Messages isn't a default-SMS-app candidate yet (Superseded the same day)

**Decision:** Messages v0.1 doesn't declare the components that would let it become the default
SMS app. It reads every conversation, sends SMS, and keeps a private log of what it sent.

**Reason:**

- **MMS:** a default SMS app must receive MMS, which needs WAP-push PDU download and decoding
  with no public API. Becoming default without that would silently lose picture messages and
  group chats.
- **Hidden sent messages:** Android records SMS sent by a non-default app in the shared database,
  but hides those rows from the app that sent them. Testing showed this. The private sent log
  lets them appear in Tessera's own conversation view; every other messaging app sees them from
  the database.

**Next:** MMS receiving (PDU parsing, download through `SmsManager.downloadMultimediaMessage`)
before offering the default role.

## 2026-11-19: Phone is opt-in for in-call handling (Accepted)

**Decision:** Phone works fully as an ordinary app: recents, favourites, contacts and the keypad,
with calls placed through Telecom and shown by the current phone app. Its own in-call screen
(`InCallService`) is used only after the user explicitly makes it the default phone app from
the banner.

**Reason:** A broken default phone app can stop you from answering calls. Making the in-call
part opt-in means installing Tessera Phone can't break calling. Testing on the emulator found
two crashes, which are now fixed:

- A call-style notification posted outside a foreground service.
- The wrong bind permission, so the default-phone role was refused.

Real-device and SIM testing is still needed before recommending it as the default.

## 2026-11-19: Settings in every app; app icon styles; shared theme (Accepted

*App icon styles superseded on 2026-12-16: Light is the default and Custom is removed (above).*

**Request:** every app gets a settings page with an App icon setting (Dark, Light and Custom,
where Custom takes any foreground and background colour) and an option to give every Tessera
app the same theme.

**Decisions:**

- **`core:settings`** holds the shared settings screen (`TesseraSettingsActivity`),
  appearance settings and theme sync. It's the second shared module, because every app needs it.
  Apps call `setTesseraContent { }` instead of `enableEdgeToEdge()` + `setContent { TesseraTheme {} }`.
- **Theme:** System, Light or Dark, wallpaper colours on or off, and pure black for OLED. Light
  and dark go through `UiModeManager.setApplicationNightMode` (API 31+), so the window
  background, splash screen and system bars follow, not only the Compose content.
- **App icon styles:** Colour (the existing icon), Light, Dark and Custom. Colour, Light and
  Dark are built-in icons switched with `activity-alias` launcher entries.
  - The switch waits until the app goes to the background, because Android closes a task
    whose launch component gets disabled.
  - `scripts/launcher-icons.sh <app> <RRGGBB>` generates all three variants from one glyph and
    one colour.
- **Custom icon colours are a pinned home-screen shortcut, not the app-drawer icon.** Android
  has no API for an app to recolour its own launcher icon. The only built-in mechanism is
  switching between icons the APK already contains, so arbitrary colours can't be one of them.
  - The custom icon is drawn at full adaptive-icon size with
    `Icon.createWithAdaptiveBitmap`.
  - It is pinned with `ShortcutManager.requestPinShortcut`, and recolouring updates it in place.
  - The app drawer keeps the Colour icon.
  - Launchers, including AOSP Launcher3, may show a small app badge on the shortcut.
  - The screen says all of this. If the user prefers a fixed palette of built-in coloured
    icons instead, that's a small change.
- **Same theme in all Tessera apps:** each app exports a `SharedSettingsProvider` (`call()`
  only), found through an intent filter, so package visibility works through `<queries>`.
  - **Who can call:** a caller is served only if `PackageManager.checkSignatures` matches.
    A signature-level custom permission was rejected: two apps that define the same
    permission with different signers can't both be installed, which would break mixing
    GitHub and F-Droid builds.
  - **Conflicts:** the newest change wins (by timestamp). The sync switch is shared too, so
    turning it on or off in one app does the same everywhere.
  - **New apps:** an app installed later adopts the shared theme on first launch.
  - **Storage:** settings live in device-protected storage, so Clock's ringing screen can
    read them before the first unlock.
- Each app's settings activity handles `APPLICATION_PREFERENCES`, so system Settings > Apps
  links to it.

## 2026-11-19: How Clock delivers alarms (Accepted)

**Decision:**

- Alarms use `AlarmManager.setAlarmClock`, with `USE_EXACT_ALARM` on API 33+ and
  `SCHEDULE_EXACT_ALARM` (`maxSdkVersion` 32) below that.
- Ringing runs in a foreground service of type `systemExempted`, with a full-screen-intent
  notification.
- State is JSON (kotlinx.serialization) in **device-protected storage**, and the receivers are
  direct-boot aware.
- Timers use `setExactAndAllowWhileIdle` on the elapsed clock instead of `setAlarmClock`.

**Reason:**

- `setAlarmClock` is the only API that is both exact and exempt from Doze.
- Android's foreground-service documentation lists apps holding either exact-alarm permission as
  eligible for `systemExempted`. Its alternatives are `mediaPlayback`, which can't be started from
  boot on Android 15+, and `shortService`, which is limited to 3 minutes. Neither fits.
- Device-protected storage lets alarms be rescheduled from `LOCKED_BOOT_COMPLETED`, before the
  first unlock.
- Timers stay off `setAlarmClock` so they don't show up as the "next alarm" on the lock screen.

**Verified on emulators:** API 37 (alarm, snooze, timer in forced deep Doze, rescheduling after
a reboot before first unlock) and API 31 (alarm via `SCHEDULE_EXACT_ALARM`, the untyped
`startForeground` path, and the revoked-permission banner).

**Risk to watch:** `setExactAndAllowWhileIdle` is rate-limited while the device is idle. The
emulator Doze test covers a single timer. Several timers expiring within minutes of each other
in deep Doze haven't been tested on a real device.

**Also added:** `kotlinx-serialization-json` and the Kotlin serialization plugin (JetBrains,
Apache-2.0, F-Droid compatible). The ktlint line limit is now 140, which is common for Compose
code.

## 2026-11-19: Static analysis is Android Lint + Compose lint rules + ktlint, without detekt (Accepted)

**Decision:** Android Lint (warnings treated as errors) with Slack's `compose-lint-checks`,
plus ktlint 1.8 in the `ktlint_official` style. Detekt isn't used for now.

**Reason:** Detekt 1.23.x (the latest stable) is built against Kotlin 2.0, and this project uses
Kotlin 2.4. Detekt 2.0 is still alpha. The Compose-specific rules people usually add through
detekt are also available as Lint checks. Revisit when detekt 2.0 is stable.

Lint checks that only report newer dependency versions (`GradleDependency`,
`NewerVersionAvailable`, `AndroidGradlePluginVersion`, `OldTargetApi`) are disabled so that a
new upstream release can't break CI on its own. Dependabot opens weekly update PRs instead.

## 2026-11-19: Screenshot tests generated from @Preview with Roborazzi (Accepted)

**Decision:** Roborazzi with Robolectric (native graphics, SDK 37). Its preview scanner turns
every `@Preview` into a screenshot test, and `@TesseraPreviews` gives the standard
phone/dark/landscape/tablet set. Goldens are committed and checked in `check`.

**Reason:** Roborazzi needs no device and fits Robolectric, which the apps' logic tests already
use. Generating tests from previews means screen authors write a preview, not test code.
Paparazzi would also work, but it doesn't use Robolectric's real Android framework.

**Pins:** `espresso-core` is forced to 3.7.0 because the 3.5.1 pulled in by Compose UI test
crashes on SDK 37. `ComposablePreviewScanner` was pinned to 0.9.3 because 0.10.0 is
binary-incompatible with Roborazzi 1.79.0. Remove the espresso pin when upstream catches up.
(2026-12-22: Roborazzi 1.82 is built against scanner 0.11 and refuses 0.9, so the two moved together.
The scanner stays below 0.12 until a Roborazzi release is built against it.)

## 2026-11-19: Files requests all-files access by default (Accepted)

**Decision:** Files asks for `MANAGE_EXTERNAL_STORAGE` ("All files access") on first launch,
as most file managers do. This replaces the founding preference for SAF and scoped storage
**for Files only**. Every other app still prefers system pickers.

**Reason:** Since Android 11, SAF can't browse the root of shared storage or `Android/data`,
and every folder needs its own picker grant, which makes a general-purpose file manager
impractical. F-Droid allows the permission. Google Play would require a policy declaration if
the app is ever published there.

## 2026-11-19: Private GitHub repo; merge each branch when CI passes (Accepted)

**Decision:** The repository is `michaelmassoni/tessera` and stays private for now. Each task
gets its own branch and pull request, which is merged into `main` once CI passes, so later
branches build on it.

## 2026-11-19: Package prefix io.github.michaelmassoni.tessera (Accepted)

**Decision:** Apps use `io.github.michaelmassoni.tessera.<app>`, replacing `org.tessera.<app>`.

**Reason:** `tessera.org` belongs to an unrelated nonprofit, and an Android package name can
never change after publication. The `io.github.<user>` namespace is one the maintainer already
controls, at no cost. The GitHub account name "Tessera" is also taken. The project name
Tessera itself is unchanged: there are no F-Droid or Android collisions.

## 2026-11-19: material3 pinned to 1.5.0-rc01 (Superseded 2026-11-26)

**Superseded 2026-11-26:** material3 1.5.0 stable shipped on 2026-11-18. The catalog now uses it
(still over BOM 2026.09.00: 1.5.0 needs only Compose 1.12), so the pre-release exception is
closed. BOM 2026.11.01, which ships 1.5.0, also brings Compose 1.13; that needs compileSdk 37.1
and moving the remaining `TextFieldValue` / `VisualTransformation` fields (core:dav, Messages,
Notes, Music) to the state-based API, so it's a separate step on the roadmap. Dependabot offered 1.6.0-alpha01 only because we were on a
release candidate; on a stable version it proposes stable updates only.


**Decision:** Override the Compose BOM (2026.09.00, which ships material3 1.4.0) with
material3 `1.5.0-rc01`. Every other Compose artifact stays on the stable BOM (Compose 1.12.1).

**Reason:** In material3 1.4.0, the newest stable release (Sep 2025), `MaterialExpressiveTheme`,
`MotionScheme.expressive()` and `ExperimentalMaterial3ExpressiveApi` are `internal`, so the
founding decision "Material 3 Expressive" can't be built on stable. 1.5.0-rc01 (published
2026-11-04) is a release candidate. Its declared dependencies are the stable Compose 1.12.0
libraries.

**Consequences:** Expressive APIs still need `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`.
Keep those opt-ins inside `core:design` wherever possible, so that API changes are absorbed in
one module. Move to 1.5.0 stable as soon as it's released.

## 2026-11-19: Optional Nix dev shell (Accepted)

**Decision:** Add `flake.nix` as an optional local toolchain. The build itself doesn't depend
on Nix: CI and F-Droid use a standard JDK and Android SDK.

**Reason:** The maintainer's machine runs NixOS, where AGP's downloaded aapt2 can't run and
the SDK can't be installed imperatively.

## 2026-11-19: Founding decisions (Accepted)

Name Tessera, GPL-3.0, a fresh Compose codebase (Fossify used as a feature checklist only),
Material 3 Expressive with dynamic color, Kotlin + Compose + Gradle KTS with a version catalog,
minSdk 31 and target/compile SDK 37, a monorepo with `core:*` and `apps/*`, no proprietary
dependencies or Play Services, F-Droid/IzzyOnDroid/GitHub Releases first. CLAUDE.md lists the
build order.

Build details added to support these decisions:

- build-tools pinned to 37.0.0, because AGP 9.5 otherwise picks 36.0.0. Pinning also helps
  reproducible builds.
- `dependenciesInfo` disabled in every app. F-Droid rejects the Google-encrypted dependency
  blob.
