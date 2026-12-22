# Backup and restore

Every Tessera app can save its data to a file and restore it, and any of them can do it for all
the Tessera apps at once. There's no cloud: files go wherever the person saves them (the
Storage Access Framework), such as Downloads, a USB stick or a sync folder.

## Where

Settings → Backup (titled "Backup & import" in apps that also import and
export their own formats, such as OPML), in every app (the shared settings screen in `core:settings`):

- **Back up**: this app's data to "Tessera Notes 2026-11-22.zip".
- **Restore**: from such a file, after a confirmation that names the app and the backup's date.
  The app then restarts.
- **Back up all Tessera apps**: opens **Apps to back up**, which lists every installed Tessera app,
  this one first, each with a switch. All are on every time: a choice isn't remembered, so an app
  can't be missing from a backup because it was turned off months ago. Authenticator's row says that
  its keys are unencrypted in the file, and Journal's that its pages are. Apps that can't be backed up
  from here are listed below with the reason: signed differently, or from before backups. **Back up 18
  apps** then asks where to save one file, "Tessera 2026-11-22.zip"; with every app off it can't be pressed. Afterwards a dialog
  names the apps in the file, those that failed and those left out.
- **Restore all Tessera apps**: lists the installed apps the file has data for, then restores
  each (the others first; each restarts itself), and this one last.

## What's in a backup

An app's private files and settings, in normal and device-protected storage (Clock keeps alarms
in the latter): `files/`, `prefs/` (shared preferences), `de_files/`, `de_prefs/`. Left out:
temporary files, caches and library state (Glance widget state, WorkManager, profile installer),
and per app, through `<meta-data android:name="io.github.michaelmassoni.tessera.BACKUP_EXCLUDE">`:

- Weather: cached forecasts (they refresh).
- Music: the queue (content URIs that only mean something on this phone) and downloaded songs
  (they download again).
- Files: the trash index (paths on this phone; trashed files themselves aren't backed up).
- Recorder: the speech model (57 MB, downloaded again when transcription is turned on; a restore leaves
  an installed one alone) and the waveforms. Transcripts are included, filed by their recording's
  content (docs/recorder.md).

An app whose data can't be copied as it is implements `PortableBackup` on its `Application`: the
backup then also holds a portable copy (`portable/`), handed back after a restore. Authenticator uses
it because its accounts are sealed with a Keystore key that never leaves the phone; its portable copy
is the accounts unencrypted (docs/authenticator.md). Journal does the same with its pages and photos
(docs/journal.md).

What isn't Tessera's own data isn't included: contacts, calendar events, messages and the call
log live in Android's providers (Contacts can export vCards and Calendar can import ICS), and
photos, music and files are the person's files already.

Music playlists refer to songs by MediaStore id, which differs on another phone; restored there,
playlists keep their names but may lose songs.

## Format

A zip (`BackupArchive`, unit tested): a `manifest` first (properties: app package, label,
versionCode, creation time, format 1), then the files under their root names. A suite backup is
a zip of app backups (`apps/<package>.zip`) after its own manifest (app "suite").

## Automatic backups

Settings → Backup → **Automatic backups**, in every app: all the Tessera apps on this phone, on a
schedule, to a folder the person picks (a tree from the Storage Access Framework).

- **One app runs them:** the one they were turned on in, as Tessera has no central app. The others ask
  it through the settings provider (`call("auto_backup")`) and show "On in Notes", with a link to its
  settings, instead of a switch. Uninstalling that app stops the backups; the page says so.
- **How often:** every day, week (the default) or month. A job (`JobScheduler`, no new library) looks
  twice a day whether one is due, not on a low battery. So a backup that failed is tried again within
  a day. **Back up now** makes one at once.
- **Files:** "Tessera automatic 2026-12-22 0315.zip", the same suite backup as Back up all makes, so
  Restore all restores it. The newest 5 are kept. Only files this app made are ever deleted, by their
  own address, never by name. After choosing another folder, what's in the old one stays.
- **Password (optional):** with one, backups are encrypted (below) and end in `.tessera`. Without one
  they still run but leave Authenticator and Journal out, since anyone with the file could read what they
  keep encrypted on the phone; the page says so. An app older than Journal that runs the backups doesn't know
  to leave it out, so all the apps are released together with Journal's first version. The password isn't
  kept: the key made from it is, sealed with a Keystore key. If that no longer opens,
  nothing is written until a password is set again; it never falls back to a file anyone can read. A lost password can't be recovered, which the dialog says.
- **An app that fails** is named, and the backup counts as incomplete: it's kept, but it never pushes
  out a complete one, and the next run tries again. Apps that can't be reached at all (signed
  differently, too old) are listed under Last backup and don't count as failures.
