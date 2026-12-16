# Phone: spec

Package `io.github.michaelmassoni.tessera.phone`. Status: v0.10, in daily use on the maintainer's phone with no call problems (2026-11-27);
no longer experimental.

## Goals

A dialler with favourites, recents, contacts and a keypad. Once you make it the default phone
app, it also shows its own in-call screen. Until then, calls go through the existing phone app,
so trying Tessera Phone can't break calling.

## Two levels

1. **Not the default (safe):**
   - Browse recents, favourites and contacts, and use the keypad.
   - Calls are placed with `ACTION_CALL`, so the system's current phone app shows the call.
2. **Default phone app (`RoleManager.ROLE_DIALER`, opt-in from a banner):**
   - The `InCallService` shows Tessera's in-call screen for incoming and outgoing calls,
     including a full-screen incoming call over the lock screen.
   - Android always shows emergency calls in a system-approved UI. If the in-call service fails,
     Telecom falls back to the system dialler.

## Permissions

| Permission | Why |
|------------|-----|
| `CALL_PHONE` | Place calls directly from the app |
| `READ_CALL_LOG` | Recents |
| `WRITE_CALL_LOG` | Delete from call history (asked on first use if not the default phone app) |
| `READ_CONTACTS` | Names, favourites and the contact list |
| `POST_NOTIFICATIONS` | Incoming-call and ongoing-call notifications (when default) |
| `WAKE_LOCK` | Turning the screen off near the ear during calls |

When it's the default phone app, the role grants the in-call binding. `USE_FULL_SCREEN_INTENT`
covers the incoming-call screen.

## Tabs

