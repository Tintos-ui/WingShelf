# Offline split-track join experiment

The fixture contains two seconds of synthetic testsrc2 video and a generated
440 Hz sine wave. Each representation has its own initialization and two data
fragments. No external source, model or recording. The MPD records the timeline
for inspection only. No downloader or manifest reader is enabled here.

## Local checks

Run from this directory with JDK 17, Python 3 and local FFmpeg 7.1.6:

```sh
python3 -B oracle.py
```

The FFmpeg control keeps all 24 AVC and 94 AAC compressed packet hashes. For the
Android export the AAC edit list puts the first encoder priming packet before
presentation time. The device test expects 24 AVC pictures and all 93 presented
AAC packets. It hashes the concatenated AAC payloads, verifies the common start
and track endpoints, then decodes the saved file with MediaCodec. The HTTP fixture
deliberately advertises both tracks as video/mp4. Only the instrumentation APK
maps the reserved media.example origin to the emulator host over HTTPS using the
disposable fixture certificate. This exercises the response parser and real
TLS, without testing public DNS or an external CDN.

Production parsing lives in ClearFragments and SplitTrackJoin. The application
uses explicit HLS quality selection. The accompanying MPD documents the synthetic
source timeline and does not imply DASH support.
