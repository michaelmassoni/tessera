# Wallet: spec

Package `io.github.michaelmassoni.tessera.wallet`. Status: v0.2 (2026-11-30).

## Goals

Replaces Google Wallet's loyalty cards and passes: a card's barcode, full brightness, ready at the
till. No account and no cloud; the network only for Find logo, when asked. Adding a card is a camera scan by default; a
picture of a barcode, a number typed in, an "Add to Google Wallet" link, a `.pkpass` file and
imports from Catima also work.

Out of scope for v0.1: payment cards (tap to pay needs a bank's app and Google's servers), NFC
passes, passes that update themselves (they need the issuer's server),
widgets, Wear, location or time reminders, groups.

## Cards

A card has:

- **Name** (the shop or programme: "Woolworths Rewards"), required.
- **Number**: what the barcode holds, or for No barcode the number itself. Required. An EAN or UPC
  number typed without its check digit gets it on saving, so the number shown matches the bars.
- **Barcode type**: any ZXing can draw: QR, Aztec, Data Matrix, PDF417, Code 128, Code 39, Code 93,
  Codabar, EAN-13, EAN-8, UPC-A, UPC-E, ITF; or **No barcode** (the number shown large, for cards a
  cashier types in).
- **Number shown** under the barcode, when it differs from what the barcode holds (a pass's
  `altText`); otherwise the number itself.
- **Colour**: from the pass or import when it has one, or picked in the editor (the suite's colour
  picker); otherwise one of the theme's container colours, chosen by the name (so it follows dynamic
  colour). Text on a card's own colour is black or white, whichever contrasts more
  (docs/decisions.md). The card screen's top bar takes the colour too.
- **Note**, **expiry date** (optional) and **details**: label/value pairs carried over from a pass
  (seat, gate, points, membership level). Details are read-only in v0.1.
- **Starred**: starred cards come first.

