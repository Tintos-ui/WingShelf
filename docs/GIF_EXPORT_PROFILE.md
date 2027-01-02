# GIF export profiling

Baseline 9ced678ceab67428c5ea52f4b5b0061ccdb299c1. No change to the three presets, 60 s limit, cut rounding, palette algorithm, sampling policy or preview limits. GIF contains no audio.

## Repeatable host check

From the repository root with JDK 17:

```sh
classes=$(mktemp -d)
javac -d "$classes" apps/mobile-viewer/app/src/main/java/de/eaglemobile/viewer/VideoGif.java scripts/quality/VideoGifBench.java
java -Xmx64m -ea -cp "$classes" de.eaglemobile.viewer.VideoGifBench
bash scripts/ci/android-host-tests.sh
```

The benchmark synthesizes a moving stripe and RGB gradients at 240×136, 12 fps to isolate the encoder. This combination is a laboratory input. Four warmups per mode precede five samples per case. Order alternates within bounce pairs. The same renderer with reuse disabled supplies the full-work control. SHA-256 is checked outside the timer against separately encoded output from the baseline. No wall-time pass threshold. The host suite adds high-entropy dictionary resets at 480×480, independent ImageIO decoding, frame and delay equality, partial file cleanup, reserve and cancellation checks.

One cloud JVM run, median milliseconds by column. Source is pixel generation. File writes use OS caching without fsync. Independent phase medians need not sum to the total.

| Clip | Decoded/generated | Source | Quantize | LZW | Replay | Writes | Total |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2 s forward | 24 | 1.303 | 3.893 | 5.811 | 0 | 0.067 | 11.636 |
| 2 s bounce control | 24 | 1.016 | 3.947 | 5.769 | 0 | 0.056 | 11.096 |
| 2 s bounce reuse | 13 | 0.558 | 2.122 | 3.103 | 0.022 | 0.048 | 6.070 |
| 60 s forward | 720 | 32.136 | 118.915 | 174.899 | 0 | 1.921 | 327.626 |
| 60 s bounce control | 720 | 32.266 | 122.958 | 178.130 | 0 | 1.803 | 336.110 |
| 60 s bounce reuse | 361 | 15.958 | 64.117 | 88.862 | 0.961 | 1.891 | 174.489 |

## Android handoff

Run DeviceLabTest.longGifOffline through the existing synthetic CLIP lab setup. Inspect the additional phases lines in gif-cost.txt. The original 30 s and 60 s summary lines remain. The 2 s comparison requires identical encoded bytes with 24 versus 13 frame requests. Use repeated runs under stable thermal conditions before reporting device speed. No Android timing was available during this patch.

The source timer includes seekDecodeNativeScale (one platform OPTION_CLOSEST call), fallbackScale, pixel copy and recycling. Android bundles seeking, decoding and usually scaling inside getScaledFrameAtTime. Do not add those nested times again. Writes are measured below the buffer and subtracted from LZW and replay. Total includes geometry setup, progress callbacks and close, excluding source opening, preview and final user save. If the platform call dominates forward playback, investigate sequential decoding separately with variable frame rate, rotation, nearest timestamp, trim boundary and cancellation checks.

## Invariants

- Read stream geometry and rotation once per export. Forward and reverse still sample every requested timestamp. No forward/reverse device speedup is assumed.
- Bounce only reuses matching timestamps in the private scratch GIF. Each full opaque frame is independent, with a local palette and reset LZW dictionary. Patch the delay in the copied graphic control extension for the output index. Revisit this assumption before adding delta frames, transparency or inter-frame state.
- The packed 20-bit dictionary key and 12-bit nonzero code save 32 KiB of array payload. The output buffer grows by 8 KiB versus an 8 KiB buffer. Bounce adds at most 362 long offsets and a 16 KiB transfer buffer. No second output file or frame cache. Check cancellation per copied chunk, keep the previous disk reserve and delete incomplete output.
