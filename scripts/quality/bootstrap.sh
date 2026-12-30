#!/usr/bin/env bash
# Run with bash on Linux x86_64. Use a fresh, private directory outside Git.
set -euo pipefail
umask 077
test "$(uname -sm)" = 'Linux x86_64'
root=$(realpath -m "${1:?provide an installation directory}")
mkdir "$root"
cd "$root"
mkdir sdk sdk/build-tools sdk/platforms jdk node
fetch() {
    local name=$1 sha=$2 url=$3
    if [[ -n ${WS_CACHE:-} && -f $WS_CACHE/$name ]]; then
        cp "$WS_CACHE/$name" "$name"
    else
        curl -q --proto '=https' -fsSL --retry 2 "$url" -o "$name"
    fi
    echo "$sha  $name" | sha256sum -c -
}
google=https://dl.google.com/android/repository
fetch java.tar.gz 0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4 https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz
fetch build-tools_r34-linux.zip e858c4b60069d0431051b225d384413b1643e1289b00a4825aed347f25bd510f "$google/build-tools_r34-linux.zip"
fetch build-tools_r35_linux.zip bd3a4966912eb8b30ed0d00b0cda6b6543b949d5ffe00bea54c04c81e1561d88 "$google/build-tools_r35_linux.zip"
fetch platform-35_r02.zip 0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0 "$google/platform-35_r02.zip"
fetch gradle.zip d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab https://services.gradle.org/distributions/gradle-8.9-bin.zip
fetch node.tar.xz e18f625c59096773a08eabc889e41a9b44a265478ca3ad36441b66f8216dde17 https://nodejs.org/dist/v24.24.0/node-v24.24.0-linux-x64.tar.xz
fetch python.tar.xz c909157bb25ec114e5869124cc2a9c4a4d4c1e957ca4ff553f1edc692101154e https://www.python.org/ftp/python/3.12.8/Python-3.12.8.tar.xz
fetch pillow.whl b2dbea1012ccb784a65349f57bbc93730b96e85b42e9bf7b01ef40443db720b4 https://files.pythonhosted.org/packages/fe/7c/d8b1330458e4d2f3f45d9508796d7caf0c0d3764c00c823d10f6f1a3b76d/pillow-11.2.1-cp312-cp312-manylinux_2_28_x86_64.whl
tar xf java.tar.gz --strip-components=1 -C jdk
tar xf node.tar.xz --strip-components=1 -C node
unzip -q gradle.zip
unzip -q platform-35_r02.zip -d sdk/platforms
unzip -q build-tools_r34-linux.zip -d sdk/build-tools
unzip -q build-tools_r35_linux.zip -d sdk/build-tools
mv sdk/build-tools/android-14 sdk/build-tools/34.0.0
mv sdk/build-tools/android-15 sdk/build-tools/35.0.0
tar xf python.tar.xz
(cd Python-3.12.8 && ./configure --prefix="$root/python" --with-ensurepip=no &&
 make -j4 CFLAGS='-O1 -g0' && make install) > python-build.log 2>&1
ln -s python3 python/bin/python
unzip -q pillow.whl -d python/lib/python3.12/site-packages
cat > activate <<'ENV'
ws=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
export JAVA_HOME="$ws/jdk" ANDROID_HOME="$ws/sdk"
export GRADLE_USER_HOME="$ws/gradle-cache" ANDROID_USER_HOME="$ws/android-user"
export PATH="$ws/python/bin:$ws/node/bin:$ws/jdk/bin:$ws/sdk/build-tools/35.0.0:$ws/gradle-8.9/bin:$PATH"
export PYTHONDONTWRITEBYTECODE=1
ENV
source ./activate
python -c 'import sys, zlib, ssl, PIL.Image; print(sys.version, zlib.ZLIB_RUNTIME_VERSION, PIL.__version__); sys.exit(zlib.ZLIB_RUNTIME_VERSION != "1.3.1")'
node --version
javac -version
apksigner version
openssl version | grep '^OpenSSL 3\.'
echo "Ready. Source $root/activate in Bash."
