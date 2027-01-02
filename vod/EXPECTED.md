# WingShelf synthetic VOD check

Original computer-generated bars, seven-segment digits and a quiet synthesized 440 Hz tone, dedicated to the public domain under CC0 1.0. No recordings, music, accounts, third-party media or keys. All paths are relative to this directory. No encryption or live playlist.

Use the HTTPS raw file URL in the Android Web Video Downloader. Start at low volume. Use a disposable test library. Check the preview before saving. Expect about 8 seconds, horizontal 320 × 180, eight vertical color bars, a white countdown from 8 to 1 and a white progress bar moving to the right. A steady 440 Hz mono tone should be audible throughout. The last digit is 1. Save one MP4, close it, reopen offline and check both picture and sound.

- count.mp4 is the direct control. AVC constrained baseline, 12 fps, 96 pictures, 48 kHz mono AAC-LC.
- count.m3u8 is a finite HLS playlist with two four-second MPEG-TS parts, each carrying video and audio.
- count.mpd is static DASH with one AVC and one AAC representation. Each has an initialization fragment and two media fragments. A compatible native downloader must combine both tracks.

The host must supply an accepted media type. GitHub Raw may send text/plain for manifest files. If that occurs, the strict client rejects the manifest before parsing. A successful direct MP4 control does not establish streaming support. Do not rename the manifest or change security settings. Use SHA256SUMS for source files. Remuxed MP4 container hashes may differ.

Reference FFmpeg 7.1.6 decode of all three inputs yielded the same 96 raw yuv420p frames with SHA-256 80c2e107989211f6ff24a821342174d119a76589269246872fec8ad102b2a4b1. AAC priming and padding can vary by about one frame. No physical device result is implied.
