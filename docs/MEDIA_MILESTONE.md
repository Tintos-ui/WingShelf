# Media workflow review · candidate 0.10.50

Android is the primary surface. This increment keeps the gallery, offline storage and existing import review. It does not change the application-wide navigation. Later design work can compare a common gallery/search surface, discovery and feed, an AI workspace, import, and global settings after the workflows are proven.

| Task | Decision and tradeoff | Automated acceptance | Still to check |
|---|---|---|---|
| Save video from a public page | [Web video downloader](WEB_CAPTURE.md#web-video-downloader) filters out posters and checks the resulting file. A separate action avoids changing ordinary mixed image selection. No embedded browser or session transfer. | Inspect a neutral page, reject malformed lists and responses, decode AVC and AAC from a synthetic transport, discard a preview and save one MP4. | A permitted end-to-end HTTPS HLS source on the phone. Browser-only streams may have no usable link. |
| Choose the right export | [Video tools](VIDEO_TOOLS.md) share one range across GIF, Trim and Frames. Silent playback previews the source clip. Advanced adjustments take an extra tap, keeping other export actions out of the way. | Play a selected interval, change modes, review keyframe and audio information, then save a silent copy. | Thumb reach and real decode time on longer clips. |
| Understand feed behavior | [Options](MEDIA_FEED.md) keeps the visibility preference in one place. A temporary selection never replaces Continue. Saved search feeds have separate positions. | Check persistence, scoped positions, manual navigation and the current track. | Screen-reader use and persistent audio grants. |
| Edit several items | Six named field actions replace a hidden selector. More vertical space buys a visible choice. On-device text clearing requires preview and confirmation. | Local clear, stale revision rejection, undo, cancel and reviewed writes. | Readability with large text and longer field values. |

## Evidence guide

Use the device-37 artifact from the exact Test Lab run. Compare the same neutral examples in the [previous run](https://github.com/Tintos-ui/WingShelf/actions/runs/53145612745). The captures are different states, not pixel baselines.

| Workflow | Earlier capture | Candidate capture |
|---|---|---|
| Download review | capture-retry.png | video-download.png |
| Export | video-tools.png, fine-timing.png | editor-trim.png, editor-frames.png, mp4-silent.png |
| Feed | feed-image.png | feed-options.png |
| Metadata | note-review.png | note-review.png |

The Android HLS scenario uses a substituted transport with real media, extractor, muxer, decoders and local library. Firefox HTTPS direct-file checks are separate. Neither constitutes a streaming-site compatibility test. No installed model, standalone PC inference or automated identity inference is represented by this milestone.
