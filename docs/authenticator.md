# Authenticator: spec

Package `io.github.michaelmassoni.tessera.authenticator`. Status: v0.1 (2026-11-29).

## Goals

Replaces Google Authenticator: the one-time codes that two-step verification asks for, from a QR
code or a typed key, with no account, no cloud and no network permission. Adding an account is a
camera scan by default; a screenshot of a QR code, a key typed in, an `otpauth://` link and
imports from the common authenticators also work.

Out of scope for v0.1: push approvals (Microsoft's, Duo's: they need the vendor's servers), passkeys,
a widget or Wear app (a code on the home screen defeats the point of a lock), icons per issuer
(they'd need a bundled icon pack), groups and manual ordering, password-protected exports.

## Codes

- **TOTP** (RFC 6238) and **HOTP** (RFC 4226): SHA-1, SHA-256 or SHA-512; 6, 7 or 8 digits; any
  period (30 s default). **Steam** codes too (5 characters from Steam's alphabet, 30 s), since
  Aegis and 2FAS exports carry them.
- Keys are Base32 (RFC 4648), read leniently: case, spaces, dashes and missing padding don't matter.
- TOTP codes change on their own; a ring beside each shows the time left, and the code turns the
  error colour for its last 5 seconds. HOTP codes show the code for the current counter; the next one
  comes from the refresh button, which advances the counter (saved first, so a crash can't reuse
  a counter).
- Codes are grouped for reading: "123 456", "1234 5678".
- Time comes from the phone's clock. A phone whose clock is wrong gets wrong codes; the spec
  doesn't try to correct it (that would need the network).

## Adding accounts

The add button opens a menu (Expressive FAB menu):

- **Scan QR code** (default, first): a full-screen camera view (CameraX's Compose viewfinder) that
  reads QR codes as they come into view (ZXing). Camera permission is asked there, the first time;
  refused, the screen says so with buttons to open the app's settings, choose a screenshot or enter
  a key instead. The torch toggles for dark rooms.
- **Choose screenshot**: the photo picker (no storage permission); every QR code in the picture is
  read (a screenshot of a Google Authenticator export may hold one, several are fine).
- **Enter key**: issuer, account name and key, with Advanced (type, algorithm, digits, period or
  counter). The key is checked as it's typed ("Not a valid key").
- **`otpauth://` links** opened from a browser or another app, and images shared to the app.

What a QR code can be:

- `otpauth://totp/…` / `otpauth://hotp/…` (Google's Key URI format): added at once, with a snackbar
  naming it. One already in the list (same key, issuer and account) isn't added twice.
- `otpauth-migration://offline?data=…` (Google Authenticator's **Transfer accounts**): every account
  in it is added. A transfer of many accounts spans several QR codes; the scanner keeps going and
  says "2 of 3 scanned" until it has them all.
- `phonefactor://…` (**Microsoft work or school accounts**): this isn't a code at all but a one-time
  activation for Microsoft Authenticator's push sign-ins, with no key in it, so no other app can use
  it (Microsoft publishes no format, and it needs Microsoft's servers). The app says so and how to
  get a usable one: on Microsoft's setup page, choose **I want to use a different authenticator
  app** (or **Can't scan the image?**). That works when the organisation allows other authenticator
  apps; personal Microsoft accounts always offer it.
- Anything else: "This QR code isn't for an authenticator".

## Imports and exports

Settings → Backup & import → **Import accounts** reads a file and works out what it is:

| From | File |
| --- | --- |
| Aegis | the JSON export, plain or encrypted (asks for the password; scrypt and AES-GCM) |
| 2FAS | the `.2fas` backup, plain or encrypted (asks for the password; PBKDF2 and AES-GCM) |
| andOTP | the plain JSON backup (andOTP's encrypted backups aren't read: export a plain one) |
| FreeOTP+ | the JSON export |
| Bitwarden, Bitwarden Authenticator | the JSON or CSV export (unencrypted): each item's TOTP |
| Proton Authenticator, Ente Auth and others | any text or JSON file holding `otpauth://` links |
| Google Authenticator | not a file: scan its Transfer accounts QR codes |

**Microsoft Authenticator can't be imported.** Microsoft doesn't export keys, by design: its
backup restores only into Microsoft Authenticator. Each account has to be set up again (Microsoft
accounts as above; for other sites, their "set up an authenticator app" page).

Afterwards: "Imported 12 accounts (3 were already here)". A file with nothing usable says so.

**Export accounts** writes a text file of `otpauth://` links, one per account (after a warning that
it holds every key unencrypted). Aegis, 2FAS, Bitwarden, Proton and Ente read it. One account can
also be shown as a QR code (**Show QR code**) to scan into another phone.

## Screens

- **Accounts (home):** `TesseraSearchTopBar` (search by issuer or account; settings inside it), then
  the accounts sorted by issuer then account name: issuer (title), account (below), the code
  (large, monospaced digits) and its ring. Tap copies the code (marked sensitive, so Android 13+
  keeps it out of the clipboard preview); long-press opens the account's actions: **Edit**, **Show
  QR code**, **Delete** (asks first, warning that the site may lock the person out). Wide windows
  show the accounts in columns. Empty state: "Add an account to see its codes" with the add menu.
- **Scan:** the viewfinder with a square guide, a hint ("Point at the QR code"), torch, and the
  transfer's progress when there's one. Back leaves.
- **Enter key / Edit:** the form above. Edit changes issuer and account name only (the key and its
  settings are what the site agreed to; changing them breaks the codes).
- **Lock:** when the lock is on, the app opens on a screen with the app's icon and **Unlock**, which
  raises Android's prompt (fingerprint, face or the screen lock).
- **Settings:** **Security** (Lock with fingerprint or screen lock, off by default and only offered
  when the phone has a screen lock; Lock after: immediately, 1 minute, 5 minutes; Allow
  screenshots, off), **Backup & import** (import, export, the shared backups).

## Storage and security

- The accounts are one JSON file sealed with AES-GCM under a key in the Android Keystore
  (`no_backup/vault.bin`), never written in the clear. Writes go to a temporary file then replace the
  old one, so a crash can't leave half a vault.
- **Screenshots and the recents thumbnail are blocked** (`FLAG_SECURE`) unless Allow screenshots is
  on.
- Android's own cloud backup and device transfer are off for this app (`data_extraction_rules`):
  Google's backup would put the keys in Google's cloud.
- **Tessera backups:** the Keystore key never leaves the phone, so a copy of the sealed file would
  be useless on a new phone. The app instead hands `core:settings` a portable copy of the accounts
  for the backup (`PortableBackup`), and seals it again on restore. A backup of Authenticator therefore holds every
  key unencrypted, and Settings says so beside Back up: keep the file somewhere private.
- No `INTERNET` permission. Permissions: `CAMERA` (asked when scanning), `USE_BIOMETRIC` (the lock).

## Edge cases

- A QR code with an unknown algorithm, digits outside 6–8 or a period of 0 is refused with a
  message, not stored.
- Labels: `Issuer:account`, `issuer=` overriding a label's issuer, URL-encoded names, an account
  with no issuer (shown by its account name).
- HOTP counters from imports are kept as given, except FreeOTP+'s: it stores the counter of the
  code it last showed, so it gets 1 added (as Aegis does) to show the next, unused code.
- Google Authenticator transfers name accounts `Issuer:account`; the issuer prefix is dropped
  from the account name when it repeats the issuer.
- An encrypted Aegis vault whose only slot is biometric (no password slot) can't be opened: the
  message asks for a password-protected or plain export.
- Lock (shared with Journal: `AppLock` in `core:settings`): it goes by when the app was left, also when Android
  ended the app meanwhile. The photo picker or settings opened from the app don't lock it for 5 minutes. The
  prompt cancelled leaves the lock screen up; removing the phone's screen lock turns the
  lock off (Android would refuse the prompt).

## Accessibility

Each account is one TalkBack item: "GitHub, me@example.com, code 123 456, 12 seconds left";
double-tap copies. The ring is decorative to TalkBack. Codes are read digit by digit. Touch targets
48 dp; layouts reflow at 200% font size (the code wraps below the names on narrow screens).

## Tests

Unit tests: Base32, TOTP/HOTP against the RFC 6238 and 4226 vectors, Steam codes, `otpauth://`
parsing and formatting, the migration protobuf, each import format (plain and encrypted, from
sample files made with the real apps' formats), scrypt against RFC 7914's vectors, search and order.
Screenshot tests for each screen.
