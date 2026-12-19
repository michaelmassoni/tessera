# Gallery: spec

Package `io.github.michaelmassoni.tessera.gallery`. Status: v0.1, first implementation.

## Goals

A fast, offline photo and video gallery over the device's MediaStore. It never uploads anything
and needs no account.

## Permissions

| Permission | Why |
|------------|-----|
| `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` | Show photos and videos (Android 13+) |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Android 14+ partial access: works with "Allow limited access" too |
| `READ_EXTERNAL_STORAGE` (`maxSdkVersion` 32) | The same on Android 12 |
| `SET_WALLPAPER` | "Set as wallpaper" in the viewer (a normal permission, granted at install) |

- **Limited access:** the grid shows a banner to choose more photos or allow all.
- **Changes need confirmation:** trash, restore, delete and favourite go through MediaStore's
  `createTrashRequest`, `createDeleteRequest` and `createFavoriteRequest`, so the system asks the
  user to confirm. No broad write permission is requested.

## Features

### Photos

- **Timeline:** every image and video, newest first, in a grid grouped by day ("Today",
  "Yesterday", weekday names this week, then dates).
  - The columns adapt to the window width: 3 on a phone, more on larger screens.
  - Videos show their duration and favourites show a heart.
  - Grid cells and album covers use MediaStore's cached thumbnails (`loadThumbnail`, through a
    Coil fetcher) instead of decoding the original or a video frame. On the emulator, scrolling 78
    items (72 photos of 12 MP, 6 videos) read 4 MB instead of over 300 MB, with about half the app
    CPU time. The viewer still loads the full item.
  - MediaStore changes (a new photo, a download, a scan) reload the library once they settle
    (500 ms), and only while the app is visible; returning to the app reloads anyway. The
    library and the trash are queried in parallel.
  - New photos show up in place when the grid is at the top (a lazy grid would otherwise keep the
    old first photo in view and put them just above the screen).
- **Selection:** long-press starts selection; tapping a day heading selects that day. The
  contextual bar offers Share, Favourite and Move to trash, and in its overflow Move to album and
  Copy to album (0.3).
- **Move and copy to an album** (0.3): a dialog lists New album, then the folders. Moving changes
  each item's `RELATIVE_PATH` after one system confirmation (`createWriteRequest`), so MediaStore
  moves the files. Copying writes new files the app owns (no confirmation needed). A new album is
  a folder under Pictures, which takes photos and videos; MediaStore keeps photos in DCIM,
  Pictures or Download and videos in DCIM, Movies, Pictures or Download, so items that can't go
  in the chosen folder are left where they are, with a message (`AlbumTarget`, unit tested).

### Albums

- **Folders:** one album per folder (MediaStore bucket), ordered by most recent item, with a
  cover and a count. Camera and Screenshots come first when present.
- **Collections:** Favourites, Videos and Trash. Trash lists trashed items with the days left
  before the system deletes them, and lets you restore them or delete them forever.

### Viewer

- **Navigation:** full screen, swipe between items in the current timeline or album (swipe left for older, like the grid reads), and tap
  to show or hide the controls (system bars hide with them).
- **Images:** pinch and double-tap zoom with subsampling for large images (Telephoto).
- **Videos:** play inline with Media3 ExoPlayer (play/pause and a seek slider). Playback pauses
  when you swipe away or leave the app.
- **Order:** the viewer walks items in exactly the grid's order (`MediaOrder`: date taken, or date
  added when there's none, then id). MediaStore can't sort by that fallback itself, so the list is
  sorted in Kotlin.
- **Actions:** Share, Favourite, Edit, Rotate (0.3: a JPEG, PNG or WebP turns 90° clockwise
  by changing its EXIF orientation, lossless and instant, after a system confirmation), Set as wallpaper, Info and Move to trash.
  - **Edit** (photos) opens the built-in editor (see Editor below). Its menu still offers
    **Open in another app** (`ACTION_EDIT` with read access only, so other editors save a copy),
    shown only when one is installed.
  - **Set as wallpaper** (photos only) asks Home screen, Lock screen or both, and sets it directly
    with `WallpaperManager`, so it works without a wallpaper picker app.
