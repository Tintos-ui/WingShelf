# Reverse image search on Android

In an **on-device library**, open an image or GIF from the gallery. In its details, tap **Reverse image search**. Review the exact JPEG before sharing. For a GIF, start on the first frame. Tap **Next frame** or **Previous frame** for precise control. Drag the slider and release to prepare a different JPEG. Transparency is flattened onto white. Opaque frames can restore the GIF background color.

Frame selection supports GIFs up to 8 MiB, 2,048 pixels per side, 2,097,152 canvas pixels, 240 frames and 48 million total frame rectangle pixels. The app keeps compressed data and composes the selected frame locally. Unsupported animations offer the first frame only if Android can decode it. A failed frame change does not send the previous image.

- **Close** returns to the viewer without sharing.
- **Choose search app…** opens the Android Sharesheet. Select a trusted app that accepts shared JPEGs for image search, or cancel. Android may also list unrelated apps. A search provider may be unavailable, require network access or retain and upload the image. Check the preview for faces, locations, text and other private details.

WingShelf performs the conversion locally. It sends no queries and supplies no source URL, original filename, animation, EXIF or library metadata. The JPEG is at most 1024 pixels per side and 2 MiB. Originals over 64 MiB, 64 million pixels or 16,384 pixels on either side and unsupported decodes are declined. The original remains unchanged.

The Android handoff grants temporary read access to a copy called `search.jpg`. New opens expire after 15 minutes or earlier if the process exits. Cleanup is scheduled at expiry and on process restart. Expiry cannot recall a copy already taken by another app.

## Verification

With synthetic images and GIFs, check preview orientation, GIF poster, cancel, Android app selection and recovery after switching away. Test with a disposable receiver before using a third-party search service. The standalone device test intercepts the chooser locally to check the outgoing intent and copy without contacting a service.
