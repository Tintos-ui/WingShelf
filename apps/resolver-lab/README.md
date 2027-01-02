# Private WingShelf resolver lab

Isolated application rooted at apps/resolver-lab on 05dd042cc91cabda39231299f7f4d18f7c9873b8. There is no launcher, exported resolver, catalog, account, permission or public release. This is a callable worker plus instrumentation, **not** a user-facing downloader. Only the two exact public project fixture URLs below are accepted after explicit selection. A verified local replay makes the lab offline and deterministic. Neither a page nor any media segment is requested by the resolver.

- https://raw.githubusercontent.com/Tintos-ui/WingShelf/f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/count.m3u8
- https://raw.githubusercontent.com/Tintos-ui/WingShelf/f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/count.mpd

## Reproduce
Use JDK 17, Android SDK platform 35 and Build Tools 35.0.0, Gradle 8.9, AGP 8.7.3, Python 3.13 on PATH, a disposable lab checkout. Download only yt_dlp-2026.12.12-py3-none-any.whl from https://pypi.org/project/yt-dlp/2026.12.12/#files and set WHEEL to the absolute path. Wheel SHA-256 76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974. Gradle verifies this before extraction. The test environment used a pre-fetched local Maven Central mirror for the Chaquopy packages. The optional resolverRepository property points only at the local Maven directory. Compare Chaquopy artifacts with the supplied inventory. No pip installs or runtime updates. Run from apps/resolver-lab:

    python3.13 -I -S tests/test_resolver.py "$WHEEL"
    javac -d build/probe tests/Tracks.java ../mobile-viewer/app/src/main/java/de/eaglemobile/viewer/ClearFragments.java
    java -cp build/probe de.eaglemobile.viewer.Tracks
    mkdir -p evidence
    for abi in arm64-v8a x86_64; do
        ../mobile-viewer/gradlew -p "$PWD" --max-workers=2 -Pabi="$abi" -Pwheel="$WHEEL" clean assembleDebug assembleDebugAndroidTest || exit 1
        cp build/outputs/apk/debug/*.apk "evidence/$abi.apk"
        cp build/outputs/apk/androidTest/debug/*.apk "evidence/$abi-test.apk"
    done
    python3.13 -I tests/check_apk.py "$WHEEL" evidence/arm64-v8a.apk evidence/x86_64.apk

The tests compare the contents of the installed-in-APK Python archive with every yt_dlp package file in the verified wheel. A fresh debug signing key can change APK digests. The device gate below has **not** run. No emulator, KVM, ADB, arm64 device or API 37 SDK was available locally. Static checks inspect ELF64 PT_LOAD alignment/congruence for every packaged .so including Chaquopy nested archives, ZIP 16 KB alignment and debug signatures. This does not prove runtime loading, imports, Java/Python conversion or execution.

## CI device gate
On a dedicated disposable API 37 Android test target with 16 KB pages and matching ABI, with no previous lab installation, run the following once per ABI. Use x86_64 for an emulator when the correct image is available and arm64-v8a on an appropriate lab device. Never substitute a user's phone. Use a fresh device snapshot. A 4 KB emulator cannot pass this specific gate.

    set -euo pipefail
    test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 37
    test "$(adb shell getconf PAGE_SIZE | tr -d '\r')" = 16384
    abi="$(adb shell getprop ro.product.cpu.abi | tr -d '\r')"
    case "$abi" in arm64-v8a|x86_64) ;; *) exit 1;; esac
    adb install "evidence/$abi.apk"
    adb install "evidence/$abi-test.apk"
    timeout 90 adb shell am instrument -w -r lab.resolver.test/de.eaglemobile.viewer.ResolverTest | tee evidence/instrument.txt
    grep -F 'review=PASS resolver and joined AVC/AAC' evidence/instrument.txt
    grep -F 'INSTRUMENTATION_CODE: -1' evidence/instrument.txt

The instrumentation asserts API, page size and no INTERNET permission. It checks cancellation, missing consent and query rejection, then both metadata results and a **separate** local mux test. The test APK stages the two original Java classes ClearFragments and SplitTrackJoin from the clean .53 module, using Media3 1.8.0 and Android MediaMuxer. Six project-owned synthetic .m4s parts are confined to androidTest. The host inspected 96 AVC samples and 376 AAC samples with the same ClearFragments. Only the device can exercise MediaExtractorCompat and MediaMuxer. Check player playback, sound and duration separately before user acceptance.

## Adapter contract for the development owner
A future WebCapture.load action may call Resolver.review on a background thread only after explicit consent. Create one Token per job, cancel on close, invalidation and library/navigation changes, discard stale callbacks. The call has a 15-second elapsed deadline including interpreter initialization. A single worker rejects competing submissions. The caller polls at 50 ms; interruption and Python checks are cooperative, so a stuck native call is not forcibly stopped. There is no CLI, URL fetcher, plugin loader invocation, output path, session transfer or arbitrary option surface. The worker reads at most 64 KiB and both builds pin exact URL, manifest digest and supported format structure. HLS returns unknown audio until verified. DASH returns the one paired AVC/AAC choice with resolution, codec and sample rate. The fixture duration is verified before returning the constant eight seconds. The private yt-dlp parser methods are version-sensitive. Requalify on any pin change.

Adapt the typed choice to WebCapture.showChoices (WebCapture.java:308+) in a separate future patch. Keep the selected URL, manifest digest, expiry and library revision in an in-memory handle; do not accept executable options, headers or alternate destinations. Require a second explicit preview before native fetching, recheck bytes, and run existing WebVideo.stage (WebVideo.java:79+) through DashVod.pull or HlsVod.pull and SplitTrackJoin.join or StreamMux.convert. Enforce existing aggregate limits, verification of all samples, advertised audio and duration, and preview digest before any further explicit Save. Keep cancellation cleanup and library revision checks on Save. No changes to any of those files here.

The lab tests embedded parsing only. It does not yet resolve public site URLs, establish website support, transfer credentials or bypass restrictions. For the next milestone, use a controlled first-party post fixture with multiple public renditions and a trusted identity binding, strict network policy and explicit review before selecting a rendition. Test Instagram's existing desktop archive-to-file route separately from a pasted public RedGIFs link. Browser session dependent posts stay outside this adapter. Never infer identity from resource timing or same duration.

## Licensing and size
Chaquopy Gradle/runtime 17.2.0 (MIT, https://chaquo.com/chaquopy/doc/current/versions.html), Chaquopy CPython target 3.13.16-0, pure Python yt-dlp 2026.12.12 wheel (Unlicense). Notices for these three are in src/main/assets/licenses. No Seal, GPL wrapper, PyInstaller distribution, FFmpeg binary or Archiver code. The lab is private source only. Before distribution complete the notices review for transitive runtime components (including OpenSSL, SQLite, bundled certificate data and stdlib licenses). The asset measurements are debug APK results versus a 5,599-byte empty standalone control (same minimal manifest, AGP, compile/target and ABI, no resolver or Python). They are not the marginal size of a merged production WingShelf APK. Instrumentation dependencies are measured separately.

## Explicit network integration test (isolated CI only)

The original offline tests run first. tests/device.sh also drives tests/https_review.py on the CI host. Only that harness accesses HTTPS. No new permissions, Android shell network access, exported component, stored files on the runner, arbitrary input, or login required. It accepts one immutable public WingShelf DASH URL. It checks all returned IPv4 addresses against the GitHub raw host pool before each request, connects to a checked numeric IP with hostname verification and SNI, prohibits redirects and encodings, and checks pinned lengths and digests. A DNS change or network failure must fail this phase. Timeout 150 s overall, 8 s per socket operation, 7 GETs, 66,095 response body bytes maximum.

Android gets the selected URL and exact response via instrumentation. Embedded yt-dlp invokes its MPD URL extractor using a single-response adapter without networking. A script simulates a separate preview choice only after matching Android's sole reviewed format and digest. Only then does the harness fetch six fragments. The harness streams exactly 64,224 track bytes via stdin to a fixed cache file of the disposable debug APK. Both the test and its driver clean up that file. A second instrumentation session checks the choice, re-resolves the immutable MPD, validates the two assembled track hashes, cancels one join, completes another, reopens, counts and discards. It has no catalog or Save path. Device-side HTTPS, general website resolution, UI, playback and ARM execution are out of scope for this test. Use a dedicated CI emulator only.

## Optional native Android fixture run

The final section of tests/device.sh builds an additional debug-only target with -PnativeFixture=true. This variant requests exactly INTERNET. No other permission is granted. The prior permissionless APK and driver tests remain independent. This test never uses the driver's media. Android opens the project test HTML via direct TLS. GitHub raw serves source as text, so this is a hash-pinned HTML source fixture for CaptureSource.videoPage, not a live third-party player. It offers a single project-owned immutable DASH URL. The Android transport accepts only that page, MPD and six digest-pinned fragments. Each request validates all resolved addresses and connects to an approved public GitHub IP with the original TLS hostname. No redirects, login, cookies, alternate ports, proxy, or Python download API. The 90-second session limit includes user decisions in this test. Only public static clear AVC/AAC is exercised.

The scripted instrumentation first cancels after metadata. A fresh session stages via the original WebVideo.stage, checks the preview digest, refuses Save without confirmation and calls the original LocalLibrary.add with size and digest. It reopens the saved original in the isolated library, verifies the digest, video and audio, then removes only its generated test directory. Test choices simulate user interaction. The app has no launcher or general website mode. No production feature is enabled.

### Public CC0 route

The optional network test also accepts explicitly selected HTTPS URLs on interactive-examples.mdn.mozilla.net. Only /pages/tabbed/<slug>.html and /media/cc0-videos/<slug>.mp4 are eligible. No query, userinfo, fragments, custom ports, redirects or arbitrary hosts. A page must contain one inert HTML editor example with one video, one MP4 and no unrelated alternate. The parser does not render scripts or read a session. Only validated paths reach yt-dlp's offline HTML5 format parser. Direct MP4 review makes zero requests until preview. A page makes one metadata request before preview. At most one additional 8 MiB MP4 with identity encoding and fixed length is accepted. The original DASH route remains separately pinned. Review never writes to the library. Preview and Save are separate decisions.

The on-device regression uses https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html and its CC0 flower MP4. Exact media hashes appear only in that regression. The MP4 contains a silent AAC track. An external demo change or outage can fail this live test. The test does not establish arbitrary site support. Instagram and RedGIFs are excluded. The resolver uses a bounded adapter within the app process, not OS isolation of Python.
