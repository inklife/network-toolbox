#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
: "${sdk:?请设置 ANDROID_HOME 指向 Android SDK}"
: "${TOOLBOX_KEYSTORE:?请设置 TOOLBOX_KEYSTORE 指向 APK 签名用的 keystore}"
: "${TOOLBOX_KEY_PASSWORD:?请设置 TOOLBOX_KEY_PASSWORD}"
export TOOLBOX_KEY_PASSWORD
tools="$sdk/build-tools/${ANDROID_BUILD_TOOLS_VERSION:-37.0.0}"
platform="$sdk/platforms/android-35/android.jar"
java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}"
build="${TOOLBOX_BUILD_DIR:-$PWD/build}"
mkdir -p "$build"
build="$(cd "$build" && pwd)"
stage="$(mktemp -d "$build/.stage.XXXXXX")"
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/classes" "$stage/dex" "$stage/generated"

"$tools/aapt2" compile --dir res -o "$stage/resources.zip"
# Package the readable maintenance notes separately from Java source comments.
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml --java "$stage/generated" \
    -A assets -o "$stage/unsigned.apk" "$stage/resources.zip"

"${java_bin}javac" --release 11 -encoding UTF-8 -classpath "$platform" \
    -d "$stage/classes" "$stage/generated/cn/local/networktoolbox/R.java" src/cn/local/networktoolbox/*.java
"${java_bin}jar" --create --file "$stage/classes.jar" -C "$stage/classes" .
# Compile with D8 only. The named entry points in DESIGN.md remain traceable.
"$tools/d8" --min-api 26 --lib "$platform" --output "$stage/dex" "$stage/classes.jar"
(cd "$stage/dex" && zip -q "$stage/unsigned.apk" classes.dex)
"$tools/zipalign" -f -p 4 "$stage/unsigned.apk" "$stage/aligned.apk"
"$tools/apksigner" sign --ks "$TOOLBOX_KEYSTORE" --ks-key-alias toolbox \
    --ks-pass env:TOOLBOX_KEY_PASSWORD --out "$build/NetworkToolbox.apk" "$stage/aligned.apk"
"$tools/apksigner" verify "$build/NetworkToolbox.apk"
printf '%s\n' "$build/NetworkToolbox.apk"
