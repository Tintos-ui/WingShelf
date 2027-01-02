# Extended review of finite video streams

The Web video downloader exposes a separate extended review action for a validated HLS or DASH link. It requests confirmation for the specific URL and selected quality. Master playlists require another decision after a quality is selected. The standard path is unchanged. WebVideo.stageExtended receives a new scratch file, the current CaptureSource fetch function and the selected variant. Existing validation, preview, Save and abort behavior still apply.

* Default path stays at 48 media segments, 300 s, 128 MiB. Opt-in allows 384 media
  segments **combined**, plus two initialization files, up to 1800 s and 240 MiB of
  combined transport. This fits 10 minutes with two 5 s tracks (240 parts), or 30
  minutes with a pair of 10 s tracks (360). Two 2 s tracks over 10 minutes exceed it.
  240 MiB allows roughly 3.35 Mbit/s total over 600 s. Higher bitrates can fail first.
* Keep the muxers' existing 256 MiB bounds and leave 16 MiB for container expansion.
  A large output can still fail. Save reuses LocalLibrary's reviewed MP4 path. Never
  multiply a per-segment limit across tracks. Actual writes consume one budget even
  when length is unknown. Advertised oversize fails before reading a segment body.
  Bounded 64 KiB manifests, DASH XML complexity, permitted types, duration/timeline,
  decryption exclusions and site rules stay in force. No fallback, crawler or retry.
* One monotonic 900 s budget across parsing, transfer, mux and hashing, checked
  cooperatively. Blocking platform calls may run to their own timeouts. The parser
  freezes a finite URI list before transfer. It rejects duplicate resources, and the
  session checks normalized request identities, actual byte counts, progress and
  final scratch lengths. URL identity cannot prove immutable content on an origin
  without trusted hashes. A changed but structurally valid response remains possible.
* At first media request require 616 MiB free. This conservatively covers the larger
  of transport + output and preview + save, plus 104 MiB of reserve and overhead.
  Recheck the remaining allowance on writes and mux cancellation polls. Filesystem
  free space is an observation, not a reservation. Check again after input cleanup.
  A low-space mux poll uses the cancellation path. Failures remove owned scratch files
  and partial output in finally. Process death still needs existing stale-cache cleanup.
* Keep this backend for supported clear finite sources. A resolver may discover more
  URLs but cannot replace these resource limits, track validation or post-mux review.
  No yt-dlp dependency. A resolver must never pass cookies or silently follow a
  redirect into this path.

## Offline reproduction

Use JDK 17, Android SDK 35 (ANDROID_HOME), HOST_TEST_DEPS_DIR as for the host suites,
FFmpeg/ffprobe 7.1.6 with libx264 and AAC, Python 3, and at least 2 GiB free scratch.
From the repository root run bash tools/vod_budget/run.sh. It creates and removes
only temporary synthetic media. Use run.sh as the public test entry point.

The harness runs the actual parsers, HlsVod.copy on socket-free HTTPS responses,
VodBudget, StreamMux's TS inspection and ClearFragments under a 64 MiB Java heap.
The split HLS test uses generated 5 s playlist declarations over the same DASH
fragments and checks actual total track durations. The host invokes FFmpeg for
the control remux and decode. Android MediaExtractor/MediaMuxer, actual public
network traffic, device storage pressure and UI behavior have not been exercised.
Before release use controlled HTTPS on an emulator and A56 to test long TS,
split HLS and DASH including cancellation, space loss, explicit Save, catalog
reopen, seek/playback, and start/end A/V sync. No feature release is implied.

## Cloud results

~~~
Host Java suites: 39/39 passed
BUILD SUCCESSFUL in 32s
58 actionable tasks: 58 executed
PASS legacy limits, finite plans, duplicate identity, host, encryption, range, timeline, storage, abort, deadline, oversize, count mismatch, mux rollback
PASS master selection, cross-track identity, A/V duration mismatch, fragment sequence gap
TS initial offset us 21333
/test.m3u8 requests=121 input=151521420 output=147580124
fMP4 samples 7200 / 28126
/test.mpd requests=243 input=147501942 output=147531395
fMP4 samples 7200 / 28126
/master.m3u8 requests=244 input=147501942 output=147531395
source start [0.0, 0.0] end [600.0, 600.0] video SHA256=b0ce30671b8d90845eab778b9d516b9fcc2c32a1ca44a93c8e3f5f7c20856489 audio SHA256=fa7468556705e0987aa49ab1a988caad939c712ffca68d8557bcb0acaf5e08c0
hls start [0.021, 0.0] end [600.021, 600.021333] video SHA256=b0ce30671b8d90845eab778b9d516b9fcc2c32a1ca44a93c8e3f5f7c20856489 audio SHA256=fa7468556705e0987aa49ab1a988caad939c712ffca68d8557bcb0acaf5e08c0
dash start [0.0, 0.0] end [600.0, 600.0] video SHA256=b0ce30671b8d90845eab778b9d516b9fcc2c32a1ca44a93c8e3f5f7c20856489 audio SHA256=fa7468556705e0987aa49ab1a988caad939c712ffca68d8557bcb0acaf5e08c0
split start [0.0, 0.0] end [600.0, 600.0] video SHA256=b0ce30671b8d90845eab778b9d516b9fcc2c32a1ca44a93c8e3f5f7c20856489 audio SHA256=fa7468556705e0987aa49ab1a988caad939c712ffca68d8557bcb0acaf5e08c0
~~~
