# Manual label regression for 954 → 955

Dedicated debug upgrade with synthetic identifiers. Not a signed-release test.
This pair requires two distinct installations. Keep it outside single-install suites.

Compile PeopleUpgradeTest.java as a separate androidTest source under
de/eaglemobile/viewer with 955. Use a fresh disposable API 37 emulator and
the same test signing identity throughout. Install the debug app from
9ced678ceab67428c5ea52f4b5b0061ccdb299c1 and the instrumentation APK.
Run PeopleUpgradeTest#oldLabels. Update the target app in place with
adb install -r using 05dd042cc91cabda39231299f7f4d18f7c9873b8. Verify both
installed APK hashes and unchanged UID and first install instant. Run
PeopleUpgradeTest#newLabels. Require a successful result for both tests.
The original test was named PhaseTest and used the same two methods.
The actual gallery flow is independently covered in DeviceLabTest.