- **Favourites:** starred contacts in a grid of avatars. Tap to call the primary number.
- **Recents:**
  - The call log, newest first, grouped by day.
  - Each row has an icon for incoming, outgoing, missed or rejected, the name (or number), and
    the time.
  - Answered calls show how long they lasted after the time ("6:15 PM · 3 min, 20 sec", from
    `CallLog.Calls.DURATION`, formatted with `MeasureFormat` in the phone's language).
  - The call log and contact numbers are read in parallel on every resume.
  - Tap to call back. Long-press for a sheet of options: View contact (a saved number) or Create
    new contact and Add to a contact (an unsaved one, through the contacts app's insert and
    insert-or-edit intents), Send message (`smsto:`), Copy number, and Edit number before call
    (opens the keypad with it), Call history, Block number (or Unblock), and Delete from call
    history.
  - **Call history:** every call with that number (matched with `areSamePhoneNumber`), newest
    first, with type, date and time, and duration, under a header with the contact's avatar,
    name and number and Call, Message and Contact (or Add contact) buttons. Back returns to
    Recents.
  - **Block:** only offered as the default phone app (`BlockedNumberContract`
    `canCurrentUserBlockNumbers`). A dialog confirms it; blocking also stops texts, since the
    list is the system's. The sheet offers Unblock for a blocked number.
  - **Delete:** removes every call in the row's group. Needs `WRITE_CALL_LOG`, which the
    default phone app holds; otherwise it's asked for on first use.
- **Contacts:** laid out like the Contacts app. A search bar (settings button, or clear while
  typing) and every contact with a phone number under sticky letter headers, with their photo
  or coloured initials (the shared `Avatar` in `core:design`). Search matches the start of any
  word of the name, or digits in a number. Tap to call, or choose a number if there are
  several; long-press opens the contact. A Create contact button opens the contacts app's
  editor.
- **Keypad:**
  - The number field formats as you type (`PhoneNumberUtils`) and backspace works.
  - Long-press 0 for +.
  - The call button is filled.
  - Up to 3 contacts are suggested above the keypad: their number contains the digits typed, or
    their name matches them on the letters (T9: 2-6-6 finds "Ann", at the start of any word,
    accents folded).

## In-call screen (default phone app only)

- **Shows:** caller name and photo (contacts lookup) or the number, the call state (calling,
  ringing, on hold, ended) and a timer.
- **Incoming:** Answer and Decline buttons. The notification uses `CallStyle` with a
  full-screen intent: over the lock screen (or with the screen off) it wakes the phone into the
  in-call screen; while the phone is in use it's a heads-up with Decline and Answer.
- **Ringing is Telecom's:** the service doesn't declare `IN_CALL_SERVICE_RINGING`, so the system
  plays the ringtone (per-contact ringtones too) and vibrates exactly as the phone's settings say:
  ring and vibrate modes, "Vibrate for calls", Do Not Disturb, and the volume key to silence.
  Declaring it (before 0.2.3) made Telecom skip both, and Phone played neither. The call
  notifications use silent channels (`incoming_calls`, `ongoing_calls`) so nothing dings over
  the ringtone. The caller is the notification's person with a `tel:` URI, so Do Not Disturb lets
  starred contacts' full-screen call through.
- **Active:**
  - Mute (`InCallService.setMuted`).
  - Audio: with only the earpiece and speaker, a Speaker toggle. With a wired headset or
    Bluetooth connected, an Audio button that shows the current route and lists them all
    (`CallEndpoint` on Android 14+, with device names; `CallAudioState` before, where Bluetooth
    devices are just "Bluetooth" because names need a permission Phone doesn't ask for).
  - Hold.
  - Keypad, which sends DTMF.
  - End.
- **Screen off at the ear:** while a call is live and its audio is on the earpiece, a
  `PROXIMITY_SCREEN_OFF_WAKE_LOCK` turns the screen off when the phone is near the face. It's
  released with `RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY` when the call ends or audio moves to the
  speaker, a headset or Bluetooth.
- **Ongoing call notification:** with Hang up. Tapping it returns to the call.
- **Second calls (call waiting, 0.7):** a second incoming call during a call takes over the
  screen with a strip for the call you're on, and Decline, **End & answer** (ends the call
  you're on, then answers once the line is free) and **Hold & answer** (Telecom holds the first).
  With two calls, the screen is about the one you're talking on (active, then dialling, then
  the newest on hold; `CallFocus`, unit tested) and an "On hold" strip has **Swap** (resumes the
  held call; Telecom holds the other). When the call you're on ends, the held one shows on its
  own, still on hold, until you resume it. Calls inside a conference are left out (the
  conference stands for them); merging calls is out of scope. The emulator's modem can't hold
  or take a second call, so this needs testing on a real phone.
- **Short windows** (landscape, under 600dp tall): no picture, so the buttons and labels fit.

## Caller ID and spam (0.5)

- **Where unknown numbers are from**, worked out on the phone with libphonenumber's offline data
  (Google's open-source library, Apache 2.0, about 2 MB): nothing is looked up online.
  - A landline shows its area ("Melbourne"); a number from another country, its city and
    country ("London, United Kingdom"), or just the country. A mobile or service number from
    this country shows nothing (they aren't tied to a place), nor does an area the data only
    knows as the country itself.
  - Shown under unknown numbers in Recents ("Melbourne · 4:15 PM · 42 sec"), in call history,
    on the in-call screen and on the call notification (CallStyle's verification line).
  - The phone's country comes from the network (`TelephonyManager.networkCountryIso`), else the
    locale.
- **Suspected spam:** "Report as spam" (or "Not spam") in an unknown number's long-press sheet.
  Reports stay on this phone (shared preferences, so they're in Tessera backups) and are
  compared in E.164, however the number is written. A reported number is only labelled, as the
  maintainer chose: "Suspected spam" in red in Recents and call history, a chip on the in-call
  screen, and on the call notification. It still rings; Block is separate.
- **No community spam list yet:** none met the bar of popular, trusted and usable. Yet Another
  Call Blocker is open source but its database comes from a proprietary app's service (F-Droid
  flags it as non-free) and hasn't been updated since 2021, and there's no downloadable
  Australian list (2026-11-22). The labels work the same for whatever list is added later.

## Recents search, quick replies, dual SIM (0.9)

- **Recents search:** a search field and a "Missed" chip at the top of Recents. A name matches
  ignoring case and accents, a number by its digits (two or more); Missed keeps missed and
  declined calls. Days left empty disappear. `RecentsFilter` (unit tested).
- **Reply with message:** under Answer and Decline on an incoming call (not a waiting second
  call, nor a hidden number). Four ready replies or "Write your own…"; the call is declined and
  Telecom has the default SMS app send the text (`Call.reject(true, text)`).
- **Dual SIM:** a phone with two SIMs set to "Ask every time" holds an outgoing call until the
  dialer picks one. The call screen then shows "Call with" and a button per SIM, named by its
  carrier label (or SIM 1, SIM 2); the end button cancels. With a default SIM set, Telecom picks
  and nothing is shown. Not tested on a dual-SIM device yet.

## Engine (pure Kotlin, unit tested)

- `Dialpad`: key-to-letter map and appending or deleting digits; the long-press 0 gives +.
- `CallLogGrouping`: day sections, and collapses consecutive calls from the same number into one
  row with a count ("(3)").
- `NumberMatch`: matches typed digits against contact numbers by digits only.
- `AudioInfo` and `Proximity`: when the audio button is a toggle or a list, the toggle's target,
  and when the screen should turn off near the ear.

## Out of scope for v0.1

- Voicemail (a long press on 1 came in 1.0; visual voicemail not yet).
- Conference calls.
- Call recording.
- Spam and caller ID (0.5), call screening (1.0).
- Blocked numbers UI (the system's is linked from settings).
- RTT.
- Video calls.

## First run

See [setup.md](setup.md) for what phone asks for the first time it opens.

## Copy and paste on the keypad (0.10)

Long-press the number on the keypad: **Copy** (once something is typed) and **Paste**. Paste keeps
only what can be dialled (digits, * and #, and a + at the start), so "Ph: (03) 9876-5432" pastes as
0398765432, added after what is already typed. `Dialpad.paste` (unit tested).

## Swipe to answer (0.11)

An incoming call is answered by swiping the call button up and declined by swiping it down, so a
stray touch can't pick up. The button follows the finger and turns the answer or decline colour; let
go before 120 dp and it springs back, and a tap only shows a hint. TalkBack gets Answer and Decline
as actions on the button. A second call while you're on one keeps the buttons (Decline, End & answer,
Hold & answer), where the choice matters. Reply with message stays below.

## App shortcut (0.11.1)

Long-press the icon for **Keypad**: Phone opens on the keypad, empty (an `ACTION_DIAL` without a
number, which Phone already handles).

## Voicemail and call screening (1.0)

Asked for by the maintainer on 2026-12-16. Visual voicemail waits until we know whether their carrier
offers OMTP voicemail; Google-style Call Screen, Hold for Me and call recording can't be built
(Android gives call audio only to system apps; docs/roadmap.md).

### Voicemail

- **Long press 1** on an empty keypad calls voicemail (`voicemail:` through Telecom, which dials the
  SIM's voicemail number). With digits typed, it types 1 as before. The 1 key shows a small
  voicemail icon, and TalkBack offers "Call voicemail" as its long-press action.
- Not on the in-call keypad (there, a long press types the digit).

### Call screening

Works while Tessera Phone is the default phone app: Telecom asks the default dialer's
`CallScreeningService` about each incoming call before it rings. Off until turned on.

- **Settings > Call screening:** a choice of **Ring**, **Silence** or **Decline** for each of:
  - **Numbers not in your contacts**
  - **Hidden numbers** (private or withheld)
  - **Numbers you reported as spam** (0.5's reports; Ring keeps the label-only behaviour)
  - and a switch, **Let repeat callers through** (on): a second call from the same number within
    15 minutes rings, in case it's urgent. It doesn't apply to hidden numbers or reported spam.
- A number in your contacts always rings. Blocked numbers stay with Android's block list, which
  Telecom checks before screening.
- **Silence:** the call doesn't ring or vibrate and doesn't take over the screen; its notification
  stays, so it can still be answered, and an unanswered one ends as a missed call.
- **Decline:** the call is rejected (most carriers send it to voicemail) and logged as blocked, as Android logs every screened-out call.
  A quiet notification says so: "Declined a call from 0412 345 678 · Not in your contacts", with
  **Call back** (opens the keypad with the number).
- When Tessera Phone isn't the default, the page says screening needs it.
- Decisions are made in `Screening` (unit tested): contacts first, then hidden, then reported
  spam, then unknown, then the repeat-caller exception. The service answers Telecom within its
  five-second limit, with lookups off the main thread.

### Permissions

None added: screening uses the default dialer's role, contacts and the call log already granted.