- **Rotation and wallpaper changes** keep the open album and photo.
- **Info:** a sheet with the date taken, file name, size, resolution, folder, and camera details
  from EXIF when present.

### Editor

For photos (JPEG, PNG, WebP, HEIC). Videos aren't edited.

- **Crop and rotate:** drag the corners or edges of the crop frame, or pick a ratio: Free,
  Original, Square, 4:3, 3:2, 16:9 (each turns with the photo). Rotate 90° and Flip. A
  **Straighten** dial from −45° to 45° zooms in just enough that no empty corners show.
- **Adjust:** Brightness, Contrast, Saturation and Warmth sliders, from −100 to 100.
- **Auto:** one tap sets brightness and contrast from the photo's histogram (stretching the
  darkest and brightest 0.5% to black and white), and a little saturation. It's done on the
  device, and the sliders show what it chose.
- **Undo, Redo and Reset.** In Adjust, press and hold the photo to compare with it unadjusted.
- **Save as copy** (the default) writes a new JPEG (quality 95) next to the original, in the same
  folder with the same date taken, so it sits beside it in the timeline. **Save** replaces the
  original, after the system asks (`MediaStore.createWriteRequest`). Leaving with changes asks
  whether to discard them.
- The preview is drawn from a downscaled copy (at most 2048 px) with the adjustments as a colour
  matrix, so dragging stays smooth. Saving decodes the full photo and applies the same steps.
- EXIF orientation is applied when the photo is opened, and the saved copy is upright with
  orientation "normal". Date taken, camera details and GPS are copied to it.

### Markup (1.1)

The editor's third mode, beside Crop and Adjust, for drawing on a photo or screenshot before
sharing it: what Google's Markup does. Added 2026-12-19.

- **Tools**, in a row that fits a phone: **Pen**, **Highlighter** (wide and see-through),
  **Arrow**, **Box**, **Text**, **Redact** and **Eraser**. Under them, the tool's options.
- **Ink:** six colours (black, white, red, yellow, green, blue) and a size button that steps
  through Small, Medium and Large (TalkBack reads "Size: Medium"), for every tool but Redact and
  the Eraser. Ink colours are the drawing's own, not the theme's (docs/decisions.md, 2026-12-19).
- **Redact** offers **Solid** (a black box, the default) or **Pixelate** (a box of large squares).
- **Pen and Highlighter** draw a freehand stroke, smoothed. **Arrow** and **Box** drag from one
  corner or end to the other. **Text** asks for the words (a text field), then places them where
  you tapped. **Redact** and **Pixelate** drag a box over what to hide; pixelating uses squares
  big enough that text under them can't be read, and both are flattened into the saved pixels.
- **Change what's placed:** tap an arrow, box, text or redaction to select it; drag it to move
  it, drag its handles (a box's corners, an arrow's ends) to resize it. While it's selected, the
  options under the tools change it (colour, size, solid or pixelated) and Delete removes it.
  Tapping selected text again edits the words; emptying them removes it. Strokes aren't
  selectable: the **Eraser** removes each stroke you drag across.
- **Zoom (1.2):** pinch with two fingers to zoom in (up to 8×) and drag with two fingers to move
  around; one finger always draws. A second finger landing cancels the line the first one started.
  The ink size is the size **on screen**, as in Google's Markup: zoomed in 4×, a Medium pen draws a
  line a quarter as thick on the photo, for fine detail; zoomed back out, lines are thick again.
  Arrows, boxes and text follow the same rule, and so does how near a tap must be to pick a mark.
  The zoom resets when leaving Markup.
- Every mark is a step in the same **Undo/Redo** as crop and adjust; **Reset** clears them too.
- Marks belong to the photo as turned, flipped and straightened, before the crop: cropping after
  drawing crops the drawing with the photo, and turning or flipping turns the marks with it.
- **Saving:** the same Save copy and Save over original. A PNG (screenshots) is saved as PNG, so
  text stays sharp; other photos as JPEG, as before.
