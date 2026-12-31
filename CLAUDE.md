# Tessera: conventions for contributors and AI sessions

Tessera is a suite of free (GPL-3.0) Android apps that replace Google's default apps and should
be indistinguishable from first-party apps on current Android. Before changing anything, read this
file, search `docs/decisions.md` for what you're changing (the app, the component, the behaviour)
and read the entries you find in full. Decisions in both files are settled. To change one, raise it
with the maintainer first, then record the agreed change in `docs/decisions.md` with the date and
the reason.

## Stack

- Kotlin and Jetpack Compose only. No XML layouts and no View-based UI (the exceptions are
  manifest, resources and window themes).
- Gradle Kotlin DSL with a version catalog (`gradle/libs.versions.toml`). Every dependency and
  plugin version lives in the catalog, never inline.
- AGP 9 uses built-in Kotlin. Don't apply `org.jetbrains.kotlin.android` in modules. It's
  declared `apply false` at the root only to pin the Kotlin version.
- minSdk 31, targetSdk 37, compileSdk 37.1, build-tools 37.0.0 (pinned for reproducible
  F-Droid builds).
- Use the latest **stable** versions. Any pre-release needs a comment in the catalog and an entry
  in `docs/decisions.md` (today only `androidx.pdf` for Files).

## Layout

```
build-logic/      convention plugins: tessera.android.application, .library, .compose
core/design       TesseraTheme (MaterialExpressiveTheme + dynamic color), shared components
core/settings     settings screen, theme and icon settings, theme sync between apps, backups, the app lock (Authenticator, Journal)
core/dav          CalDAV/CardDAV client, accounts, sign-in and sync schedule (Calendar, Contacts, Tasks, Feeds, Notes)
core/cast         casting to Chromecasts and TVs without Play Services (Music, Podcasts)
core/player       the player UI Music and Podcasts share: full-player sheet, output row, smooth progress
core/barcode      scanning and drawing barcodes (CameraX + ZXing): Authenticator, Wallet, Contacts
core/testing      test-only: the preview tester that adds accessibility checks to screenshot tests
scripts/          launcher-icons.sh (generates Colour/Light/Dark launcher icons), fastlane-images.sh and
                  fdroid-metadata.sh (F-Droid store listings and recipes; docs/fdroid.md)
                  release.sh (bump and tag), wait-ci.sh (wait for CI), emu.sh (drive the emulator)
                  dav-servers.sh (real sync servers in containers, and the tests against them)
apps/<name>       one application module per app, package io.github.michaelmassoni.tessera.<name>
docs/<name>.md    spec for each app, written before the implementation
docs/decisions.md dated decision log
```

- An app depends only on `core:*`, never on another app.
- Add a new `core:*` module only when a **second** app needs the code. Until then the code stays
  in the app.
- Keep logic in plain, testable Kotlin classes (no Android types where you can avoid them) and
  keep composables thin. Every non-trivial logic class gets unit tests.

## Build and quality

- Modules apply convention plugins and set only `namespace` (plus `applicationId` and
  versions for apps). Put shared Gradle config in `build-logic/`, never copy it between
  modules.
  - `tessera.android.application` gives an app SDK levels, Compose, `core:design`, R8, F-Droid
    settings, lint, ktlint and release signing.
  - `tessera.android.library` is for `core:*`. Add `tessera.compose` if the module has UI.
