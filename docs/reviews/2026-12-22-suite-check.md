# Suite check and plan: 22 December 2026

A check of all 19 apps, `core:*`, the build and the GitHub repository, and the plan for fixing what it
found. **Working from this file:** pick the first item that isn't done in the earliest open wave, do it
in its own worktree and PR, and tick it here with the PR number and version once it merges.

**How it was checked:** sync, backup, storage, Messages and Music playback were read closely; most
screens were only searched for known problem patterns. Nothing was run on a phone. *Confirmed* means
built or tested; everything else is from reading the code, so reproduce it (a failing test first)
before fixing it.

**Status, 2026-12-22:** everything has shipped except W2.7, which needs the maintainer's Pixel. What wasn't tried
on a real phone or server is in [roadmap.md](../roadmap.md), Left over from the suite check.

## Rules for parallel work

- Items in one wave don't share files, so they can run at the same time. Don't start a wave until the
  one before it has merged.
- One Gradle build at a time on the maintainer's machine (15 GB of memory).
- A PR bumps only the apps whose own code it changes. A `core:*` change that shows in other apps is
  bumped for the rest in one PR at the end of its wave (W1.7), or every PR would conflict.

## Wave 1: bugs

- [x] **W1.1 Health widget, shared R8 rules, CI check** (#246, Health 1.6.2). *Confirmed.* Health 1.6.1's APK has no
  constructor for `TickHabit`, which Glance creates by reflection, so ticking a habit from the widget
  can't work. Health and Podcasts lack the keep rules in the other widget apps' `proguard-rules.pro`.
  Move the rules to `build-logic/` for every app, and have CI build release APKs and check them.
- [x] **W1.2 Backups** (#247). `core:settings`, Music and Recorder.
  - `BackupArchive.writeSuite` holds each app's backup in memory and leaves out one that fails without
    naming it. Stream through a temporary file and name the apps left out.
  - `SharedSettingsProvider.openFile` closes the pipe normally when a backup fails, so half a backup is
    saved as a whole one. Close with an error. The same goes for `SuiteBackup.restore`.
  - A restore must refuse a cut-off zip before it empties the app's data.
  - Leave out Music's `files/downloads/` and Recorder's `files/models/`.
  - `SuiteBackup.restore` gives up after 10 seconds, though a big restore may still finish.
- [x] **W1.3 Files trash** (#249, Files 1.0.2). `Trash.purge` runs at every launch and forgets items whose file it can't
  see, so an SD card that's out loses its trash. Forget only when the volume is mounted; bring back
  items found in `.Trash-tessera` but not in the index; don't treat an unreadable index as empty; cope
  with names too long for the `<uuid>-` prefix.
- [x] **W1.4 DAV sync** (#250; Calendar, Contacts and Tasks 1.0.2). `core:dav`, Calendar, Contacts and Tasks.
  - `ICal.fold` can split a surrogate pair: an emoji there reaches the server as `??`. *Confirmed.*
  - `ICal.unfold` is quadratic: 10 s for a 2 MB photo on a desktop. *Confirmed.* `VCard.kt` and
    `Ics.kt` have the same loop.
  - A refused DELETE (403, 5xx) is ignored: the item goes here and stays on the server.
  - One refused PUT throws and stops the whole sync, every time (a read-only list in Tasks: 403).
    Skip that item, carry on, and report it.
  - Contacts writes row by row: use `applyBatch`, so an interrupted sync leaves no half contact.
  - Calendar: after uploading a deleted changed occurrence, its row is removed but the series gets no
    EXDATE, so it may come back. Needs a device or emulator to confirm.
  - Tests for `CalendarSync` and `ContactsSync`, which have none.
- [x] **W1.5 Music saving.** Playlist saves run at once and share one temporary file, so a quick second
  edit can be lost. `saveQueue` has the same race, encodes the whole queue on the main thread every
  10 s, and its last save is cancelled in `onDestroy`: save the position apart from the queue.
  `LikeStore.set` reads and writes outside its lock. Set an unreadable file aside.
- [x] **W1.6 Messages: failed sends** (#252, Messages 1.5.3). A failure only shows a toast. Post a notification that opens the
  conversation (scheduled messages above all), and let a failed MMS be sent again. A picture that
  can't be read is dropped silently: say so.
- [x] **W1.8 Choose what to back up** (#251; the maintainer's request, 2026-12-22). Before the suite
  backup starts, list every Tessera app found, each with a switch, all on by default, so it's clear that
  all were detected and any can be left out. List an app that can't be backed up with the reason.
  Afterwards, name what was saved and what failed.
- [x] **W1.9 Recorder: transcripts follow their recordings** (#253, Recorder 1.0.2) (the maintainer's decision, 2026-12-22). They're
  in backups but stored by MediaStore id, which differs between phones, so one could show on the wrong
  recording. Keep them, and match them to the recording itself.
- [x] **W1.10 Contacts groups.** (#254, Contacts 1.0.2) With separate group vCards, a group with a member this phone doesn't have is
  sent back without them. Found while doing W1.4.
- [x] **W1.7 Bump the other apps** for W1.2 and W1.8 (Recorder's note goes with W1.9).

## Wave 2: shared foundations and the build

- [x] **W2.1 One safe file store.** Tasks, Feeds, Podcasts, Sports and Weather treat an unreadable file
  as empty and then write over it. Give `core:settings` one atomic JSON file helper (temporary file,
  sync to disk, rename; an unreadable file is set aside), and move every app's copy to it.
- [x] **W2.2 Startup:** Feeds and Tasks read their whole data file on the main thread at launch. Load
  off it, after W2.1.
- [x] **W2.3 Release lint and workflow.** (#256) `release.yml` and decisions.md say releases run
  `lintVitalRelease`; `checkReleaseBuilds = false` stops it (*confirmed*). Turn it on or correct them.
  Pin the actions to commits. Bring the Actions cache under 10 GB (12.3 GB on 2026-12-22).
  GitHub's dependency graph sees none of the Gradle libraries (only the Actions), so Dependabot can't warn
  about them: send it the list from CI (setup-gradle's `dependency-graph`, in a job of its own, as it needs
  write access), and check they appear. Main's full build takes 24 minutes with the release APKs (15
  before): look at running tests in parallel.
- [x] **W2.4 Dependencies:** (#258) core-ktx 1.20.0, Coil 3.7.0, Roborazzi 1.82.0 (check the preview scanner
  pin), libphonenumber 9.0.46. Dependabot's last PR was on 2026-12-09: check its log.
- [x] **W2.5 README:** (#255) it says 16 apps and offers custom icon colours, removed on 2026-12-16.
- [x] **W2.6 Repository settings** (done 2026-12-22, with the maintainer's yes): protect `main`, turn on Dependabot
  alerts, secret scanning and push protection, delete the leftover `faster-checks` branch.
- [ ] **W2.7 Measure** cold start and scrolling on the Pixel, then decide on baseline profiles (on hold
  since 2026-11-27).

## Wave 3: missing features

Each starts with its app's spec. The order is a suggestion.

- [x] **W3.1 Scheduled automatic backups** (suite), to a folder the person picks. Authenticator's keys
  are unencrypted in Tessera backups (decision of 2026-11-29): settle that first.
- [x] **W3.2 Messages (1.6.0):** choose the SIM, and answer on the SIM that received the message.
- [x] **W3.3 Podcasts (1.1.0):** carry on an interrupted download instead of starting again.
- [x] **W3.4 Calendar (1.1.0):** answer invitations, and see who's invited.
- [x] **W3.5 Notes (1.1.0):** sync with your own server.
- [x] **W3.6 Files (1.0.4):** with an SD card out, Trash says it's empty: say that items on the card come back with it.
  Found while testing 1.0.2 with an ejected card, which works.

## Then: new apps

Agreed with the maintainer on 2026-12-22 as the next candidates, once everything above is done:

- **Journal:** a private diary on the phone.
- **Translate:** translation on the phone, with downloaded language models, as Recorder does for
  speech. Research engines, model licences and sizes before the spec.

An ebook reader and a password manager were also raised, and not chosen.
