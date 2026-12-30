# Image tools · v0.10.5 Beta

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

## Acceptance scope

Open a disposable local PNG in detail, rotate, crop, annotate and explicitly
save a new item. Verify dimensions, alpha and unchanged source bytes.
Repeat on an offline JPEG with mirrored EXIF and choose Android Files.
Check portrait and landscape layouts, cancellation before writing, revoked
access, unavailable storage and reopening after a library switch. No edit
may cross libraries or write into the original. Return to the gallery and
check that video and GIF controls still work. Device checks are pending.