- **Problems** show on the page and in a notification: at once when only the person can fix it (the
  folder is gone, the password has to be set again, nothing could go in), otherwise from the second
  failure in a row. One notification per problem, until a backup works. A run that Android stopped or
  killed counts as a failure, and its half-written file is deleted by the next run.
- **State** is in `no_backup/`: the folder's permission and the sealed key only work on this phone, so
  after moving to a new one, automatic backups are turned on again there.
- **Permissions**, now in every app: `RECEIVE_BOOT_COMPLETED`, so the schedule survives a restart, and
  `POST_NOTIFICATIONS`, asked for only when automatic backups are turned on.

## Encrypted backups

`EncryptedBackup`, unit tested; only standard algorithms, from Android's own `javax.crypto`:

- Header (60 bytes): `TESSERA1`, the iterations (4 bytes), a 16-byte salt for the password, and 32
  random bytes for this file.
- The password becomes a key with PBKDF2-HMAC-SHA256 (600,000 iterations); HMAC-SHA256 of the header
  with that key is the key for this one file.
- The backup in chunks of 64 KB, each sealed with AES-256-GCM. The nonce is the chunk's number (8
  bytes) and whether it's the last (4 bytes), and the header is authenticated with every chunk. A
  chunk that was changed, moved, left out or cut off is refused, and nothing is read from it.

Restoring asks for the password, both in Settings and in first-run setup.

## Restoring safely

- The manifest is checked first: another app's backup, or one from a newer version of this app
  (its data may not read), is refused with a message, and nothing changes.
- A backup that was cut off (a copy that stopped halfway, a full disk) is refused, and nothing changes.
  A zip ends with a record of where its directory is and how long it is, which must add up to the
  length of the file (`WholeZipInput`). Backups made before this check have it too, so they still
  restore. A cut-off suite backup is refused before the first app is restored.
- The backup is unpacked into a staging folder first; only once all of it has arrived are the
  app's files replaced. Entries whose paths would leave their folder are refused.
- The app restarts afterwards so it reads the restored data. Apps that keep system state set it
  up again: `AppBackup.consumeRestored()` is true once after a restore, and Clock then puts its
  alarms back into AlarmManager.

## Between apps

"All Tessera apps" uses the settings provider every app already exports for theme sync, with the
same check: only callers signed with the same certificate are served. `openFile("backup")`
streams the app's backup out through a pipe; `openFile("restore")` takes one in, and
`call("restore_status")` reports when it's done (then that app restarts). Apps signed differently
(a GitHub build beside an F-Droid build) can't be reached. An app from before backups doesn't know
`restore_status` and answers nothing, which is how the list tells it's too old.

An app that fails halfway ends its pipe with an error, so half a backup is never taken for a whole one;
versions from before 2026-12-22 end it normally, so the app collecting the backups checks each one is
whole as well. Each goes through a temporary file in the cache, never memory. An app that fails, or is
on a version from before backups, is named to the person. When restoring, the sender waits up to
15 minutes while the app says it's still running, and 10 seconds without an answer.
