# API 37 evidence for build 955

The two mandatory jobs each boot an independent disposable A56-profile emulator.
Both keep the 35-minute job limit. Step limits reserve time for the existing
always-run artifact uploads. A cancellation, failed control or missing artifact
blocks handover. No retry or transfer of app data between runners is allowed.

| Job | Required setup and continuity | Evidence |
| --- | --- | --- |
| Android host tests and build | Build normal debug and release artifacts first. Use a detached worktree of the exact event commit for the opt-in instrumented build. Run the video, picker, USB and Firefox controls, including one continuous process across cold and warm image imports. | android-verification/test-lab-results/device |
| Android 17 | Keep Stable and development upgrade seeds and the entire public predecessor → upgraded live → disconnected → standalone → backup chain on one emulator. | device-37 |

The independent audit checks both displays, control commit and PID continuity,
plus all original URI, hash, model boundary, screenshot, upgrade and marker
requirements. Never merge evidence from separate workflow runs.

The boundary follows an existing uninstall and broadcast drain. In device job
164908181165 the isolated controls occupied roughly 6 minutes before seeding.
The stateful chain took around 14 minutes 19 seconds. Those are observations
from a single host, not a runtime guarantee. Runner variation was substantial:
standaloneOffline took 376.752 seconds there and 508.448 seconds in job
164917310054. Job 164943116274 exceeded 35 minutes. Its missing logs cannot
establish which operation was in progress at cancellation.
