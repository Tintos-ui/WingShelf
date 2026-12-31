# Android browser preflight

Only the lab/firefox-android branch runs this extra job. It requires a fresh
hosted API 37 emulator, the pinned Firefox release APK from Mozilla and an
empty WingShelf debug install. No XPI, signing material, stored user session
or media library belongs in this job. Browser launch and Android Files share
are separate controls. The Files control uses the Downloads UI, verifies the
review count and looks for the imported fixture bytes under app-private storage
on this disposable debug device only.

For the desktop control run `python scripts/spikes/fixture_https.py` with
Playwright, Firefox, Chromium and OpenSSL. The test routes a reserved example
host to a transient loopback HTTPS server through a certificate-checking test
client. It exposes the picker shadow tree for assertions in that document only.
It checks the ordered deep link and the complete test MP4 separately.

## Remaining device test

Use a private disposable Android test device or authorized private runner for
the **signed** capture@wingshelf.invalid XPI. Keep it out of public Actions.
Follow [Mozilla's file installation instructions](https://extensionworkshop.com/documentation/publish/install-self-distributed/).
No developer signature override. Record Android and Firefox builds, extension
version and the Firefox setting for opening external apps.

The production picker excludes localhost and custom ports. The receiver
additionally rejects private addresses. Local routing used in the desktop
control cannot prove a production download. A real run needs an approved,
publicly routable HTTPS fixture on port 443 with the same two synthetic JPEGs
and complete H.264 MP4. Never change DNS, trust, link or address checks to
pass this test.

1. In Firefox long-press the synthetic coast image and share to WingShelf.
   Record the actual contract received and review result separately.
2. With the app stopped, choose Pick on page and tap coast, mountain and clip.
   Check the three markers, then tap Send once. Record whether Android offers
   or opens de.eaglemobile.viewer. Record any external-app prompt.
3. Verify three original URLs, order and review destination. Confirm import
   to an empty on-device library and compare the three originals by hash.
4. Repeat with the app running and a second empty test library. Check that
   the first library stays unchanged. Score selection, launch, staging and
   import separately. Test Share selection independently for text loss.

The separate Firefox native control serves a fixed JPEG and generated PNG
over an emulator-only HTTP loopback connection via adb reverse. This tests
long-press Share image, not Web Capture or a web URL import. It checks the
receiving process cold and warm. Both controls resolve the active snapshot
in a single disposable local library and hash the referenced originals.

The final control opens ordinary HTML in Firefox. It uses the extension's
unmodified encoder in Node to generate a static link and separately tests a
page button calling navigator.share with three newline-separated test URLs.
The loopback page never receives extension privileges. Reserved example
destinations are only inspected in review, never downloaded. This separates
browser transport from the signed add-on and public file retrieval.
