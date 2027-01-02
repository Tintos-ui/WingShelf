# Web capture on Android

From a browser, share a link with **WingShelf**. Choose an on-device library or create one. You can also open a local library’s home screen and choose **Web capture** to paste a link. Sharing an actual image or video file uses the separate [media import](MOBILE_IMPORT.md) path.

1. Check the address and the destination host. **Load preview** makes a request to that address. Opening a shared link by itself does not start a download.
2. For a web page, choose a candidate link. For a redirect, review the new destination. Select **Load preview** again to fetch that specific link.
3. Review the still preview when available, file type and size. Edit the title, source, comma-separated tags and description. The source defaults to the original page or media address without query parameters and fragments. Clear the source if its path contains private information.
4. Choose **Save to** for the selected local library. A matching original is detected within that library. Closing the preview discards the temporary copy. An Eagle transfer is a separate, explicit action.

## Web video downloader

For a direct video/mp4 or application/mp4 response larger than 128 MiB with a fixed length up to 2 GiB, review the host and size before a second request. A different size needs fresh approval. Space checks include temporary and saved copies plus a reserve. Cancel the transfer or discard the preview before Save. A final save cannot be interrupted. Standard HLS, DASH and unknown-length direct responses retain the 128 MiB limit. A page link alone does not guarantee an available file.

In a local library choose **Add media → Web video downloader**. Paste an HTTPS page or direct file. Select the video on a page, then load it. Check the destination, decoded preview if available, dimensions, file size, duration and audio track before **Save**. Close discards an unsaved download. A poster is never a video. An audio track does not guarantee audible sound.

For longer complete streams, use **Review longer stream…** in the video downloader. Confirm the host and storage budget before fetching. If offered multiple qualities, select one and use the extended action again for that choice. The standard download button keeps the smaller budget. The extended option accepts at most 30 minutes, 384 segments across tracks, 240 MiB of input and 256 MiB of MP4 output. It requires 616 MiB free before the first media request. The 15-minute processing budget covers download and mux, with cooperative checks between blocking operations. These safety limits apply independently. See [the resource and cancellation checks](../tools/vod_budget/README.md).

For a public .m3u8 media playlist use **Download HLS for review**. This action fetches the list and its same-host TS parts, checks continuous AVC video and optional embedded AAC, and creates an MP4 without re-encoding. Standard limits are 48 parts, five minutes, 128 MiB of input and 128 MiB of output. Allow space for both. The saved file is the reviewed MP4, not a byte-for-byte copy of the transport. Shared playlist links also require this explicit action.

If an HLS master playlist offers several qualities, **Choose video quality** shows up to 12 same-site choices. Resolution, peak bandwidth and codecs are playlist claims. Choose one, then tap **Download selected quality**. No variant is fetched by opening or cancelling the chooser. Check the measured MP4 details before saving. An advertised AAC track must be present. Source metadata keeps the original page or playlist address without its query by default.

The downloader rejects unsupported declarations anywhere in the master. For separate AAC, each quality and audio combination gets its own row, up to 12 rows in total. Pick the language code you want before downloading. The code is a playlist claim. Multiple tracks require distinct names and distinct language codes. No fallback to an unselected language is attempted. Both tracks must be clear fragmented MP4 with a single .mp4 initialization map and continuous .m4s segments. Both playlists must agree within 150 ms. In standard review the same five-minute limit applies per track, with a shared limit of 48 media segments plus two initialization files and 128 MiB total input. The app checks the track contents and presentation times, joins without re-encoding and requires both tracks before Save. Reordered frames, ambiguous audio groups and unsupported fragment layouts are rejected.

For a public static **.mpd** link choose **Download DASH for review**. WingShelf checks the manifest before requesting media. The supported profile uses one period, one AVC video and one AAC-LC audio representation, separate fragmented MP4 initialization files and numbered segments on the same HTTPS host. Use an explicit duration with a fixed segment duration or a finite, contiguous timeline starting at zero. Standard limits are 64 KiB for the manifest, five minutes, 48 media fragments across both tracks and 128 MiB of media input. Other profiles, byte ranges, BaseURL overrides and reordered frames are unsupported. Review the combined MP4 and its audio before saving.

For direct videos and converted MP4 files the device must identify video dimensions and duration and read samples from every audio and video track. Encrypted samples and audio-only files are rejected. Device format support varies. This inspection does not guarantee every frame will decode.

