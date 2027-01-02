set -euo pipefail
cd "$(dirname "$0")"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
bt="$ANDROID_HOME/build-tools/35.0.0"
mkdir -p classes dex
javac --release 8 -encoding UTF-8 -cp "$sdk" -d classes EntryActivity.java EntryCheck.java EntryRun.java
"$bt/d8" --lib "$sdk" --min-api 31 --output dex $(find classes -name '*.class')
"$bt/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -o test.apk
(cd dex && jar uf ../test.apk classes.dex)
keytool -genkeypair -keystore temporary.p12 -storepass android -alias ci -keyalg RSA -validity 1 -dname CN=Emulator
"$bt/apksigner" sign --ks temporary.p12 --ks-pass pass:android test.apk
"$bt/apksigner" verify test.apk
sha256sum EntryActivity.java