- `./gradlew check` runs Android Lint (warnings are errors, plus Slack's Compose lint rules),
  ktlint (`ktlint_official` style, configured in `.editorconfig`), unit tests and screenshot
  tests. Auto-format with `./gradlew ktlintFormat` and `./gradlew -p build-logic ktlintFormat`.
- **Screenshot tests:** every `@Preview` becomes a Roborazzi test under Robolectric (SDK 37).
  Annotate screen-level previews with `@TesseraPreviews` (phone, phone dark, landscape, tablet)
  and use `TesseraTheme(dynamicColor = false)`. Goldens live in `<module>/screenshots/` and are
  committed. After an intended UI change, run `./gradlew recordRoborazziDebug`, look at the
  phone-light image of each preview you changed, and commit the new images. Diffs from a failing
  run are in `build/outputs/roborazzi/`.
- **Accessibility checks:** the same tests run Google's Accessibility Test Framework on every
  preview (`core:testing`, `AccessibilityPreviewTester`): touch targets, labels, contrast, duplicate
  descriptions. A finding fails the build; each lands in `<module>/build/reports/accessibility/`,
  and `scripts/accessibility-report.sh` lists them all in `build/reports/accessibility.md`. Fix it:
  name repeated buttons after their item ("Play <episode>"), hide a caption that repeats a button,
  keep faded text at 4.5:1. Only what can't be fixed goes in `<module>/accessibility-exceptions.txt`,
  with its reason (Calendar's event grid is the one so far).
- **Release signing** comes only from environment variables: `TESSERA_KEYSTORE_FILE`,
  `TESSERA_KEYSTORE_PASSWORD`, `TESSERA_KEY_ALIAS`, `TESSERA_KEY_PASSWORD`. Without them,
  release APKs are unsigned, which is what F-Droid wants. Never commit a keystore.
- **Releases:** push a tag `<app>-v<versionName>` (for example `calculator-v1.0.0`) and
  `.github/workflows/release.yml` builds, signs and publishes that app. Add
  `apps/<app>/fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` first (F-Droid's
  "What's new"), and push one tag per push. Releases must be reproducible (docs/fdroid.md); the
  workflow's second job checks it.
- **When to tag** (docs/decisions.md, 2026-12-21): a change you can see or use in the app is tagged
  right after its PR merges, so the maintainer can try it on their phone as soon as Obtainium picks
  it up. A change you can't see (refactors, tests, dependency and build updates, internal fixes) is
  bumped but left untagged: while a version is untagged, later bumps add to its changelog instead
  of making a new version, and it ships with the app's next visible change. `scripts/release.sh
  pending` lists what's waiting.

## Design rules

- Wrap every screen in `TesseraTheme`. Use Material 3 / Expressive components and
  `MaterialTheme` tokens (colorScheme, typography, shapes, motionScheme).
- Don't hard-code colors in UI code. The exceptions are launcher icon backgrounds, Notes' note
  colours (tinted onto the theme), Wallet's card colours (an issuer's own, with black or white
  text; docs/decisions.md) and Gallery's markup ink (part of the saved picture); the monochrome
  layer covers themed icons.
- Don't build a custom widget that duplicates a Material component.
- **Page changes** go through `TesseraPageTransition` (`core:design`), never a bare `AnimatedContent`
  or an `if` that swaps screens: deeper and back slide, tabs fade through, and its `onBack`
  previews the back gesture (docs/decisions.md, 2026-12-21). Give it each page's depth, and show a
  snapshot of the state, so a page sliding away still shows itself.
- Required in every app: dynamic color, dark mode, edge-to-edge (`enableEdgeToEdge()` with
  insets handled by Scaffold or `WindowInsets`), predictive back (don't intercept back without
  `PredictiveBackHandler`/`BackHandler`), and adaptive layouts for compact, medium and expanded
  widths. API 37 ignores orientation and resizability locks on large screens, so never rely on
  them.
- All user-facing strings go in `strings.xml`. Provide content descriptions for icons and
  check TalkBack order, touch target size (48dp) and font scaling up to 200%.
  - **Search:** use `TesseraSearchBar`, never a plain text field. A screen whose job includes
    search (a list, a search screen) uses `TesseraSearchTopBar` as its top bar: no title, back
    outside the bar when there is somewhere to go back to, settings or a menu inside it.
  - **A choice of a few short options** side by side: `ConnectedChoice`, never segmented buttons (docs/decisions.md, 2026-12-31).
  - **Text fields:** use `TesseraTextField` (or `TesseraPasswordField`), never Material's
    `OutlinedTextField` directly: its 4 dp corners look dated next to Expressive shapes. Prefer
    editing in place (Clock's labels) over a dialog with a single field.
  - Never put `clearAndSetSemantics` on a container that holds buttons: it hides them from TalkBack.
    Give an icon button its label (the icon's `contentDescription`) and hide a duplicate caption instead.
- Keep data files through `DataFile` (`core:settings`), never `writeText` or your own temporary file: it
  replaces them whole and sets unreadable ones aside (docs/decisions.md, 2026-12-22).
- Glance calls `provideGlance` on the main thread: read files, preferences and providers inside
  `withContext(Dispatchers.IO)`. Debug builds log main-thread disk and network use (StrictMode).
- `TesseraTheme(dynamicColor = false)` gives deterministic colors for previews and screenshot
  tests.
- **Every app has:**
  - **Theme:** start each activity with `setTesseraContent { }` from `core:settings`, never
    `setContent { TesseraTheme { } }`. It applies the user's theme and theme sync. A screen
    shown before unlock may use `TesseraAppTheme { }`.
  - **Settings:** a `SettingsActivity : TesseraSettingsActivity()` that lists the app's own
    settings as `categories()` (each a short page, before the shared Appearance, Backup and
    About), with import/export in its own formats in `importExport`. Name categories the same
    way across apps (Sync, Downloads, Notifications, Units…) and use `ChoiceSetting` for a
    choice of more than three options. Put the rows of a page in a `SettingsGroup`, anything else in a
    `SettingsTile` and explanations in a `SettingsNote` (docs/decisions.md, 2026-12-31). Declare it with
    an `APPLICATION_PREFERENCES` intent
    filter and link to it from the app's main screen.
  - **Widget settings:** a widget with settings of its own uses `WidgetSettingsScreen` from
    `core:settings` (live preview, groups, Save; docs/decisions.md, 2026-12-31).
  - **Launcher icon:** `MainActivity` has no LAUNCHER filter. Launching goes through the
    `.LauncherDefault`, `.LauncherLight` and `.LauncherDark` activity-aliases (copy them from an
    existing manifest). Generate the icons with `scripts/launcher-icons.sh <app> <RRGGBB>`.

## Privacy and F-Droid rules

- No ads, trackers, analytics, crash reporters that phone home, proprietary libraries, Google
  Play Services or Firebase. Every dependency must be open source and buildable by F-Droid.
- Keep `dependenciesInfo { includeInApk = false; includeInBundle = false }` in every app.
- Request minimal permissions. Prefer SAF and the photo picker (the exception is Files, which uses all-files
  access by design; see docs/decisions.md). Any broad permission (all-files
  access, exact alarms, contacts and so on) must be justified in the app's spec.
- No network access unless the app's spec justifies it.

## Workflow

- **What needs the maintainer's yes** (docs/decisions.md, 2026-12-30). When they ask for a change, commit,
  push and open the PR without asking. Then ask once, for merging and (if the change is visible)
  releasing together. Ask before building, too, for:
  - a new feature or app: outline its screens and behaviour in a few lines first;
  - text that is part of an app's content, such as Journal's questions: show the wording first.
    Ordinary labels and error messages don't need it.
- One branch and one PR per change, with small, focused commits. A fix unrelated to the change
  (another app's flaky test, say) gets its own PR, so it shows up in history and changelogs. Open one
  unasked for a small, clear fix; tell the maintainer about anything larger and leave it.
- Several sessions share the main checkout: work in a worktree
  (`git worktree add ../tessera-<branch> -b <branch> origin/main`) and remove it once the PR is
  merged (`git worktree remove --force ../tessera-<branch>`: it holds the whisper.cpp submodule).
  GitHub deletes the merged branch itself.
- CI is the check for a PR: never merge until it passes. It runs `scripts/check-changed.sh`, which is
  `assembleDebug`, `check` and `compileReleaseKotlin` for the apps and modules the branch changes
  (and the apps using a changed `core:*`), or everything when the build setup, `core:design`,
  `core:settings` or `core:testing` changed. Don't run it locally as well (docs/decisions.md,
  2026-12-30). CI runs the full check on main after each merge.
- Write `docs/<app>.md` (features, screens, edge cases, accessibility, permissions) before
  writing app code.
- Fossify is a checklist of behaviour users expect. Use it for ideas only: never copy its code
  or resources.
- Try a change you can see or use on the emulator before its PR; unit and screenshot tests are enough
  for the rest. State plainly what wasn't verified on a device.
- Never add `Co-Authored-By` trailers for Claude to commits.

## Working efficiently

Cost is (number of calls) × (conversation size). Keep both small.

- **One task at a time.** Finish a feature, a release round or a bug fix, then stop: don't start more
  work yourself. If the maintainer asks for something else in the same session, just do it. A new
  session starts from this file, docs/roadmap.md, the app's spec and memory.
- **Batch.** Put independent commands in one call (chain with `&&`); don't spend a call on a single
  tap, `ls` or `grep` that could ride along with the next step.
- **Releases:** `scripts/release.sh bump <app> "<what's new>" [minor]` in the PR (rebase on main
  first, so it sees what's already pending); `scripts/wait-ci.sh pr <n>` before merging (it exits 0
  only on a pass: never merge on a timeout or an API error). For a visible change, then
  `scripts/release.sh tag <app>` on main (with no apps it tags everything pending, 20 s apart) and
  `scripts/wait-ci.sh run <id>` for the release run.
- **Emulator:** drive it with `scripts/emu.sh`, several steps per call
  (`start … wait 2 tap 540 1200 key BACK shot name`); `shot` saves a 540 px wide screenshot. Use
  `dump` (the screen's text) instead of a screenshot when only text matters. Test the new behaviour
  once, end to end; don't re-test what the unit and screenshot tests already cover.
- **Screenshot goldens:** after a UI change, look at the phone-light image of the previews you
  changed, not every variant.
- **Reading code:** `grep -n` first, then `sed -n` the lines you need; don't read whole large files,
  and don't re-read a file you've just edited.
- **Edits:** use the Edit tool for multi-line changes; scripted perl/sed edits only for simple,
  single-line substitutions (they fail silently on a quote or newline mismatch).
- **Gradle:** `-q` and filter the output (`grep -E "^e:|FAIL|BUILD"`). Run one module's tasks while
  iterating, and leave `scripts/check-changed.sh` and the full `check` to CI.

## Local tooling (NixOS)

`nix develop` provides JDK 21 and the Android SDK. It also overrides aapt2 through
`GRADLE_OPTS`, because the Maven aapt2 can't run on NixOS. `nix develop .#emulator` adds the
emulator and an API 37 AOSP (no Google APIs) x86_64 image; `nix develop .#emulator-minsdk` adds an
API 31 (Android 12, our minSdk) image for testing older code paths. AVDs and the debug keystore live
in the main checkout's `.android` (gitignored), which every worktree shares, so a worktree's debug
build installs over the emulator's apps. It also provides ccache: Recorder's debug C++ (whisper.cpp)
compiles through it, with one cache shared by every worktree, so only the first build anywhere takes
10+ minutes. Release builds never use it.

## Apps

The 20 apps are listed in `settings.gradle.kts`; docs/roadmap.md has the order they were built in
and what's next. Phone and Messages need a real device for testing. Out of scope: Keyboard, Launcher
and Camera (dropped 2026-11-19, see docs/decisions.md), Maps, cloud Photos and Gmail-style services
(no offline equivalent).