No nested playlists, automatic quality switching, live playlists, encryption, redirects inside playlists, sign-in or script execution. Only use media you have permission to save. Where the browser permits a file download, share that file or choose it from Files. The mixed Web capture page scanner continues to omit playlists.

## Interrupted video downloads

Build 919 checks incoming WebM and Matroska container headers, declared lengths, track containers and media block boundaries with a one-million-element scan limit. It also accepts the video/mkv alias. If the download is incomplete or the temporary copy changes after review, load a fresh preview. The app compares SHA-256 during import before publishing a new local catalog. The check works without a Content-Length header. A structurally valid stream can still be incomplete when its length is unknown. This check cannot guarantee playback or verify the origin of a file. Existing backup identification stays unchanged.

## Collect links

In build 911, share a text list or open Web capture and choose **Paste a list of links** with the address field empty. Paste up to 12 public HTTPS links, one per line, within 16,384 characters. Remove duplicates, headings and extra text. Optionally enter comma-separated tags. **Review links** validates the whole list locally. It opens the first link for review without fetching anything.

Check the host, request a preview and decide whether to save. Common tags are editable on each preview. Manually replacing a link clears its suggested metadata and edited tags. Unchanged common tags stay in place. **Skip this link** moves on without saving. Before leaving the batch, **Review skipped** brings those original links back in order, ahead of the current link. The destination folder stays selected. This discards unsaved edits and previews, so request a fresh preview before saving. **Close** discards all outstanding links, including skipped ones. Saved items stay in the chosen library. A shared list may include sensitive query strings. Review them before requesting a preview.

## Collect from one page

Build 912 offers **Select several** on a single HTML page with multiple media choices. Check up to 12 and choose **Review**. Review follows page order. Only the currently confirmed preview makes a request. The batch cannot expand again. A redirect always requires its own review. Page titles and descriptions remain suggestions.