- Marks scale with the photo: a stroke's width and text size are fractions of the photo's shorter
  side, so the saved full-size photo matches the preview. A mark drawn while zoomed keeps the zoom it was
  drawn at (its width is divided by it).

### Other apps

- **View:** `ACTION_VIEW` for `image/*` and `video/*` opens the viewer for that single item.
- **Pick:** `ACTION_GET_CONTENT` and `ACTION_PICK` for `image/*` and `video/*` let other apps
  pick from the grid, one item or several (`EXTRA_ALLOW_MULTIPLE`).
- **Edit (1.1):** `ACTION_EDIT` for `image/*` opens the editor on that photo in Markup, without
  the library (its own activity, so it opens quickly). On most phones this is what a screenshot's
  **Edit** button sends, so Gallery is offered there. **Not on a Pixel:** its screenshot Edit button
  names Google Markup outright (SystemUI's `config_screenshotEditor`, checked on a Pixel 8a on
  2026-12-19), so no other app can answer it, and disabling Markup makes the button crash instead.
  On a Pixel, use **Share → Mark up**.
- **Share (1.1):** `ACTION_SEND` for `image/*` appears in the share sheet as **Mark up** and opens
  the same editor. A photo from another app (not in MediaStore) is saved as a copy in
  `Pictures/Screenshots` if it's a PNG, otherwise `Pictures`; Save over original is offered only
  for photos in MediaStore. When Edit was asked for a result, the saved photo's URI is returned.

## Engine (pure Kotlin, unit tested)

- `Timeline`: groups items into day sections with locale-aware relative labels.
- `Albums`: builds the album list from items (counts, cover, ordering, pinned folders).
- `TrashInfo`: days remaining from `DATE_EXPIRES`.
- `Edit`: the editor's state and history, crop frames and ratios, the straighten zoom, the
  colour matrix for the adjustments, and auto enhance from a histogram.
- `Markup` (1.1): marks (strokes, arrows, boxes, text, redactions, pixelations), stroke smoothing,
  hit testing for selecting, moving, resizing and erasing, and how marks follow a turn or flip.
## Libraries

All open source and F-Droid compatible:

- Coil 3: image and video thumbnails.
- Telephoto: zoomable, subsampled images.
- Media3 ExoPlayer and media3-ui-compose: video playback.

## Layout

| Window | Layout |
|--------|--------|
| Compact | Bottom navigation (Photos, Albums); 3–4 grid columns |
| Medium/Expanded | Navigation rail; more columns |

The viewer is always full-screen.

## Accessibility

- Grid cells have content descriptions: "Photo" or "Video, 0:42", plus the date.
- Selection state is announced.
- Every viewer action has a label.
- Video controls are reachable without gestures.

## Search (0.6)

The Photos tab's top bar is the search bar ("Search your photos", settings inside it); typing shows
matches in place and clearing it (or Back) returns to the timeline. Every word must match something
about a photo or video: its file name, its album, the month it was taken (name, or three or more
letters of it), the year, the day of the month, or "photo" / "video". Case and accents are
ignored; no on-device AI. Results are a flat grid, newest first; tapping one opens the viewer,
swiping through the results. `MediaSearch` (unit tested).

## Out of scope for v0.1

- Hidden or locked folders.
- Map and people views.
- Slideshows.
- Cloud.

## First run

See [setup.md](setup.md) for what gallery asks for the first time it opens.

## Drag to select (0.7)

Press and hold a photo, then drag without lifting: everything from it to the one under the finger
is selected, in grid order, across day headings (as Google Photos does). Dragging back gives up
what the drag passed; what was selected before the press stays. Starting on a photo that's already
selected deselects across the drag instead. Near the top or bottom edge the grid scrolls by
itself, faster the closer the finger, so a run can go past the screen. `DragSelect.selection`
(pure, unit tested) works out the selection.

The grid handles the long press (the items only take taps), and reads the drag in the Initial
pointer pass, before the grid's own scrolling, so a selecting drag never scrolls the grid by hand
and a plain swipe still scrolls. TalkBack keeps "Select" as each photo's long-press action.

## Motion photos (0.8)

