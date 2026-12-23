#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tools="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-33/android.jar"
src=scripts/gt6-trial
work=build/gt6-trial
mkdir -p "$work/classes" "$work/dex"
"$tools/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -o "$work/base.apk"
javac --release 8 -classpath "$platform" -d "$work/classes" "$src/"*.java app/src/main/java/io/github/lif0/ambientdash/Gt6{Link,StopGuard}.java
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 29 --lib "$platform" --output "$work/dex" "$work/classes.jar"
jar uf "$work/base.apk" -C "$work/dex" classes.dex
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks .local/debug.keystore --ks-pass pass:android --key-pass pass:android \
    --v4-signing-enabled false --out "$work/trial.apk" "$work/aligned.apk"
"$tools/apksigner" verify "$work/trial.apk"
