# Messages: spec

Package `io.github.michaelmassoni.tessera.messages`. Status: v0.2, a full default SMS app.
**MMS and receiving need testing on a real phone with a SIM;** the emulator can only receive
SMS.

## Goals

A clean SMS and MMS app over the system message database. It works in two modes:

1. **Default SMS app** (chosen from a banner, through `RoleManager.ROLE_SMS`):
   - Receives SMS and MMS.
   - Notifies.
   - Records everything it sends and receives.
   - Can delete messages, mark them read and block numbers.
2. **Not the default:**
   - Reads every conversation and sends SMS and MMS; Android records those.
   - Android hides SMS sent by a non-default app from that app, so a private sent log fills in.
   - Actions that change the database explain that they need the default SMS app, with a
     button to make it the default.

## Permissions

| Permission | Why |
|------------|-----|
| `READ_SMS`, `SEND_SMS` | Show and send messages |
| `RECEIVE_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH` | Receive as the default SMS app |
| `READ_CONTACTS` | Names instead of numbers; contact suggestions |
| `POST_NOTIFICATIONS` | New-message and "Message not sent" notifications |
| `SCHEDULE_EXACT_ALARM` | Scheduled messages go out on time. Optional: without it they may be a few minutes late, and the schedule sheet says so with a link to allow it |
| `RECEIVE_BOOT_COMPLETED` | Set scheduled messages' alarms again after a reboot |
| `READ_PHONE_STATE`, `READ_PHONE_NUMBERS` | Leave your own number out of group conversations. Only used if the SMS role grants them; never asked for. |

## Receiving (default SMS app)

- **SMS (`SMS_DELIVER`):**
  - The parts are joined and written to the inbox with their thread.
  - A conversation that was archived comes back to the list.
  - A notification is posted.
- **MMS (`WAP_PUSH_DELIVER`):**
  1. The m-notification-ind is decoded and recorded straight away, so the message shows even if
     the download fails. It shows as "Picture message not downloaded yet", with a Download
     button.
  2. `SmsManager.downloadMultimediaMessage` fetches the m-retrieve-conf. The message is
     decoded and stored with its addresses and parts, in a group thread when it has several
     recipients.
  3. The MMSC is acknowledged with an m-acknowledge-ind or m-notifyresp-ind.
- **Notifications:**
  - One per conversation, using `MessagingStyle` with the unread messages and sender names.
  - Published as a long-lived conversation shortcut, so they appear in Android's Conversations
    section.
  - Actions: Reply (inline) and Mark as read.
  - After a reply, the notification is updated silently with the reply. Android doesn't let an
    app cancel a notification that was just replied to.
  - Nothing is posted while that conversation is open.
  - The `incoming_messages` channel plays the default sound and vibrates (a channel doesn't
    vibrate unless it asks to; the old `messages` channel didn't, and is deleted). Silent and
    vibrate modes apply as usual.
  - Senders are the notification's people, with a `tel:` URI, so Do Not Disturb lets messages
    from starred contacts through.
- **Respond via message:** `HeadlessSmsSendService` sends the Phone app's "Can't talk now" replies.

## Features

- **Conversations:**
  - Every thread, with pinned ones first. Each row shows the name or number (a group icon for
    groups), a snippet, a relative time, and an unread dot or pin.
  - Search (the icon in the top bar, which turns into a search field) covers names, numbers and
    the latest message.
  - **Selection** (long-press):
    - Pin and unpin.
    - Archive and unarchive. Archived conversations are in their own view from the top bar.
    - Mark as read.
    - Block (one-to-one conversations), after confirmation.
    - Delete, after confirmation.
  - Pin and archive are kept by the app, because the system database has no field for them.
  - Names come from one query over every contact number, matched by the last 8 digits
    (`Addresses.names`), and are read again when Contacts change. Numbers with no contact show a
    person icon.
  - Database changes are gathered into one reload 300 ms after the last (an incoming message
    notifies several URIs), and only while the app is visible: returning to it reloads (0.3.4).
- **Conversation:**
  - Bubbles, day separators and a time under each run of messages.
  - In groups, the sender's name above each run.
  - A received MMS's sender takes one provider query (there's no bulk address URI), so senders
    are remembered by message id for the process: reopening a busy group chat queries only new
    messages (0.3.4).
  - Pictures show inline (Coil). Tapping one opens it in another app through a private copy.
    Video and audio show as chips that open the same way.
  - Failed messages say "Not sent · Tap to try again" (see Failed messages).
  - A sent message shows at once (as sending), fades in, and the list scrolls to it. The stored
    copy takes over the same list item when it arrives, so it doesn't flicker. Incoming messages
    scroll into view only if you're already at the bottom.
  - Opening shows the newest 100 messages first, then loads the rest above them. MMS parts are
    read in batches (one query per 200 messages, not one per message). A loading indicator shows
    until the first messages are in.  - **Selection** (long-press a message):
    - Copy, share and forward the text.
    - Details (type, from or to, time) for a single message.
    - Delete, after confirmation.
