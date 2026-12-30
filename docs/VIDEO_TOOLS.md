# Video tools on Android

Open a video in an on-device library or use **Browse offline library** for a downloaded Eagle video. In its details, select **Video tools**. The editor reads the stored original on the phone and leaves it unchanged.

## Playback in v0.10.4

The development build uses Media3 ExoPlayer for videos in the detail viewer and [Media Feed](MEDIA_FEED.md). Tap **Play**, drag the timeline to seek or use the speaker button to mute. The playback settings control autoplay, looping, initial volume state and speed. Opening the tools pauses playback.

Downloaded and on-device videos use local files. A live video uses authenticated ranges from the active Eagle connection. A failed transfer can be retried without modifying the original. For unsupported tracks or decoder errors the viewer can try WebView once. Trash previews and restored items visible only on the phone in a live gallery still use WebView. Available tracks depend on the container, codec profile and device. An unsupported sound track can leave a clip silent.

## Save a still

Move the timeline or enter a time in seconds and choose **Go to time**. The preview shows the closest frame the device can decode. **Save frame to library** adds a JPEG to the same on-device library. **Export frame** opens the Android document picker for a downloaded Eagle video. JPEG copies use a maximum long edge of 2,560 pixels.

## Make a GIF

1. Move to the first frame and choose **Set GIF start here**.
2. Move to the last frame and choose **Set GIF end here**. Check the displayed range. A clip must be 0.1 to 6 seconds long. When a boundary would place the other endpoint out of range, the other endpoint adjusts automatically.
3. Choose a size and frame rate. **Compact** uses up to 240 pixels and 6 fps, **Balanced** uses 360 and 10, and **Detailed** uses 480 and 12. Small videos retain their original size.
4. Choose **Create GIF preview**. Encoding runs on the device. Tap the finished preview to replay it. The saved GIF loops and contains no audio.
5. Choose **Save GIF to library** for a local copy or **Export GIF** to save a derivative of a downloaded Eagle video with Android Files.

Cancel during generation or close the preview to discard it. If the process is interrupted, reopen the source and select the range again. The editor checks the library and original file identity before exporting. A generated file is never sent to Eagle by the editor.

## Limits and checks

Timing and orientation depend on the Android video decoder. Unsupported codecs, missing originals and unusually large videos on older phones may prevent extraction. Use a smaller profile for slow devices. Host tests independently decode generated GIFs, check frame delays and exercise a full encoder dictionary. The device scenario uses the downloaded two-second synthetic clip, checks the decoded still and animated preview, closes the editor and compares original bytes. Physical checks include a portrait video, precise trim points, saving to each destination and playing the output in a second viewer.
