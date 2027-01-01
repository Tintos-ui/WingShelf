# Capture 0.10.7 handoff review

The 0.10.6 device report confirmed direct image picking and native Firefox image sharing on an ordinary page. The extension handoff did not open WingShelf and the Instagram page did not offer the same native image menu. Video availability and browser file sharing remain separate questions.

## Scope and prior art

Independent implementation, no third-party code or assets included. The extension retains activeTab and scripting. No background requests, login state, header modification, response inspection or local-server access. The direct media address still has to work as an independent public request in WingShelf. No claim of compatibility with live Instagram or RedGIFs.

- [Local Social Media Archiver 0.2.10](https://github.com/d-degtyar/Local-Social-Media-Archiver/tree/fe33f6c1db02d76cb6e42a496acb17902e40cb47/chrome-extension) (MIT) is the primary workflow reference. Its collector correlates the post code with page JSON, preserves slide order and sends a deduplicated result to a desktop workflow. Here the active document provides at most 24 JSON blocks, 524,288 characters per block, 1,048,576 characters in total and 3,000 visited objects. No site APIs or desktop Eagle writes. Up to 20 metadata links can enter review. Send up to 12 at once. A missing public flag excludes inline Instagram post data. A public flag alone cannot prove download rights.
- [TheKonka 2.5.2](https://github.com/TheKonka/instagram-download-browser-extension/tree/02376124afa0f35461368a4562ba8c322c313311) and [Instagram Downloader 6.0.8](https://github.com/hoaianle/Instagram-Downloader/tree/0b3bb5618b9ed635188c532bd54e8b477134c0f7) (MIT) separate post and reel cases. Browser support on desktop does not qualify an Android handoff. Avoid private application internals and requests requiring a session.
- [RedGIFs Downloader 1.0](https://github.com/luser/redgifs-downloader-browser-extension/tree/d48ed9a75fa2125d48999a77232ecba7f5729403) (MIT, February 2026) locates a player. Only an actual direct source from a visible player can receive watch-page priority here. No filename inference from posters. The public API documentation could not be verified. No API dependency.
- [Media Downloader Unleashed 4.3.6](https://github.com/helloyanis/media-downloader-unleashed/tree/71f719390d715101f65588960e7ffdae8f4ad69a) (MIT) uses broad host and network permissions. Observing requests would require a separate decision about webRequest and permissions for both origins and delivery hosts. This build does not request them. [Firefox Instagram Download](https://github.com/aisloperator/firefox-instagram-download/tree/71f1c57459f8285ac9fc899287eaa2768429e586) had no verified reuse license and was excluded.

## Acceptance

Run test_gallery.py and test_popup.py in apps/browser-capture using Python Playwright, Pillow, Firefox and Chromium. The HTTPS routes are intercepted synthetic fixtures. Tests expose the shadow root for assertions and simulate the extension bridge, clipboard and share targets. The controlled mixed page contains two images, a poster, an extensionless video source and a redirect to the repository's synthetic MP4. A simulated response cannot establish actual browser-to-Android dispatch.

For a future signed device run record Firefox and Android versions, the receiving package de.eaglemobile.viewer and four independent observations per row. Never infer a later stage from an earlier one.

| Route | Correct selection | App opened | Correct review count and kind | Confirmed local import |
| --- | --- | --- | --- | --- |
| Firefox native image share on ordinary page, prior report | Yes | Reported working | Unrecorded | Unrecorded |
| Picker Share with two images and a video link | Synthetic only | Pending | Pending | Pending |
| Picker direct link with the same three | Synthetic only | Pending | Pending | Pending |
| Android Files, two synthetic images | Pending | Pending | Pending | Pending |

Use a disposable local library. Check the destination before and after restart, compare original bytes and repeat with cancellation. [Android receiving contracts](https://developer.android.com/develop/ui/compose/sharing/receive) cover both a new activity and an already running activity. Instrumentation exercises the receiver directly. It cannot certify Firefox dispatch. See also [Firefox file share support](https://bugzilla.mozilla.org/show_bug.cgi?id=1635700) and [Android report](https://bugzilla.mozilla.org/show_bug.cgi?id=1794931).

## Android follow-up and 0.10.8

Firefox Android 153 on the API 37 emulator accepted the signed 0.10.7 package. On a local HTTP fixture the collector rejected the URL and the popup incorrectly reported a page change. The separate [native sharing run](https://github.com/Tintos-ui/WingShelf/actions/runs/52962628617) exercised Firefox image sharing, Files and ordered Web Share links. Those controls do not establish an installed-extension video import.

0.10.8 separates unsupported addresses, failed injection and actual navigation. The popup and gallery tests exercise synthetic HTTPS documents with the extension API bridged in Playwright. The gallery checks direct image selection and mixed image/video ordering. The Node tests cover a standalone MP4, mismatched MIME, protected video and picker navigation. A signed Android run is still required. No new permissions, signing or update host.

## 0.10.9 mobile delivery checks

In Firefox Android 153 on API 37 with signed 0.10.7, the popup app link stayed in the popup in a single-video trial. Share link opened Android and the exact HTTPS address arrived in WingShelf. The isolated test hostname was available only in Firefox. The app could not fetch it. Browser playback also reported a decoder error following HTTP 206. Neither establishes that a public MP4 is broken.

The [Web Share API](https://developer.mozilla.org/en-US/docs/Web/API/Navigator/share) can report handoff to a target on Android. The extension cannot verify which target or a subsequent save. [Android receiving intents](https://developer.android.com/training/sharing/receive) distinguish shared text from shared file URIs. No downloads, host access or Web Share file support is required.

The hosted emulator uses two controls from a loopback fixture page without an installed extension. One anchor uses the real capture encoder. A separate Share link button calls navigator.share with a single HTTPS URL. Each targets a different pinned synthetic project MP4. Verify the exact address, an unchanged catalog during review, one new item after Save and matching original bytes. The separate multiline sharing control checks order. Normal Firefox installation of a signed successor and physical acceptance remain separate.
