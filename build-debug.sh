#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-33/android.jar"
src=app/src/main

mkdir -p build .local
work=$(mktemp -d "$PWD/build/work.XXXXXX")
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" "$work/generated"
manifest="$src/AndroidManifest.xml"
output=build/BMW-Screen.apk
if [[ ${1:-} == --speed-trial ]]; then
    output=build/BMW-Screen-speed-trial.apk
    # Keep versionCode unchanged so the signed standard APK can replace the
    # experiment in place, without a downgrade flag or clearing preferences.
    sed -E -e 's/android:versionName="([^"]+)"/android:versionName="\1-speed-trial"/' \
        -e '/<receiver android:name=".Gt6StopGuard"/a\        <service android:name=".Gt6SpeedGuard" android:exported="false" android:process=":guard" />' \
        "$manifest" > "$work/AndroidManifest.xml"
    manifest="$work/AndroidManifest.xml"
    grep -q 'android:name=".Gt6SpeedGuard"' "$manifest"
    grep -q 'versionName="[^"]*-speed-trial"' "$manifest"
elif [[ $# != 0 ]]; then
    echo "Usage: bash build-debug.sh [--speed-trial]" >&2
    exit 2
fi

"$tools/aapt2" compile --dir "$src/res" -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest "$manifest" -A prototype \
    --java "$work/generated" -o "$work/clock.apk" "$work/resources.zip"

javac --release 8 -encoding UTF-8 -classpath "$platform" -d "$work/classes" \
    "$work/generated/io/github/lif0/ambientdash/R.java" "$src/java/io/github/lif0/ambientdash/"*.java
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 23 --lib "$platform" --output "$work/dex" "$work/classes.jar"
jar uf "$work/clock.apk" -C "$work/dex" classes.dex
"$tools/zipalign" -f 4 "$work/clock.apk" "$work/aligned.apk"

key=.local/debug.keystore
if [[ ! -f "$key" ]]; then
    (umask 077; keytool -genkeypair -keystore "$key" -alias androiddebugkey \
        -storepass android -keypass android -keyalg RSA -keysize 2048 \
        -validity 10000 -dname "CN=Ambient Dash Debug")
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android \
    --v4-signing-enabled false --out "$work/signed.apk" "$work/aligned.apk"
"$tools/apksigner" verify "$work/signed.apk"
mv "$work/signed.apk" "$output"
echo "$output"
