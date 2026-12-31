#!/usr/bin/env bash
# Build the emulator-only instrumentation against the last isolated preview.
set -euo pipefail
cd "$(dirname "$0")/../.."
bt="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
jar="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-36/android.jar}"
dir=build/device-tests
rm -rf "$dir/classes" "$dir/dex"
mkdir -p "$dir"/{classes,dex}
"$bt/aapt2" link -I "$jar" --manifest tests/device/AndroidManifest.xml -o "$dir/res.apk"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$jar:$bt/core-lambda-stubs.jar" -cp build/preview-classes.jar \
  -d "$dir/classes" tests/device/*.java
java -m jdk.jartool/sun.tools.jar.Main cf "$dir/checks.jar" -C "$dir/classes" .
"$bt/d8" --min-api 33 --lib "$jar" --classpath build/preview-classes.jar --output "$dir/dex" "$dir/checks.jar"
(cd "$dir/dex" && zip -q ../res.apk classes.dex)
"$bt/zipalign" -f 4 "$dir/res.apk" "$dir/aligned.apk"
"$bt/apksigner" sign --ks build/preview-signing/key.p12 --ks-pass file:build/preview-signing/pass \
  --out "$dir/tests.apk" "$dir/aligned.apk"
