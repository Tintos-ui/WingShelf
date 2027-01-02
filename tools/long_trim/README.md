# Long MP4 trims · private integration handoff

Base commit `05dd042cc91cabda39231299f7f4d18f7c9873b8` (0.10.53).
The reported problem was keeping most of a five- or ten-minute movie while removing short sections from both ends. A 120-second selection cutoff disabled Prepare even on small files. A separate 256 MiB sample counter rejected larger copies. Removing only the button restriction would still fail the second example below.

## Behavior

- Trim → Range… → Full video fills both fields without applying the edit. Change the two bounds and apply. Switching modes still preserves the shared selection. GIF remains limited to 60 seconds.
- Minimum selected range 100 ms. Source timestamps fit positive signed int milliseconds, with 64-bit microsecond arithmetic during the copy. Start at the first video sync sample at or after the requested start. End is exclusive. Maintain decode order per track. A reference frame outside the interval can end a B-frame group early. No promise of a frame-exact cut.
- One AVC or HEVC track, optional single AAC, or explicitly remove audio. Two cursors keep original relative PTS against one video origin. No resampling or stretching. Independently re-open the result, check track layout, sample counts and last presentation times (100 ms tolerance), MP4 boxes and the existing decoded first-frame review. Track presence does not establish audibility.
- Reuse one 8 MiB sample buffer. Platform extractors and muxer indexes also use memory. The output budget follows the existing 2 GiB local media policy, including the final index. Leave 64 MiB free, recheck during preparation and again after closing the muxer. Local save needs additional free space for another copy and retains its existing staged commit. The separate Eagle upload and downloader policies are unchanged. Storage availability can change during a write.
- Back or Cancel during preparation closes the editor. Cancellation is polled between samples and during verification. A blocking native operation must return first. Failure deletes the scratch file. The original is only opened for reading. Discard in the review removes the prepared file. Existing final writes are non-cancellable. Android Files providers control external writes and may leave a partial document on provider failure. No external atomic rollback is claimed.

## Checks on the isolated cloud copy

Use JDK 17, Android SDK 35, Gradle 8.9, Python 3.11+, FFmpeg/ffprobe with libx264 and AAC on a little-endian host. Allow about 1 GiB temporary space. Run from repository root.

```sh
bash scripts/ci/android-host-tests.sh
python3 tools/long_trim/oracle.py
cd apps/mobile-viewer
gradle -I ../../tools/long_trim/instrumentation.gradle :app:assembleDebug :app:assembleDebugAndroidTest
```

The Java host suite passed 39/39. The isolated build used the CI repository selection and offline cache. Both debug APKs built, including the opt-in test class. No new application dependency or version change.

The independent FFmpeg 7.1.6 reference generated moving 160 × 96 AVC video at 10 fps and audible 440 Hz mono AAC at 48 kHz. The 10-minute case uses padded constant bitrate to exceed the old byte limit. Requested start 5.2 s, next keyframe 6.4 s, end seven seconds before source end. The comparison checks every selected packet hash and timestamp, full decoding, three distinct decoded RGB frames against the source, and tone crossings near the start, middle and end. Both originals retained their hashes.

| Source | Video s | AAC s | Video / AAC packets | With audio bytes | Silent bytes |
|---|---:|---:|---:|---:|---:|
| 300 s | 286.600 | 286.613333 | 2866 / 13435 | 8872802 | 6469378 |
| 600 s | 586.600 | 586.602667 | 5866 / 27497 | 298256801 | 293339071 |

These are reference outputs. The Linux host lacked ADB, an emulator and KVM. Actual Android muxing, sync and physical Galaxy A56 acceptance remain open.

## Android acceptance pending

The opt-in instrumentation requires neutral fixtures and a disposable emulator. A separate approved fixture transport is required before execution. Verify both original hashes, four outputs, cancellation and audio/video timing before claiming device acceptance.