- **Compose:**
  - Text, plus up to five pictures from the photo picker.
  - A single recipient with text only sends an SMS, split into parts when long, with a segment
    counter.
  - Pictures or several recipients send one MMS. Pictures are re-encoded as JPEG to fit the
    carrier's size limit (`MMS_CONFIG_MAX_MESSAGE_SIZE`, 300 KB if unknown).
  - **Scheduled send:** long-press Send. Quick choices are later today at 6 PM and tonight at 9 PM
    (while at least 30 minutes away) and tomorrow at 8 AM, or any future date and time. Scheduled
    messages show above the composer with Send now and Cancel.
    - Stored by the app (the system database has no scheduled state). Pictures are copied into
      app storage, because photo picker access doesn't outlive the app.
    - An alarm sends them: exact when allowed, otherwise `setAndAllowWhileIdle`. Alarms are set again
      on boot, app update, a change to exact-alarm access, and app start, and anything overdue is
      sent then.
- **New message:**
  - The To field takes names or numbers, with a normal keyboard by default and a button to
    switch to the dialpad.
  - Numbers are laid out for the phone's country as you type ("0412 345 678", "+61 412 345
    678"), using the platform's libphonenumber (`PhoneNumberUtils`). The field keeps bare digits.
  - A number that isn't valid for the country gets "Check this number". It doesn't block sending,
    and short codes (6 digits or fewer) are never flagged.
  - Contact suggestions. Tap one to message them.
  - Long-press a contact, or type a comma, to add more people for a group conversation.
- **Other apps:**
  - `SENDTO` and `VIEW` for `sms:`, `smsto:`, `mms:` and `mmsto:` open the conversation with any
    text pre-filled.
  - `SEND` of text or pictures opens the new-message screen with them attached.

## Engine (pure Kotlin, unit tested)

- `SmsLength`: GSM 7-bit or UCS-2 detection, segment sizes and the counter.
- `Addresses`: normalising numbers for matching.
- `Recipients`: name or number, digits to send, when to check validity, and cursor mapping for
  the formatted display.
- `ScheduleTimes`: the quick schedule choices, and checking a picked time is ahead.
- `Grouping`: day separators, and runs of messages (same side and sender, within 3 minutes).
- `Pdu`: MMS PDUs (OMA-MMS-ENC with WSP encodings):
  - Decodes m-notification-ind and m-retrieve-conf, including multipart bodies, charsets and
    encoded strings.
  - Encodes m-send-req (multipart/related with a generated SMIL layout), m-notifyresp-ind and
    m-acknowledge-ind.

## Search and contact photos (0.7)

