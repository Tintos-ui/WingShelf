set -euo pipefail
cd "$(dirname "$0")"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
bt="$ANDROID_HOME/build-tools/35.0.0"
dir=$(mktemp -d)
mkdir "$dir"/{classes,dex,assets}
for f in assets/*.base64; do base64 -d "$f" > "$dir/assets/$(basename "${f%.base64}")";done
# An isolated negative control: same transport and credentials policy, old key configuration only.
sed -e 's/\bSession\b/BaselineSession/g' -e 's/KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE/KeyProperties.DIGEST_SHA256/' android/Session.java > "$dir/BaselineSession.java"
grep -Fq '.setDigests(KeyProperties.DIGEST_SHA256)' "$dir/BaselineSession.java"
javac --release 8 -encoding UTF-8 -cp "$sdk" -d "$dir/classes" ../entry/EntryActivity.java android/*.java "$dir/BaselineSession.java"
"$bt/d8" --lib "$sdk" --min-api 31 --output "$dir/dex" $(find "$dir/classes" -name '*.class')
"$bt/aapt2" link -I "$sdk" -A "$dir/assets" --manifest AndroidManifest.xml -o "$dir/check.apk"
(cd "$dir/dex" && jar uf ../check.apk classes.dex)
keytool -genkeypair -keystore "$dir/temporary.p12" -storepass android -alias ci -keyalg RSA -validity 1 -dname CN=Emulator
"$bt/apksigner" sign --ks "$dir/temporary.p12" --ks-pass pass:android "$dir/check.apk"
"$bt/apksigner" verify "$dir/check.apk"
cp "$dir/check.apk" "$RUNNER_TEMP/emulator-tls.apk"
