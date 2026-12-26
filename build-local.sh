#!/usr/bin/env bash
# JDK 21, Linux Android SDK build tools 36, platform 36. No Gradle daemon.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME}"
bt="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
jar="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-36/android.jar}"
abi="${ABI:-arm64-v8a}"
all=(arm64-v8a x86_64 armeabi-v7a x86)
case "$abi" in
  all) targets=("${all[@]}" universal) ;;
  arm64-v8a|x86_64|armeabi-v7a|x86|universal) targets=("$abi") ;;
  *) echo "Unsupported ABI $abi" >&2; exit 2 ;;
esac
bash prepare.sh
dir="$PWD/build"
mkdir -p "$dir" .local
out=$(mktemp -d "$dir/job.XXXXXX")
trap 'rm -rf "$out"' EXIT
mkdir -p "$out"/{gen,classes,dex,lib}
src=app/src/main
std=deps/kotlinc/lib/kotlin-stdlib.jar
java -cp 'deps/kotlinc/lib/*' org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-jdk -no-stdlib -no-reflect -jvm-target 1.8 \
    -cp "$jar:$std:deps/classes.jar" "$src/kotlin" -d "$out/speech.jar"
"$bt/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$bt/aapt2" link -I "$jar" --min-sdk-version 33 --target-sdk-version 36 --manifest "$src/AndroidManifest.xml" \
    -A "$src/assets" --java "$out/gen" -o "$out/app.apk" "$out/res.zip"
find "$src/java" "$out/gen" -name '*.java' -print | LC_ALL=C sort > "$out/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" \
    -classpath "$std:deps/classes.jar:$out/speech.jar" -d "$out/classes" @"$out/sources"
java -m jdk.jartool/sun.tools.jar.Main cf "$out/classes.jar" -C "$out/classes" .
"$bt/d8" --min-api 33 --release --lib "$jar" --output "$out/dex" "$out/classes.jar" "$out/speech.jar" deps/classes.jar "$std"
(cd "$out/dex" && zip -q -0 ../app.apk classes*.dex)
mv "$out/app.apk" "$out/base.apk"
umask 077
if [[ ! -f .local/key.p12 && ! -f .local/pass ]]; then
    python3 -c 'import secrets;print(secrets.token_hex(32))' > .local/pass
    keytool -genkeypair -alias local -keystore .local/key.p12 -storetype PKCS12 -storepass:file .local/pass -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Diktovka 27 local build"
fi
for abi in "${targets[@]}"; do
  cp "$out/base.apk" "$out/app.apk"
  if [[ "$abi" = universal ]]; then
    (cd deps/jni && for arch in "${all[@]}"; do cp -R "$arch" "$out/lib/"; done)
  else
    cp -R "deps/jni/$abi" "$out/lib/"
  fi
  (cd "$out" && zip -q -0 app.apk lib/*/*.so)
  (cd deps && zip -q -0 "$out/app.apk" assets/silero_vad.onnx assets/models/gigaam-v4/{encoder.int8.onnx,decoder.onnx,tokens.txt})
  "$bt/zipalign" -P 16 -f 4 "$out/app.apk" "$out/aligned.apk"
  apk="$dir/Diktovka27-1.1-$abi.apk"
  "$bt/apksigner" sign --ks .local/key.p12 --ks-pass file:.local/pass --out "$apk" "$out/aligned.apk"
  "$bt/apksigner" verify --verbose --print-certs "$apk"
  "$bt/zipalign" -c -P 16 4 "$apk"
  sha256sum "$apk"
  rm -r "$out/lib" "$out/app.apk" "$out/aligned.apk"
  mkdir "$out/lib"
done
if [[ "${ABI:-}" = all ]]; then
  (cd "$dir" && sha256sum Diktovka27-1.1-{arm64-v8a,armeabi-v7a,x86_64,x86,universal}.apk > SHA256SUMS)
fi
