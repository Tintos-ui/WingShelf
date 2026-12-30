# Viewer browser tests

Run `python plugins/mobile-connect/viewer/test/browser/lab.py` from a full
Git checkout with Node, Python, Google Chrome, Playwright and Pillow. Use the
versions in the browser job of `.github/workflows/test-lab.yml`. An explicit
`CHROMIUM_PATH` is supported for a browser with H.264 playback.

The suite starts its own read-only, paired Virtual Eagle instance. Android
status, organization data, tag suggestions and native edit acknowledgements
are simulated. The media, catalog, queries, thumbnails and trash responses
come from the plugin. Every scenario gets clean browser storage. The
versioned scripts in this directory document earlier UI revisions. Current
CI uses the migrated scenarios in `lab.py`.

## Visual review

The 411 × 891 and 891 × 411 viewports exercise the gallery and Tag Manager in the two orientations of the reference phone. The reference
comes from the pinned Git object in `BASELINE`. Both sides render in separate
contexts on the same runner, using the same browser and synthetic dataset.
Animated gallery previews are switched to stills using the viewer's own
preferences. Playback is tested separately.

Inspect reference, candidate and diff PNGs in the browser artifact. Magenta
indicates a channel difference greater than 12. More than 0.1% changed
pixels fails the comparison. A separate control moves the toolbar by 36 CSS
pixels and must exceed the same limit. Missing references are errors.
No test writes a new reference. For an intentional redesign, review the
diffs first and change the pinned commit in a reviewable follow-up commit
pointing to the accepted UI revision. Never point it at a moving branch.

The JSON traces include only test steps, HTTP status codes and endpoint
names. Network captures would contain the short-lived pairing cookie and
are intentionally excluded from artifacts. Browser emulation does not
verify Android's WebView bridge, device codecs or soft keyboard behavior.