- **Search** (the list's search) also finds messages anywhere in a conversation, not just the
  latest: SMS bodies and MMS text containing the words (two characters or more, 250 ms after
  typing stops). A match shows that message as the row's text.
- **Contact photos** in the list for one-to-one conversations, read with the names in one
  Contacts query (thumbnail URIs); groups keep the group icon, unknown numbers the person icon.

## Out of scope

- RCS.
- Spam detection.

## First run

See [setup.md](setup.md) for what messages asks for the first time it opens.

## Android Auto (0.5)

Messages declares itself to Android Auto as a messaging app (`automotive_app_desc.xml`,
`<uses name="notification"/>`). Auto works from the notifications, which already had what it
needs: MessagingStyle with each sender, a Reply action with a RemoteInput
(`SEMANTIC_ACTION_REPLY`, mutable, opens nothing) and Mark as read
(`SEMANTIC_ACTION_MARK_AS_READ`, opens nothing). New texts are read aloud and answered by voice.
Both actions now have icons, which the car shows on its buttons. Like Music, a copy not installed
from the Play Store needs Android Auto's "Unknown sources" developer setting. Not tried in a car
or the Desktop Head Unit (no Android Auto on the AOSP emulator).

## Launcher shortcuts (0.8)

Long-press the app icon: **New message** opens the new-message screen (`NEW_MESSAGE`). Each icon is the Material Symbol on the app's launcher colour.

## Links and calling (0.9)

- **Links:** web links (with or without `https://`), email addresses and phone numbers (8 to 15
  digits, not dates) in a message are underlined and tappable: links open in the browser, emails
  in the mail app, numbers in the default phone app ready to call. `MessageLinks` (unit tested).
- **Call** in a one-to-one conversation's top bar opens the default phone app with the number
  (`ACTION_DIAL`, so Messages needs no phone permission).
- A picture with no text no longer has an empty band under it.

## Copying links (0.10)

Long-press a link, email address or number in a message: a menu offers **Copy link / Copy email
address / Copy number** and **Open link / Send email / Call**. A web link is copied whole (with
https://), a number or address as written. Long-pressing anywhere else selects the message, as
before. The bubble handles its links (a tap opens one), so TalkBack gets "Open …" and "Copy …"
actions for each link.

## Retrying, delivery reports, selecting text (0.11)

- **Retrying:** a text that failed to send says "Not sent · Tap to try again". Picture messages do too
  since 1.5.3 (see Failed messages).
- **Delivery reports** (Settings > Sending, off by default): the carrier is asked to report when a
  text reaches the other phone (on the last part of a long text); the message then shows
  "Delivered · time" (`DeliveredReceiver` records the SMS `STATUS`). Texts only: MMS reports vary
  too much by carrier.
- **Select text:** with one message selected, Select text shows its text to pick out any part and
  copy it.

## Look and conversation details (1.1)

The look of current Android's own messaging app, in Material 3 tokens (dynamic colour and dark
mode as everywhere else):

- **Chrome and sheets:** the top bar sits on `surfaceContainer`; the list and the conversation are
  on a `surface` sheet with 28 dp rounded top corners. On wide screens both panes share the tinted
  background (no divider).
- **List:**
  - Rows have 52 dp avatars: the photo, or initials (a person icon for a number with no contact)
    on a colour picked from the theme by the address, so each conversation keeps its colour.
  - The latest message's preview is a step smaller than the name (14 sp under 16 sp).
  - The time is short: "Now", "36 min", the time today, the day's name in the last week
    ("Fri"), "Nov 19" this year, a numeric date before that (`Stamps`, unit tested). It moves on
    each minute while the list is open.
  - Archived and Settings are in the ⋮ menu beside search.
- **Conversation:**
  - The top bar shows the avatar and name. Tapping them opens the details.
  - Both bubble colours carry the same plain `onSurface` text: yours on `primaryContainer`, theirs
    on `surfaceContainerHigh`.
  - A run's bubbles sit 2 dp apart, with tight 6 dp corners where they meet, on their own side.
  - Pressing a message ripples within its bubble, in its shape (the whole row still takes the touch).
  - Headers ("Today • 13:07", "Monday • 12:11", "Nov 19 • 11:50") go above a day's first message
    and after an hour's quiet (`Grouping.HEADER_GAP_MILLIS`). A time no longer shows under every
    run: tap a message to show its time. Sending, Not sent and the newest sent message's
    Delivered always show.
  - The composer is one pill holding the field and the picture button, beside a 56 dp send button.
    A button to jump back to the latest message appears after scrolling back.
- **Details** (from the name in the top bar; back returns to the conversation, which keeps its place):
  - The large avatar, the name and the number.
  - For a person: **Call** and **Contact info**, or **Add contact** for a number that isn't a
    contact. Contact info opens the contact found by `PhoneLookup`; Add contact sends
    `INSERT_OR_EDIT` with the number. Both open in the contacts app's own task, not inside
    Messages. For a group: everyone in it, each opening their contact.
  - The large avatar uses the contact's full-size photo (`PHOTO_URI`); the list keeps thumbnails.
  - **Images and videos:** the newest twelve in a strip (a video shows its first frame, through
    coil-video, with a play mark). The header opens a page with all of them in a grid
    (`conversationMedia`, unit tested). Each opens as in the conversation. Back goes from the grid
    to the details to the conversation.
  - **Notifications** gives the conversation its own channel, a conversation channel under the
    messages channel (made on first use, with the conversation shortcut published), and opens its
    settings: Priority, Default or Silent, its own sound and the rest. Android routes that
    conversation's notifications to it from then on.
  - Then Pin and Archive, and Block and Delete conversation. Block and Delete need the default
    SMS app, as in the list.
  - Left out: video calling (SMS has none), searching within a conversation, and the chat theme.

## iPhone reactions (1.3)

An iPhone that can't use RCS or iMessage with us sends a tapback as a plain text: `Loved “See you
at seven!”`. Messages shows it the way Google's app does, as an emoji on the message it reacts to.
Receive-only: reacting from Tessera would only send another text like this one, so it's left out.

- **Recognised** (`Reactions.parse`, unit tested), English only for now: Loved ❤️, Liked 👍,
  Disliked 👎, Laughed at 😂, Emphasized (or Emphasised, as an iPhone in Australian or British
  English writes it) ‼️, Questioned ❓, `Reacted 😀 to “…”`, each to a quoted
  text or to "an image". Their removals ("Removed a heart from “…”", "Removed 😀 from “…”") take
  the reaction away again. Curly or straight quotes; a quote ending in "…" matches by its start.
- **Matched** (`Reactions.fold`) to the newest earlier message in the conversation with that text
  (or, for "an image", with a picture), from either side. Only received texts are read as
  reactions, never your own.
- **Shown** as a small chip under the bubble's corner, one emoji per kind with a count when more
  than one person reacted the same way in a group. TalkBack reads "Reactions: ❤️".
- A reaction that matches nothing (its message deleted, or older than what's loaded) stays a
  normal text, so nothing is hidden. Deleting a message deletes its reactions too.
- Notifications and the list's preview say "Reacted ❤️ to “…”" ("Removed ❤️ from “…”", "Reacted
  ❤️ to a picture") instead of the text as it came (`reactionText`), when the setting is on.
- **Setting:** Settings > Conversations > Show iPhone reactions as emoji, on by default. Off shows
  the texts as they arrived. The SMS themselves are never changed.
- Not yet: other languages (iOS writes the text in the sender's language), and reacting.

## Drafts, codes, unblocking, unread, swipe, camera (1.4)

- **Drafts:** text typed in a conversation is kept as you type (`LocalThreads`, on this device),
  so leaving the conversation, closing the app or a restart doesn't lose it. The list shows
  "Draft: …" in place of the latest message. Sending or scheduling clears it, and so does
  emptying the field. Pictures waiting to be sent are not kept (photo picker access doesn't
  outlive the app). Deleting the conversation deletes its draft.
- **One-time codes** (`Codes.find`, unit tested): a received text that reads as a verification
  code ("code", "OTP", "PIN", "verification", "passcode", "security code" and the like, near a
  4 to 10 character code of digits, or digits and capitals with at least one digit) gets a **Copy
  123456** action on its notification (which also marks it read) and a chip with the same label
  under its bubble (Android's own suggested chips are turned off for that notification, so the
  code isn't offered twice). Copying marks the clipboard sensitive, so Android hides it from the
  clipboard preview. Dates, times, amounts and phone numbers aren't taken for codes.
- **Blocked numbers:** the ⋮ menu has Blocked numbers, which opens Android's own list
  (`TelecomManager.createManageBlockedNumbersIntent`) where they can be unblocked or added. Only
  the default SMS (or phone) app can open it, so it's hidden otherwise.
- **Mark as unread:** selecting conversations offers Mark as unread when all of them are read
  (Mark as read otherwise). It marks the newest received message unread. Default SMS app only.
- **Swipe** a conversation in the list: towards the start to archive it (unarchive in
  Archived), towards the end to delete it after the usual confirmation. TalkBack gets the same
  as custom actions. Delete needs the default SMS app; without it only archive swipes.
- **Camera:** the composer's picture button opens a menu, Photos or Camera. Camera asks the
  camera app for a picture (`ACTION_IMAGE_CAPTURE` into a file this app shares through its
  FileProvider), so Messages needs no camera permission. The picture is attached like a chosen
  one.

## Export and import messages (1.5)

Without Google's backup, texts don't move to a new phone on their own. Settings > Backup &
import > Import & export has **Export messages** and **Import messages**.

- **Format:** the XML of SMS Backup & Restore, the usual way texts move between Android phones,
  so a backup made with that app imports here and an export from here opens there. One `<sms>`
  per text and one `<mms>` per picture or group message, its parts (pictures base64 in `data`)
  and addresses inside it. The conversation's addresses are in `address`, joined by `~`.
  `SmsBackupXml` writes and reads it, streaming (unit tested under Robolectric with Android's
  own XML parser: newlines, emoji written as two surrogate references, as that app does, and
  characters XML can't hold, which are left out).
- **Export** (`MessageBackup.export`) writes every text and picture message to a file chosen
  with the system file picker, oldest first. It needs only read access, so it works without
  being the default SMS app.
- **Import** (`MessageBackup.import`) adds the messages to Android's message database, so it
  needs the default SMS app (otherwise it says so). Messages already on the phone are skipped:
  a text with the same time, box and body, or a picture message with the same time and box. So
  importing twice, or into a phone that has some of them, adds nothing twice. Imported messages
  keep their read state and don't notify. Conversations come from `address`; without it, from
  the message's addresses minus our own numbers.
- **Progress:** both run in the app's process, not the screen's, so turning the phone or leaving
  Settings doesn't stop them. Settings shows "Exporting 1,200 of 5,000" with a progress bar
  while one runs, and a toast says how it went: how many were exported, or imported and skipped.
  A file that isn't such a backup says "Not a messages backup".
- Not included: scheduled messages, drafts, pins and archive (the shared Tessera backup has
  those), and call logs (Phone's).

## Failed messages (1.5.3)

A message that can't be sent is never lost, and you hear about it once.

- **Telling you** (`Notifier.notSent`):
  - A "Message not sent" notification names the person or group, shows the start of the message and
    opens the conversation. One per conversation, however many parts a long text had, on its own
    channel (Messages not sent).
  - While that conversation is on screen, a toast instead: the message itself says "Not sent".
    The toast is also the fallback when notifications or the channel are off (Android may hide it
    while the app is closed).
  - It goes when the conversation is opened or deleted, or the message is sent again. New messages
    and Mark as read leave it.
  - A message deleted while it was being sent isn't reported, nor is a failed MMS acknowledgement.
- **Sending again:** tap the message. Texts and picture messages (text, pictures, subject, group)
  go out as a new message made from the stored one. The failed copy is removed only once the new
  one is stored; for an MMS its parts are read back and compared first. Tapping a failed message's
  picture sends it again too, rather than opening the picture.
- **When sending throws** (no permission, no modem) rather than reporting a failure:
  - Recorded messages are marked as not sent, like any other.
  - A scheduled message that couldn't be recorded stays above the composer as "Not sent", with its
    pictures, Send now and Cancel. It is marked before it's tried, so no alarm, reboot or app start
    sends it again; only Send now does.
  - Text from the composer goes back there; a notification or "Can't talk now" reply becomes the
    conversation's draft.
- **Pictures that can't be opened** (or made small enough) stop the message, or scheduling it. The
  rest goes back in the composer without them, and a toast says how many were removed.
- **Not the default SMS app:** there is no database row, so the `SentLog` copy is marked as not sent
  and can be sent again. A picture message that Android accepts and then fails to send gets the
  notification, but its copy is only in the default SMS app.

## Two SIMs (1.6)

On a phone with two active SIMs (or eSIMs):

- **Replies go out on the SIM that received the message.** A conversation uses the SIM of its newest
  message, sent or received. A new one uses Android's default SIM for messages, or the first SIM if
  Android is set to ask every time. A SIM that has been taken out is passed over (`Sims`, unit tested).
- **Choosing:** the compose bar has a SIM button with the number of the SIM that will send. Its menu
  lists both by name; two with the same name get their number. The choice is for the next message, and
  the conversation then stays on that SIM until a message comes in on the other.
- The same goes for replies from a notification, "respond with a message" from the phone app (unless
  it names a SIM) and group and picture messages. Trying a failed message again uses the SIM it was
  meant for, and a scheduled message the SIM shown when it was scheduled.
- A message's details name its SIM.
- With one SIM none of this shows, and messages go out exactly as before.
- When Tessera isn't the default SMS app, what it sends isn't recorded with its SIM, so a choice lasts
  while the conversation is open.