Pixel and Samsung "motion photos" are JPEGs with a short MP4 stored after the image. In the
viewer, **press and hold** a motion photo to play its video over it, once, then the photo shows
again; a tap stops it early. A motion photo also gets a **Play motion** button in the top bar
(also TalkBack's way in). Sound plays as recorded.

Where the video starts (`MotionPhoto`, pure, unit tested):

- **Android motion photo format** (current Pixels, and Samsung since about 2022): the XMP's
  `Container:Directory` lists the items after the image; the `MotionPhoto` item's `Item:Length`,
  plus anything stored after it, is its distance from the end of the file.
- **Older Pixel format:** `GCamera:MicroVideo="1"` and `GCamera:MicroVideoOffset`, the distance
  from the end.
- **Older Samsung files** (no XMP entry): the video follows a `MotionPhoto_Data` marker. Finding
  it means reading the whole file (up to 48 MB), so it's only looked for when the photo is held,
  and these photos don't get the Play button.

The XMP is read from the first 256 KB of the file, off the main thread, for the photo on screen
only (cached per version, so swiping back doesn't read it again). On playing, the video is copied
once into the cache (`cache/motion`) after checking it starts like an MP4 (`ftyp`), and played
from there with ExoPlayer. The photo itself, editing and sharing are unchanged.

## Trim a video (0.9)

A video's viewer gets **Trim** (scissors) when its length is known and over a second. The trim
screen shows the video, then a range slider for the part to keep (moving an end shows that
frame; each end is its own TalkBack slider), the times of both ends and the length kept, a play
button that plays the part and stops at its end, and **Save as copy**.

Saving writes a new video beside the original, "VID_1234-trimmed.mp4" in the same folder with the
same date taken, so it sits next to it in the timeline; the original is never changed. Media3
Transformer does the work (docs/decisions.md, 2026-11-29): where the cut allows it copies the
frames as they are (a trim from the start is instant), otherwise it re-encodes only up to the
first key frame. A progress bar shows while it saves; Back or Close cancels. "Saved as a new
video" or "Couldn't trim this video" confirms. `VideoTrim` (pure, unit tested) keeps the range at
least a second long and names the copy.

## App shortcuts (0.9.1)

Long-press the icon for **Favourites** and **Videos**: each opens that album (the Albums tab under
it, so Back goes to the albums).

## Camera thumbnails (0.9.2, 0.10)

Camera apps that hand the photo just taken to a gallery (`android.provider.action.REVIEW`, and the
older `com.android.camera.action.REVIEW`) can open it in Gallery, as a VIEW does. **Pixel Camera**
sends its thumbnail to Google Photos by package name, so Android never offers another app, and with
Google Photos disabled it shows "Photos disabled".

**Open Pixel Camera photos here (0.10, opt-in):** an accessibility service
(`camera/CameraThumbnailService`) that sees only window changes, which app and activity comes to the
front, never window content (`canRetrieveWindowContent="false"`). When Google Photos' viewer, or
Android's "Photos is paused" notice, comes up straight after a camera app, it covers the screen for a
moment, goes Back out of Photos and opens the newest photo or video in `DCIM/Camera` in Gallery's
viewer over all photos. Back from that viewer goes back to the camera (Gallery moves behind it), as
from Google Photos. Not over the lock screen (the secure camera stays as it is). Settings > Camera
shows whether it's on and Google Photos' state, and opens both places in Android's settings.

- Google Photos must stay installed, **enabled or paused** (long-press its icon, Pause app). Paused
  is best: Android's notice replaces Photos and Gallery takes over at once. Disabled or uninstalled
  doesn't work: Pixel Camera then opens nothing for Gallery to catch.
- Android 13+ greys out accessibility for apps installed outside an app store until "Allow
  restricted settings" (App info, ⋮).
- The approach is camera-to-gallery's (GPL-3.0, github.com/Mikhas-Rahulia/camera-to-gallery),
  written afresh here. It depends on Pixel Camera's and Photos' behaviour and can break with their
  updates.

The trim screen's handles are kept out of Android's back gesture (`systemGestureExclusion`), so
dragging the start handle from the left edge doesn't go back.
