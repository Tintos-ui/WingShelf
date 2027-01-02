# Larger direct MP4 previews

Direct MP4 files larger than 128 MiB require explicit review of the declared size before streaming.

## What changes

* WebCapture.load already uses a private cache file. CaptureSource.response/read already streamed in 32 KiB blocks but its int total and MAX_BYTES rejected large files. LocalLibrary.add independently applied the same cap to reviewed saves. Both checks must change together.
* Only video downloader mode with a complete HTTP 200, known length and video/mp4 or application/mp4 qualifies above 128 MiB. Reject ranges, transfer coding and nonidentity content encoding for this path. Check top-level MP4 boxes and type after streaming. Preserve URL, DNS, auth, cookie, redirect and protected-content rules. Ordinary capture, unknown lengths and other types keep their old limits.
* For length N, require 2N + 104 MiB free in cache (preview, future copy, 64 MiB reserve, 32 MiB catalog and 8 MiB slack). Recheck remaining work as blocks arrive and check the actual destination again on Save. This is conservative on separate volumes and cannot reserve against other writers. The direct read deadline grows from 120 seconds by one second per extra MiB, up to 2040 seconds, checked between reads with the existing socket timeout. Totals use long. Only the existing int progress callback saturates at 2147483647. Review uses File.length().
* WebCapture still runs WebVideo.verify/details before review, including DRM, encrypted sample, 32-track, 1,000,000-sample and 4 MiB sample gates. Download cancellation and discarding a preview remain available. No automatic save. MediaSheet disables Cancel during final Save in .53. The backend supports cancellation before publication, but the sheet does not supply a stop token during that copy. To expose it, have the UI owner wire the cancellable LocalLibrary.add overload and acknowledge the atomic commit boundary before enabling the button. Never report a successful commit as discarded.
* Save streams in 64 KiB blocks, enforces expected length and SHA-256, revalidates the format and uses the current atomic move/catalog rollback. Scratch and incoming files are cleaned on ordinary failures. Process death still depends on the existing cache cleanup. No resume or background service.

## Separate limits and integration

LocalLibrary.MAX_MEDIA is a policy shared with LocalLibraryArchive import and EagleImport. OfflineStore.Ref uses getLong, file lengths and counts are long, and MediaFormats.verifyMovie handles unsigned 32-bit and extended box sizes. There is no demonstrated 2 GiB boundary in those paths. Keep 2 GiB until round trips above 2 GiB and 4 GiB cover SAF providers, cache and filesystem limits, playback/range seeking, metadata, archive/ZIP64 restore, export, cancellation and low storage on real devices. Migrate progress to long and use checked aggregate arithmetic first. ImportQueue's 256 MiB Eagle transfer policy remains independent.

HlsVod.pull/download and DashVod.pull use finite, same-host checked plans with a shared int budget across tracks, up to 48 media segments plus applicable initialization parts and five minutes. WebVideo.stage independently caps the remuxed output at 128 MiB. StreamMux and ClearFragments/SplitTrackJoin have 256 MiB guards. WebCapture explicitly advertises the 128 MiB segment policy. These limits stay intact.

For a later coordinated change, freeze the reviewed variant, both finite resource lists and durations. Keep existing rejection of live, DRM, redirects, credentials, ranges and foreign hosts. Do not probe unreviewed hosts. Use a long cumulative byte budget, exact lengths when available and a hard remaining allowance for each part including init. Reject changed plans or incomplete bodies. Preflight the larger of combined transport plus bounded mux output and twice the output, plus reserve and overhead. Recheck during each part and mux write, cap elapsed time across both tracks, and clean all temporaries on cancellation or mismatch. Test TS and split fMP4 above 128 MiB, duration, audio and rollback before updating the advertised limits. Review docs/WEB_CAPTURE.md and the capture_https fallback string with the UI owner before release.

## Offline reproduction

Use JDK 17, Android SDK 35, HOST_TEST_DEPS_DIR with the two checksum-pinned host-test jars, ANDROID_HOME, ffmpeg with libx264, ffprobe and at least 1 GiB free. From the repository root run:

    bash scripts/ci/android-host-tests.sh
    bash tools/large_capture/run.sh

The second command uses a synthetic test pattern and sine wave, a socket-free HTTPS fixture, real storage and a 64 MiB JVM heap. It exercises the backend, reopens the catalog, compares bytes and decodes both tracks. Simulated space checks include 2 GiB arithmetic only. No real 2 GiB transfer, Android MediaExtractor, UI, external host or A56 is tested. Before integration test the actual review, cancel, Save and stale-file paths with controlled public HTTPS and a device, including storage pressure during Save.

Cloud observation on this patch: 41/41 host suites passed. The generated file was 151169326 bytes, SHA-256 214f7a101534c7f01b553acd841ea5d45431ebffdde481c7bd1ac5028c386e17. Reopened bytes matched exactly. H.264 and AAC each reported 150.000000 seconds and decoded without error. Encoder versions may change the fixture hash. Negative controls exercised partial and coded responses, unknown length, under/overrun, over-limit declarations, low and falling capacity, preview/copy interruption, equal-length stale content, and cleanup.