Cards sort starred first, then by when they were last opened (the card you use most stays at the
top, like Google Wallet's), then by name. Search matches name, number, note and details, ignoring
case and accents.

## Adding cards

The add button opens a menu: **Scan barcode** (first, the default), **Choose picture**, **Enter
manually**.

- **Scan barcode:** the camera, any barcode type above (core:barcode). The first code read opens
  the card editor with the number and type filled in and the name focused. A bar code held level
  on screen reads whichever way the camera frame arrives.
- **Choose picture:** the photo picker; the first barcode in the picture fills the editor the same
  way. A screenshot of a card in Google Wallet works, which is how cards move from Google Wallet
  one by one (see Google Wallet below). Several barcodes in one picture: the first is used.
- **Enter manually:** the editor, empty. The barcode type defaults to Code 128 (what most loyalty
  cards use) and can be changed; saving checks the number can be drawn as that type ("An EAN-13
  number has 12 or 13 digits") and offers **No barcode** otherwise.
- **"Add to Google Wallet" links** (`https://pay.google.com/gp/v/save/<token>`), opened from a
  browser or an email: the token is a JWT, and when the pass is written inside it (a "fat" link)
  Wallet reads the pass from it: loyalty, gift card, offer, event ticket, boarding pass, transit
  and generic passes, each object with its class when the link carries it. A sheet lists what the
  link holds and **Add** adds them all. When the link only names a pass kept on Google's servers
  (the object has an id but no content), nothing can be read: a dialog says so and suggests asking
  the issuer for the card's number or a `.pkpass`, or scanning the card from Google Wallet. The
  token's signature isn't checked (that needs Google's keys over the network); the pass is the
  user's own data either way.
  Android opens `pay.google.com` links in Google Wallet when it's installed (Google Wallet is
  verified for the domain, and Android lets no other app choose them), else in the browser. To open
  them here: turn off **Open supported links** in Google Wallet's Open by default, then add
  `pay.google.com` in Wallet's. Settings > Display shows whether Wallet opens them and links both
  pages (0.2). Without that, two ways always work: share the link to Wallet from the browser or
  email, or copy it and choose **Paste Google Wallet link** in the add menu (0.2; the clipboard is
  read only then).
- **`.pkpass` files** (Apple Wallet passes, which many airlines, cinemas and shops also send to
  Android users): opened from a file manager, a browser download or an email, or shared to Wallet.
  Its `pass.json` gives the name (`organizationName`, else `logoText`, else `description`), the
  barcode (`barcodes[0]`, else `barcode`; QR, PDF417, Aztec, Code 128), `altText`, the background
  colour, `expirationDate` and the fields (header, primary, secondary, auxiliary, back) as details,
  with labels from `en.lproj/pass.strings` when the pass is localised. A `.pkpasses` bundle adds
  each pass in it.

## Google Wallet

Google Wallet has no export of its passes. Its data in Google Takeout is unconfirmed: until a sample
Takeout export is in hand, Wallet reads none (docs/decisions.md). What works today:

- **One by one from Google Wallet:** open a card in Google Wallet, take a screenshot (loyalty cards
  allow it), then **Choose picture** in Wallet. The number and barcode type come across; the name
  is typed.
- **Issuers' links and files:** an issuer's "Add to Google Wallet" button often offers the pass as
  a link or a `.pkpass` too; both open in Wallet.

## Imports and exports

Settings > Backup & import:

- **Import:** a Catima export (`.zip` holding `catima.csv`, or the CSV itself): name, number,
  barcode type, colour, note, expiry, star. Catima's groups, balances and card pictures are
  dropped; password-protected Catima exports aren't read in v0.1 (export again without a password).
  The same import also takes `.pkpass` files. Cards already in Wallet (same name, number and type)
  are skipped.
- **Export:** a Catima-format `.zip` (`catima.csv`, version 2), so cards move to Catima and back.
  The number shown is Catima's card ID (with the barcode value as its barcode ID); details have no
  Catima column and go into the note as "label: value" lines.
- The suite backup (Settings > Backup) holds the cards as they are: they're not secret, so no
  extra encryption.

## Screens

- **Cards:** `TesseraSearchTopBar` with Settings; a grid of cards (credit-card shape, adaptive
  columns from 160 dp) showing the colour, the name and the last digits of the number; the add
  menu as an Expressive `FloatingActionButtonMenu`. Empty state: "No cards yet" with the three ways
  to add.
- **Card:** what's shown at the till. Name in the top bar with Star, Edit and Delete (in the menu);
  the barcode on its light ground as wide as the screen allows (to 480 dp), the number under it in
  large monospace; then expiry, note and details. While it's open the screen goes to full
  brightness (Settings: **Brighten screen for barcodes**, on by default) and stays on; both end
  when it closes. Opening a card marks it used. Tapping the number copies it.
- **Edit card:** name, number, barcode type (a dialog of the types and No barcode), number shown,
  colour, expiry (date picker, clearable) and note. A live preview of the barcode as typed, with the
  reason when it can't be drawn. Save stays enabled and says what's missing.
- **Scan:** core:barcode's scanner screen, with **Choose picture** and **Enter manually** under it.
- **Settings:** Display (Brighten screen for barcodes, Open Google Wallet links), then the shared Appearance, Backup & import
  and About.

Expanded widths show the list and the open card side by side.

## Pictures (0.2)

A card can have a **logo** and photos of its **front** and **back**, set in Edit card, each row
opening its choices:

- **Logo:** **Find logo** (below) or **Choose picture**. Shown on a light badge (logos are drawn for
  white paper) on the card in the list and beside its name on the card screen.
- **Front, back:** **Take photo** (the camera app, through a FileProvider; asks for the camera
  permission Wallet already declares) or **Choose picture** (the photo picker). Shown under the
  details on the card screen.
- **Remove** clears one.

Pictures are decoded (camera photos turned upright), scaled down (logos to 256 px as PNG, photos to
1600 px as JPEG) and kept in the app's files (`card-images/`), so the suite backup carries them.
Deleting a card deletes its pictures; ones no card uses are cleared at start.

Pictures also come in: a `.pkpass`'s `logo.png` (else `icon.png`, the `@2x` one first), and a
Catima export's `card_<id>_icon/front/back.png`. Export writes them back the same way. Logos in
"Add to Google Wallet" links are on the issuer's servers and aren't fetched.

## Logos (0.2)

**Find logo** searches Wikidata (the open database behind Wikipedia) for the card's name, editable,
and lists the matches that have a logo, each with its description and a preview; choosing one saves
it. Wikidata's "small logo or icon" is used when there is one, else its "logo image" (preferred
rank first, deprecated ones skipped), rendered by Wikimedia Commons as a PNG. Big retailers and
programmes are there (Woolworths, Myer, IKEA, Qantas Frequent Flyer); small ones often aren't
(Flybuys), so a picture is the fallback. Only the name searched for goes to Wikimedia, with a
User-Agent naming the project, and only when the user taps Find logo. No key or account.

## Storage

The cards are one JSON file in the app's files (`cards.json`), written atomically. Android's cloud
backup is off as in the other apps; the suite backup covers the file.

## Permissions

- `CAMERA`, asked when scanning or taking a card photo (not required: `android.hardware.camera.any`
  is optional).
- `INTERNET`, for Find logo only (Wikidata and Wikimedia Commons), when the user asks. Nothing else
  uses the network.
- No storage permission (the photo picker and SAF).

## Edge cases

- A scanned barcode of a type that can't be drawn (GS1 DataBar): the number is kept and the type
  set to No barcode.
- A Google link with several passes: all listed; any that can't be read are counted ("1 pass is
  kept on Google's servers").
- An EAN-13 or UPC-A read without its check digit: ZXing adds it when drawing.
- Codabar keeps its start and stop letters, so it draws as printed.
- A pass's colour too close to the theme's surface still gets a border from the card shape.
- Very long numbers (QR codes holding a URL) are shortened in the grid, shown whole on the card.

## Accessibility

- Barcodes have a description ("Barcode for Woolworths Rewards, Code 128"); the number is real
  text TalkBack reads digit by digit.
- Cards in the grid are one button each, labelled with name and number.
- Colours: names are drawn in black or white, whichever contrasts more with the card colour.

## Tests

Unit tests: card sorting, search, merging; Google Wallet links (each pass type, a link without
content, malformed tokens); `.pkpass` reading (barcodes, fields, localisation, colours, dates);
Catima import and export round trip; barcode type checks. Screenshot tests for each screen.
