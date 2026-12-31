# Image tools

Open a saved JPEG or PNG in an on-device library or in **Browse offline
library**. Select **Image tools** in the detail view. Only a still frame
is used. The preview follows the EXIF orientation reported by Android.
Older Android versions may ignore PNG orientation.

1. **Rotate 90°** turns clockwise. **Mirror** flips horizontally.
   **Crop…** sets the margins to remove from each side in working pixels.
   Select **Preview** to check the result. Enter four zeros to restore
   the uncropped frame.
2. Drag the long-edge slider to reduce the output size. Check the pixel
   dimensions above the preview. Inputs over 128 MiB or 150 megapixels
   are rejected. The decoder samples large sources to at most 6 megapixels
   and 3,072 pixels per edge. The PNG long edge is capped at 2,048 pixels.
3. Enable **Draw on preview** to add up to 32 red strokes. **Undo stroke**
   removes one mark. Undo all strokes to adjust the crop or orientation.
   **Reset edits** discards all changes. These marks are for annotations,
   not secure redaction.
4. Choose **Save PNG copy to library** for a new on-device item or
   **Export PNG copy…** to select a destination in Android Files for a
   downloaded Eagle item. The copy includes the strokes, without the
   original file's metadata or a separate drawing file. Closing before
   saving discards the edits. The original stays unchanged.

## Export a smaller JPEG · 0.10.38 candidate

Choose **Export JPEG copy…** for a local or downloaded still. Enter the
long edge in pixels and JPEG quality from 1 to 100 (default 88). The limit
is the cropped working edge or 2,048 pixels, whichever is smaller. Aspect
ratio is preserved with rounding to whole pixels. No enlargement is applied.

**Preview JPEG** encodes a temporary file and shows its decoded preview,
dimensions and exact byte count. The preview uses a sampled decode up to
about 768 pixels on its long edge. Compression is lossy even at high quality.
Alpha is flattened against white. Choose PNG instead to preserve transparency.

Use **Adjust** to try a different setting or **Cancel** to discard the preview.
**Save file…** sends the reviewed file to a separate Android Files destination.
This leaves the source bytes and catalog metadata untouched. The new file
contains the rendered pixels without copying source EXIF or catalog fields.
A provider failure during writing can leave a partial file at the destination.

## Acceptance scope

Open a disposable local PNG in detail, rotate, crop, annotate and explicitly
save a new item. Verify dimensions, alpha and unchanged source bytes.
Repeat on an offline JPEG with mirrored EXIF and choose Android Files.
Check portrait and landscape layouts, cancellation before writing, revoked
access, unavailable storage and reopening after a library switch. No edit
may cross libraries or write into the original. Return to the gallery and
check that video and GIF controls still work. Device checks are pending.

## Compare two images in Media Wall

In v0.10.6 development builds, open **Gallery actions → Select & manage**, select two JPEG or PNG images and tap **Open media wall → Compare**. Both originals must load successfully. A fallback poster, GIF or video does not enable Compare.

Drag the slider or use its arrow keys to move the divider. The viewer fits each image independently, so different aspect ratios can leave empty space. **Grid** or Android Back returns to the original wall. Closing the wall keeps your selection.

**Tones** samples the current images locally at up to 160 × 160 pixels. The two histograms use a shared scale. Dark samples appear on the left and bright samples on the right. The displayed mean uses weighted RGB brightness on a 0–255 scale, with partial transparency weighted by coverage. Fully transparent or unreadable samples display no estimate. The chart is approximate and does not measure exposure or identify duplicates. Exit comparison to discard the charts. No library fields or files change.
