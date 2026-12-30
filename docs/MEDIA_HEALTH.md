# Media health and diagnostics

Use the [A56 feedback checklist](QUALITY.md#galaxy-a56-5g-feedback) to interpret synthetic results.

These controls are part of the v0.10.4 Beta.

## Check a file or a library

1. Open a local item and choose **Original file**. Review its size, format and available track information. Android may report a system decoder even when an unusual profile does not play.
2. Use **Verify original bytes** to compare its SHA-256 digest with the saved value. **Open with…** gives the chosen app temporary, read-only access. **Export original** writes an unchanged copy to a destination you select.
3. For several items, open **Library Insights → Media health**. **Quick check** reads file sizes and format markers. **Verify all bytes** also reads each full original. You can cancel. Results stay on the phone.
4. For a missing or incomplete local original, or when **Verify original bytes** detects changed data, use **Restore from Files…** to select a matching copy. Eligible Eagle items also offer **Download again from Eagle** with the corresponding authorized connection. A repair requires the saved size and digest. An Eagle download also has to match the source and revision. If verification fails, the current bytes remain unchanged.

A fully readable local catalog with a missing original can open in recovery mode. Select **Media health** on the library home. Restore the affected originals before resuming normal edits. A digest covers the bytes present when WingShelf first saved or migrated the file. It cannot identify corruption that happened before that point. A different encoding or a different original must be added separately.

## Check the player

Open **Settings → Viewer & playback → Media diagnostics** and select **Run test**. [The self-test](TEST_LAB.md#on-device-media-diagnostics) plays four bundled clips and an animation. It uses no library files and sends no report. A muted sample cannot verify speaker output. The GIF sample exercises the Android decoder. Check precise pause and stepping separately with a GIF in the viewer.

## Formats

- The image import path recognizes JPEG, PNG, GIF, WebP, AVIF, BMP and ICO.
- Video container targets include MP4, M4V, MOV, WebM, MKV, AVI, FLV, OGV with Theora, 3GP and 3G2. The importer checks file signatures and, for supported ISO media containers, top-level box boundaries. The playback engine may support only a subset of tracks, seeking or editing for a given file.
- **Add media → Choose files** can also store other nonempty files as attachments. Export or open them externally. No scripts or imported HTML run inside the WingShelf viewer. Eagle upload and web capture accept a narrower set of validated media.
