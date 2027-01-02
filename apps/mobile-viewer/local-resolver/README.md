# Optional local page resolver for WingShelf Build 956

Private integration against a412c231204cb619cd5f8ac130cabf74d1ed37ed. This source module is compiled into the actual app. No automatic entry point, no new permissions, no changed release identifiers. Use the default APK for all normal distribution including 32-bit devices. An APK with native 64-bit libraries cannot install on a 32-bit-only device. The runtime guard supplements package selection. Do not replace the general updater payload with a specialized APK.

## How to connect the existing UI

* A shared page (ACTION_SEND text/plain or existing capture URI) is an untrusted proposal. Offer a separate page review button only for LocalResolver.supports(url). Never auto-resolve on intent, paste, restore or background resume. Do not route direct files or manifests through this module. Keep WebCapture.load (472–477) and its native WebVideo.stage / stageExtended choices unchanged.
* After explicit permission to inspect the displayed page, bind the current OfflineStore, current URL and dialog generation. Use LocalResolver.open(owner,url) once. On the existing IO executor call session.review(). Catch exceptions and display unavailable, without trying a broader engine. Reject stale results after library, URL, dialog or activity changes. On the main thread present Choice.page and Choice.mp4 as a proposed MP4 up to 8 MiB. Do not promise sound or playback. Never accept a URI from an intent as a resolved choice.
* After an explicit selection use tests/Bridge.java (compiled example outside app source sets) with the same Choice object. Dismiss the source sheet before opening the single-item WebCapture.review overload at line 124. Retain lifecycle ownership through the transition. The target item contains the exact MP4 and original page. Preview requires the normal Load action. The transfer rejects edits and consumes one choice, writing into MediaSheet.scratch only. WebCapture lines 493–520 validate the MIME, container and track and bind the preview digest. Explicit Save at 591–601 uses the existing destination and digest check. No catalogue writes in this module.
* On cancel, dismissal, lifecycle stop, rejection or library switch call session.close() immediately, also during an in-flight review. Preserve MediaSheet cleanup and never overwrite its dismissal handler. Discard stale UI callbacks. Delete failed scratch files via the existing owner. After any failed attempt start a fresh review manually. Keep only one session per active foreground sheet. Do not expose this option before these lifecycle hooks are wired and tested.
* Only the CC0 example profile https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html and matching strict MDN example pages with one MP4 stem are supported. No site extractor, user credentials, browser storage, protected/live streams, redirects or signed URLs. Instagram and RedGIFs remain disabled. Java owns both requests, resolves all addresses each time and binds the socket with TLS hostname checks. No Python transport, CLI, runtime package installation or automatic updates. The bundled wheel contains unused upstream tools. It is not a process sandbox.
* 64 KiB HTML, one MP4 response up to 8 MiB buffered in memory. Strict identity Content-Length and MIME. 90 s session including user decision, DNS up to 8 s and socket deadline 12 s. The 15 s review token includes page fetch and lazy Python startup. One parser worker with one waiting slot. Cancellation closes the active socket and rejects late results. Interpreter startup and system DNS can finish after cancellation. Python remains resident until process exit.

## Reproduce offline builds

Use Gradle 8.9, JDK 17, SDK 35, Build Tools 35.0.0 and the ordinary cached app dependencies. For optional builds install Python 3.13 on the build host. Prepare a dedicated Maven directory containing exactly the paths in chaquopy.sha256 from https://repo.maven.apache.org/maven2/ with SHA-256 validation. Use the official pure Python yt-dlp 2026.12.12 wheel from PyPI. Absolute paths are required. No engine distribution inside this patch.

From apps/mobile-viewer, first capture the unmodified assembleRelease APK as base.apk in a separate evidence folder. Apply the patch and use the following commands. Save each app/build/outputs/apk/release/app-release-unsigned.apk as off.apk or the selected ABI name plus .apk.

    gradle --offline :app:assembleRelease
    gradle --offline :app:assembleRelease -PwingShelfResolver=arm64-v8a -PresolverRepository=/absolute/pins -Pwheel=/absolute/yt_dlp.whl

Repeat with x86_64 and both. Run the Java checks immediately after an enabled build. Use an empty temporary directory for classes.

    cp=app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes:$ANDROID_HOME/platforms/android-35/android.jar
    javac --release 8 -cp "$cp" -d "$tmp" local-resolver/tests/*.java
    java -ea -cp "$cp:$tmp" de.eaglemobile.viewer.Policy
    cd local-resolver
    python3.13 -I -S test_parser.py /absolute/yt_dlp.whl
    python3 verify.py /absolute/yt_dlp.whl /absolute/results/*.apk

## Acceptance still required

Earlier separate Android lab https://github.com/Tintos-ui/WingShelf/actions/runs/53288604104/job/165027627145 exercised API 37 x86_64 with 16 KiB pages, the MDN example and project DASH. Its synthetic DASH path is intentionally absent here. Use native streams in the app. Repeat on the integrated build after connecting the UI, including denied URLs, app background, cancel during connection, library switch, no entry before Save, saved file reopen, native MP4/HLS/DASH regressions and off-mode fallback. No integrated device or physical arm64 result yet.