**Choose folder** searches existing local folders. The chosen folder applies to the current item and remaining links in this review, including after a skip. Choose **No folder** to clear it. Closing the batch forgets the choice. Saving a duplicate does not refile the original. Open [Source websites](LIBRARY_INSIGHTS.md#source-websites) to revisit saved sources.

The HTML reader considers up to 15,000 tags, 1,500 media tags and 256 responsive candidates with at most 64 per attribute. It recognizes ordinary positive width and density hints. It does not evaluate layout, media queries or scripts. Complex or malformed markup may yield incomplete choices.

## Video link review

Starting with build 925 the Android page reader also considers up to 1,500 ordinary anchors ending in a supported video extension. It keeps at most 24 choices. Up to six later video candidates may replace image slots on crowded pages. The labels **Video link** and **Poster image** describe the source. Check the complete address including the query before loading. File checks still apply.

If a selected link redirects in single-page review, choose **Page links** to return to the last page without a network request. The mixed scanner excludes manifests, fragments and explicit byte ranges. Try a complete public file or share a permitted local file. A poster can be saved separately as an image.

## Supported sources

- Public HTTPS URLs on the default port. The app checks the host and resolved network addresses before each request. It does not use a browser login or WingShelf pairing credentials. Paste or share only addresses you want the device to request, including their query strings.
- [Supported image and video containers](MEDIA_HEALTH.md#formats) up to 128 MB. Media signatures are checked before import. A device codec may be unable to display a preview.
- A page preview examines up to 512 KiB of HTML for public image, video, source, Open Graph and Twitter media links. It offers up to 24 choices. After ordinary links, unused slots can show responsive image variants from HTML srcset attributes. Width and density labels are page claims. Check the full address before loading, then verify the downloaded file. The app does not execute page scripts or automatically follow links.
- A page protected by a login, a dynamic site, an unsupported format or a larger video may require downloading the file in the browser first. Use **Add media → Choose files** to select a downloaded file.

## Optional browser extension

The Android share target works without an extension. [WingShelf Web Capture](../apps/browser-capture/) is a separate experimental Manifest V3 extension supplied as source. It is not included in the APK or published in a browser store. For developer testing, load the folder as an unpacked extension in a compatible browser or load its manifest as a temporary extension.

Open the extension on a public HTTPS page. Choose **Type** and a minimum **Long edge** in pixels. Unknown dimensions appear only under **Any size**. Capture 0.10.6 shows up to twelve cards per page. Tap a thumbnail to select it or **View** to enlarge it and inspect the address. Previews use already decoded images, video frames or an already loaded matching poster when canvas access permits. **No preview** often means cross-origin protection. No remote thumbnails are requested.

### Capture 0.10.9 candidate (unsigned)

Select one or more cards, check the addresses and use **Share link** or **Share selection**. Pick WingShelf in Android. One address travels as a URL, multiple addresses as lines of text. Check the count before loading previews. Only the destination app can confirm a save. Canceling keeps the selection while the popup remains open.

**Copy links** also works when native sharing is unavailable. Paste into Web capture. **Try opening directly** retains the optional page description and app link for browsers that support it. Firefox may remain in the popup. Never assume a link was imported or automatically send it twice.

A video card is a candidate. A poster can stand in for a missing frame only when an already decoded matching image is readable in the page. Play the video and scan again to try for a frame. A missing frame says nothing about file availability. Explicit playlist and segment types are excluded even when their paths look like MP4 files. If a complete file cannot be fetched independently, use an authorized saved file via Android Downloads.

### Capture 0.10.8 (parked, unsigned)

Open a public HTTPS page or a directly displayed image or video. A matching media document and browser element now produce one selectable file even without a filename extension. Check the type, size and destination in WingShelf before saving. A link alone does not establish that the server offers a complete download.

HTTP, local addresses, custom ports, credentials and streaming manifests give an unsupported-page message. A changed page or tab requires a new scan. If Firefox cannot provide a scan, retry or share a permitted saved file from Android. A failed refresh clears the previous selection to avoid sending stale links.

### Capture 0.10.7 (signed, unlisted)

Choose **Pick on page** for a fresh list. Tap visible media to select or deselect up to 12 links. Scroll, move the controls with the arrow or undo the last selection. On a keyboard use Left or Right to highlight visible images and videos, Enter to toggle and Escape to cancel. Navigation, Cancel and the three-minute timeout end the session. The picker is limited to the top document. Some sites with their own scrolling containers or overlays may require the grid.

1. Use **Share link** or **Share selection** when offered. Choose WingShelf. One URL is shared as a URL and a batch as plain text, one HTTPS link per line. These actions send addresses only. Check the destination and count before saving. A browser can [omit share text](https://bugzilla.mozilla.org/show_bug.cgi?id=2077771).
2. **Send to WingShelf** opens a direct link from a user tap. Android may ask you to choose an app. Use only WingShelf. Browser behavior varies, including past [deep-link problems](https://bugzilla.mozilla.org/show_bug.cgi?id=1974569). There is no automatic retry or second send.
3. **Copy links** is the fallback for Web capture → **Paste a list of links**. A denied clipboard request reveals selectable text. Keep links containing private details out of the clipboard. A text batch over 16,384 characters must be split.

On a normal image try Firefox’s own long-press **Share image** without the extension. Android Files can also share downloaded media you are allowed to use. These are Android file grants. They do not establish [Web Share](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/share) file support. Firefox Android lacks [extension context menus](https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/menus).

The popup can offer **Select post links** for metadata matches within current filters. Check all addresses. On Instagram only the current post code is considered for embedded JSON, with an explicit public owner flag. A video player can exist without a usable file. [Implementation notes and device checks](CAPTURE_HANDOFF.md).

Video candidates include video elements, source children, direct file links and selected media metadata. **Alt** means a different source from the playing one. It is never automatically picked. Re-scan after a dynamic post loads. A blob or embedded stream can be detected even when there is no importable file. For those posts use a permitted saved file or share the public page for review. No stream reconstruction or authentication transfer is attempted.

- **Scroll & collect** advances the active page by most of one screen. Scrolling can trigger the site's normal lazy loading. Choose **Scan again** if it takes longer. The popup retains up to 80 distinct media links from the same page and the page address itself. Closing it clears the list.
- Select up to 12 links across filters. **Select this page** fills the remaining slots from the current grid page. At capacity up to twelve video links can displace unselected image results. Review every selected title and URL, including query strings, and the shared source path. You can include the page description. Very long URLs may require smaller batches.
- **Open in WingShelf** requests the same custom scheme as the picker. Use a build supporting batch review. Older versions may receive only the first link. Choose the local destination when prompted. Each link needs its own **Load preview** and **Save to**. **Skip this link** advances without saving. **Retry preview** repeats a failed request. **Cancel** while loading or closing the sheet ends the remaining batch. Already saved files remain.
- If the browser does not open the app, select one link and use **Share link** where available, or copy the URL into Web capture. Older Android builds accept a single text link. For a downloaded file, use Android file sharing instead.

The page can suggest untrusted metadata. After loading a public HTML page and choosing media, **Review page metadata** shows available Open Graph or Twitter titles, page descriptions and the actual page URL without query or fragment. **Use suggestions** edits the preview only. Check each field before saving. The existing metadata inspector compares embedded values from a local original separately. It does not contact the source site.

A direct HTTPS video must be a complete supported file. A video-only track can be silent. The extension has no separate audio retrieval, stream assembly, protected playback capture, browser cookie export or login bypass. The extension skips blob URLs. On HTTPS pages look for **DASH manifest** or **HLS manifest** under Video, select a permitted public link and choose Share → WingShelf. The app waits for explicit download and save actions. A label only describes the link. Login-only players require a permitted local export. Reddit and Instagram compatibility is unverified. Screenshots are outside this build.

The [Firefox consent declaration](https://extensionworkshop.com/documentation/develop/firefox-builtin-data-consent/) covers the selected website addresses and content sent outside the browser by the user. It does not grant background host access. Only share sources you have permission to use. No telemetry is included.

## Firefox update options

Capture 0.10.5 through 0.10.7 have no custom update URL. Keep the existing extension installed and open a newer **Mozilla-signed** XPI with the same ID through **Settings → Install Extension from File**. If hidden, go to **Settings → About Firefox** and tap the logo five times. Check the resulting version in Extensions. See [Mozilla’s Android instructions](https://extensionworkshop.com/documentation/publish/install-self-distributed/).

For a future opt-in distribution change, ship a manually installed signed bridge version above 0.10.7 retaining `capture@wingshelf.invalid`. Set [browser_specific_settings.gecko.update_url](https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/manifest.json/browser_specific_settings) to a durable HTTPS JSON address. Keep `gecko_android: {}`. Installed builds use their own update URL, so publishing JSON alone cannot migrate them.

Follow [Mozilla’s update manifest](https://extensionworkshop.com/documentation/manage/updating-your-extension/). Under `addons`, use the exact ID as key. Each `updates` entry supplies a higher `version`, a version-specific HTTPS `update_link` and preferably `update_hash` set to `sha256:` plus the lowercase digest of the **signed** XPI. Review and test first, sign for self-distribution, verify identity, permissions and bytes, make the signed file available and verify its download before updating JSON. Preserve older URLs. Hashing complements Firefox signature verification.

[Mozilla’s Android add-on manager](https://github.com/mozilla-firefox/firefox/blob/main/mobile/android/android-components/components/feature/addons/src/main/java/mozilla/components/feature/addons/AddonManager.kt) registers installed extensions for updates and delegates supported updates to the runtime. This does not establish automatic delivery of a self-hosted feed on a particular Android version. Test a signed bridge and successor on Firefox Android before relying on it. Public GitHub hosting would expose the manifest and signed package to anyone even without an AMO listing. Private authenticated downloads may fail unattended. Never embed credentials in the URL. Keep private manual delivery until hosting is explicitly decided.

## Developer checks

Run from the repository root with Node, Python 3.12 and Playwright with Chromium installed. Set CHROMIUM to a browser executable if needed. Use a new output path outside the checkout.

```sh
node --test plugins/mobile-connect/viewer/test/browser-capture.test.mjs
python apps/browser-capture/test_popup.py
# With Firefox, Chromium and Pillow installed
python apps/browser-capture/test_gallery.py
python apps/browser-capture/package_xpi.py ../capture-test.xpi
```

The local build produces an unsigned XPI with five runtime files. Normal Firefox Android distribution requires [Mozilla signing](https://extensionworkshop.com/documentation/publish/signing-and-distribution-overview/) and a separate [installation check](https://extensionworkshop.com/documentation/publish/install-self-distributed/). Do not upload it without separate authorization.

Mozilla approved and signed WingShelf Capture 0.10.5 for self-distribution. There is no public store listing. The four non-manifest runtime files matched byte for byte and the parsed manifest and permissions were unchanged. File hashes and the CMS signature were checked, without independently validating the Mozilla root chain. The signed XPI has SHA-256 `8d6a45859b1a980a5f2b781dd93ee68d65a91514e802b5976abce1d61e19e645`. It remains separate from the five Android and Connect release files.

With Playwright Firefox installed, run the same popup scenario using `CAPTURE_BROWSER=firefox python apps/browser-capture/test_popup.py`. Both engines use synthetic tab and share APIs. Verify the actual Firefox Android action, scrolling, intent delivery and Share fallback on the target device.

## Capture 0.10.5 compatibility

The self-distributed 0.10.5 extension uses the same capture intent as build 917. The receiving app accepts up to 12 selected links with matching titles, source and optional description. The device test parses a two-link intent generated by the extension and checks its destination and review fields without contacting a website. This protocol needs no extension update. Launching the app from Firefox Android still depends on browser and system handling of external intents. Android Share remains available separately.

## Evidence and remaining checks

The host suites cover candidate extraction, address restrictions, bounded downloads, cancellation, truncated input, link encoding and extension permissions. The Android scenario opens both share intents, checks the review screen and cancels without adding media. It uses a reserved example address. Test a real public page, the extension handoff, redirects, file previews and duplicate handling on the target browser and phone before relying on site-specific behavior.

### From a shared URL to a local file

A selected link is a candidate. Once WingShelf receives it, **Load preview**
requests the file without browser credentials. A successful response is staged
on disk and checked before **Save to …** becomes available. A missing thumbnail
does not prevent saving a validated file. Only a completed save adds a local
copy. Changing the link discards the staged file.

For ordinary complete downloads the reader accepts `application/mp4` as
MP4 and `binary/octet-stream` as unspecified binary, alongside the existing
`video/mp4` and `application/octet-stream`. Filename extensions do not establish
file type. Signature, top-level box lengths, movie index and data checks still
apply. HTTP 206, Content-Range, known playlists and segment URLs are refused.
Redirects require another user decision. The default limit is 128 MiB. See the explicit large-file and extended stream options above.

If a link fails, retry it or, if permitted and offered by Firefox, download
the original and use **Choose a downloaded file**. The system file picker
opens the normal local import review. This leaves the remaining link batch
and does not carry its suggested metadata or folder into the file import.
Alternatively share the actual file from Downloads. Sharing a page address
does not grant access to the video. A blocked request does not establish
whether the site has an accessible original.

### Controlled transport check

Run only on an empty disposable emulator. From the repository root, run
`python3 scripts/ci/video_fixture.py > ./wingshelf-public-cert.txt` in
a private test workspace (use a new path). The server binds only to loopback
and creates a temporary one-day test certificate. Only its public portion
goes to the instrumentation process. With debug and androidTest APKs installed:

```sh
adb reverse tcp:18343 tcp:18343
adb shell am instrument -w -r -e class de.eaglemobile.viewer.VideoTransferTest \
  -e fixtureCert "$(cat ./wingshelf-public-cert.txt)" \
  de.eaglemobile.viewer.test/androidx.test.runner.AndroidJUnitRunner
adb reverse --remove tcp:18343
```

Stop the server and discard the disposable emulator. The test substitutes
the connection to the synthetic origin through the existing test transfer
hook. Android TLS hostname and certificate verification stay enabled. No
global trust configuration or production network rule is modified. It tests
the HTTPS response reader, review dialog, cancellation and save path. It
does not exercise public DNS, a Firefox add-on or a specific external site.

For an independent fallback control, use the same disposable emulator with
only the synthetic Video Lab library, or start with no libraries. The test
creates a temporary diagnostic MP4 in Downloads, shares an unreachable
example link, opens the system document picker from the failure screen,
checks the explicit destination review and verifies the imported bytes.
It removes the temporary Downloads entry. Discard the test library with the emulator.

```sh
adb shell am instrument -w -r -e class de.eaglemobile.viewer.VideoFilesTest -e disposable yes de.eaglemobile.viewer.test/androidx.test.runner.AndroidJUnitRunner
```

### Browser integration options

- Retain Firefox multi-selection. [Android extension downloads](https://raw.githubusercontent.com/mdn/browser-compat-data/main/webextensions/api/downloads.json)
  and [Web Share files](https://raw.githubusercontent.com/mdn/browser-compat-data/main/api/Navigator.json)
  cannot be assumed available. Native file share remains a separate path.
- Android [WebView DownloadListener](https://developer.android.com/reference/android/webkit/DownloadListener)
  reports a URL, MIME and other hints. [DownloadManager](https://developer.android.com/reference/android/app/DownloadManager.Request)
  makes another HTTP(S) request. This alone does not recover missing bytes or
  address session-bound pages. Never navigate arbitrary pages in the existing
  privileged library WebView.
- A separate, isolated GeckoView could surface [external responses](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/GeckoSession.ContentDelegate.html)
  with an optional [response stream](https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/WebResponse.html).
  This callback is for content the browser cannot handle. Inline playable
  videos need not trigger it. A future spike would need separate approval,
  an ephemeral profile, explicit download review, isolation from the app
  bridge, bounded cancellation and a browser security-update plan. No browser
  dependency, session export, headers copied from Firefox or stream assembly.
