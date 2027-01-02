set -euo pipefail
project="$PWD/apps/mobile-viewer"
echo '498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17  apps/mobile-viewer/gradle/wrapper/gradle-wrapper.jar' | sha256sum -c
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install 'build-tools;35.0.0' 'platforms;android-35'
args=()
case "$1" in
draft|index|lifecycle) : ;;
trim)
  if ! command -v ffmpeg; then sudo apt-get update -qq && sudo apt-get install -y --no-install-recommends ffmpeg; fi
  export TRIM_ASSETS="$RUNNER_TEMP/trimassets"
  mkdir "$TRIM_ASSETS"
  bash tools/accept956/generate.sh
  ffprobe -v error -show_entries stream=codec_name,duration -of compact "$TRIM_ASSETS/source.mp4"
  sha256sum "$TRIM_ASSETS/source.mp4" |tee "$RUNNER_TEMP/source.sha"
  ;;
selection)
  args+=(-PwingShelfUsb=true);;
decode)
  if ! command -v ffmpeg; then sudo apt-get update -qq && sudo apt-get install -y --no-install-recommends ffmpeg; fi
  python -m pip install Pillow==11.2.1
  export FRAME_ASSETS="$RUNNER_TEMP/frameassets"
  python tools/accept956/fixtures.py;;
page)
  wheel="$RUNNER_TEMP/engine.whl"
  curl -fsS --proto '=https' -o "$wheel" https://files.pythonhosted.org/packages/c8/b0/648ddb4e9c0a03af66f85e363f8034def1ca281c48e73118238e00676299/yt_dlp-2026.12.12-py3-none-any.whl
  repo="$RUNNER_TEMP/resolver-maven"
  mkdir "$repo"
  while read -r hash path;do
    mkdir -p "$repo/$(dirname "$path")"
    curl -fsS --retry 2 --max-time 60 "https://maven-central.storage-download.googleapis.com/maven2/$path" -o "$repo/$path" ||
      curl -fsS --retry 2 --max-time 60 "https://repo.maven.apache.org/maven2/$path" -o "$repo/$path"
    echo "$hash  $repo/$path" |sha256sum -c
  done < "$project/local-resolver/chaquopy.sha256"
  args+=(-PwingShelfResolver=x86_64 "-PresolverRepository=$repo" "-Pwheel=$wheel")
  ;;
*) exit 1;;
esac
"$project/gradlew" -p "$project" --no-daemon --max-workers=2 -I "$PWD/tools/accept956/device.gradle" "${args[@]}" :app:assembleDebug :app:assembleDebugAndroidTest
