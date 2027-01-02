# Video tools on Android

Open a video in an on-device library or use **Browse offline library** for a downloaded Eagle video. In its details, select **Video tools**. The editor reads the stored original on the phone and leaves it unchanged.

## Playback in v0.10.4

WingShelf uses Media3 ExoPlayer for videos in the detail viewer and [Media Feed](MEDIA_FEED.md). Tap **Play**, drag the timeline to seek or use the speaker button to mute. The playback settings control autoplay, looping, initial volume state and speed. Opening the tools pauses playback.

Downloaded and on-device videos use local files. A live video uses authenticated ranges from the active Eagle connection. A failed transfer can be retried without modifying the original. For unsupported tracks or decoder errors the viewer can try WebView once. Trash previews and restored items visible only on the phone in a live gallery still use WebView. Available tracks depend on the container, codec profile and device. An unsupported sound track can leave a clip silent.

## Video zoom in v0.10.5 Beta

In video details, spread two fingers over the picture or tap **Zoom in**.
Drag to pan up to 5× magnification. Controls stay in place. Pinch back to
normal size or tap **Zoom out** before swiping to another item. Switching
items resets the view. This leaves the original and exports unchanged.
Media Feed retains vertical scrolling. The HTML player fallback offers
zoom only when the browser supports source cropping with `object-view-box`.

## Choose an output

- **GIF** renders a silent loop for review before saving.
- **Trim** prepares an MP4 copy. Check the actual first keyframe and audio choice before saving.
- **Frames** saves one JPEG at the playhead or samples the selected range for a six-frame storyboard or ZIP.

The modes share the same selection. Drag **Start** and **End** on their
separate tracks. The highlighted band shows the selected time. **Play range**
plays the original interval once, muted, at normal speed. The moving line
shows playback progress. **Stop preview** returns to the inspection frame
without moving the export point. Playback stops when the editor loses focus.
Device codec support may limit playback. The source preview does not simulate
GIF direction, compression, keyframe rounding or exported audio.

## Inspect frames and set a range

Tap one of five thumbnails to jump across the video. Drag the seek bar,
open **Timing & markers** to step by 100 ms or choose **Exact…** for a time in seconds with up to three
decimals. The decoder shows the closest available frame. Choose **Start here**
and **End here**, or enter both endpoints in **Range…**. The end is exclusive.
Selecting the last position as the end includes that frame.

**Markers and ranges…** saves named points or intervals. Pick one and choose
**Go to marker** to seek and restore a saved range. The limit is 48 per
original. These private, local sidecar files use the library, item ID and
original revision. They are separate from the Eagle catalog, sync and backup.
Deleting a download may leave markers for a later download of the same revision.
Use **Delete marker** to remove an entry.

### Make a GIF

1. Use separate Start and End sliders to select 0.1 to 60 seconds. The highlighted band shows the range. The frame slider inspects the clip independently. Longer selections disable GIF creation.
2. Choose Compact (240 px, 6 fps), Balanced (360 px, 10 fps) or Detailed
   (480 px, 12 fps). The maximum is 720 frames per loop. Allow extra storage and processing time at high quality. Check the estimate before starting. Actual size depends on content. Smaller inputs keep their size.
3. Choose **Create GIF preview**. The frame counter tracks progress.
   **Stop rendering** stops at a frame boundary. **Discard GIF preview**
   removes a finished preview and unlocks mode switching. **Retry GIF preview** keeps the range and quality.
4. **GIF ready · Not saved** means the copy is still temporary. Tap to replay.
   **Save & open GIF** writes one new item in the current on-device library
   and opens it. A temporary gallery can show it outside a startup filter.
   For a downloaded Eagle video, **Export GIF…** writes through Android Files.
   Cancelling Files keeps the preview ready for another destination.
   The saved GIF loops without sound.

### Fine timing and GIF loops

Seek near a cut and enable **Timing & markers → Fine timing**. The same slider now covers up to two seconds around that position. Its label shows the window. Use the 10 ms steps to move past either edge, tap a thumbnail to jump farther, or switch off fine timing for the whole video. Mark the start and end as before. Positions are requested times. Several steps can show the same decoded frame. Check both sides of a cut before exporting.

Choose **Forward**, **Reverse** or **Ping-pong** under the GIF quality setting. Check the planned frame count and loop time before creating the preview. Reverse uses the forward samples in reverse order. Ping-pong fits both directions into one loop, so movement is faster with fewer samples per direction. It uses an even number of frames without repeating the turning points. A two-frame loop simply alternates. The frame budget is up to 720 and GIF delays round to hundredths of a second. Changing direction discards the previous temporary GIF. Frame extraction, storyboards and MP4 trim keep their original order.

### Other copies

- **Save frame to library** or **Export frame…** produces a JPEG up to 2,560 px.
- A storyboard is a 960 × 960 JPEG with six samples labeled by requested time.
  **Export 6 JPEG frames as ZIP…** puts the separate frames (up to 1,920 px)
  in Android Files. Decoder rounding may repeat frames.
- For a long video, choose **Trim → Range… → Full video**, set the start
  and exclusive end in seconds, then tap **Apply**. For example, keep
  5.2–593 seconds of a ten-minute video to remove just the ends.
  **Prepare MP4 trim** accepts selections of at least 0.1 s through the
  source duration. The former two-minute limit is removed. The editor
  uses signed 32-bit milliseconds. MP4 copies are limited to 2 GiB
  including the index, with at most 8 MiB per compressed sample. Allow
  space for both a temporary and saved copy plus the 64 MiB storage reserve.
  Android Files providers may have smaller limits. Cancel during preparation
  to discard the temporary file. Check the actual start before saving.
  A video keyframe must
  occur inside the selection. The last frame or audio sample can shift the
  effective end. Supported tracks are one AVC or HEVC video and optionally
  one AAC audio track. Keep audio by default or select **Remove audio from MP4 copy**
  when an audio track is detected. This omits every audio track, including
  unsupported tracks that would otherwise block the copy. Subtitles and
  metadata tracks are omitted. No video upscaling or re-encoding occurs.
- Review the first frame decoded from the new MP4, measured duration, file
  size, requested interval and actual keyframe start. **No audio track** means
  the file contains only video. **AAC audio included** describes a track,
  which may itself contain silence. Choose **Discard** to adjust the range
  or audio choice. Use **Save to library** or **Export…** to keep the result.
  Files with no keyframe in range need a wider interval or an earlier start.

On-device libraries receive new items. Downloaded Eagle originals export via
Android Files. ZIP always uses Android Files. Use Back during rendering to
close the editor and discard temporary output. Reopen and select again to
retry. The editor checks library and file identity before export. It never
sends copies to Eagle. Playback, rotation and timing depend on device codecs.

## Development acceptance plan

On a synthetic variable-timing clip, set 0.200–2.100 seconds in Trim,
play through the selection, switch to Frames, then return to Trim. Check that
the range survives and that only the relevant actions appear. Review both
the AAC and silent copies. The fixture repeats an image and uses silent AAC.
It cannot verify motion quality or audible synchronization.

From **Video tools**, select a timestamp thumbnail and change the range, then
preview and save a longer GIF. Check decoded timing independently. Repeat on
a phone library and an offline download. Compare a portrait clip and a clip
with audio. Check the sheet timestamps, ZIP entries and MP4 track timing.
Cancel midway, change library and reopen. Markers should survive reopening
only on the same original. Retry after an unsupported format, return to the
gallery and compare original bytes. Host timing tests and the synthetic
Android scenario cover different parts of this plan. Physical export,
interruption and playback in another app need separate evidence.

## Animated WebP in the viewer

Precise playback uses the platform ImageDecoder on supported secure origins. A WebP animation needs a valid animation header and multiple frames. Pause, step, scrub, change speed or loop in the viewer. Feed playback uses the same clock when supported. A static WebP stays an image. Without a supported decoder, the original browser playback has no frame seeking. The scrubber changes the displayed frame only. This does not rewrite WebP files or export a new animation.
