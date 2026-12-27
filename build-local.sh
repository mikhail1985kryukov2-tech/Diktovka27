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
case "${MODEL:-full}" in
  full) variants=(full) ;;
  update) variants=(update) ;;
  both) variants=(update full) ;;
  *) echo "Use MODEL=full, update or both" >&2; exit 2 ;;
esac
bash prepare.sh
dir="$PWD/build"
mkdir -p "$dir" .local
out=$(mktemp -d "$dir/job.XXXXXX")
trap 'rm -rf "$out"' EXIT
mkdir -p "$out"/{gen,classes,dex,lib}
src=app/src/main
manifest="$src/AndroidManifest.xml"
preview_args=()
preview_suffix=""
if [[ "${PREVIEW:-0}" == 1 ]]; then
    # Public testing build: do not collide with the installed stable package or use its credentials.
    manifest="$out/PreviewManifest.xml"
    python3 - "$src/AndroidManifest.xml" "$manifest" <<'PYMANIFEST'
import sys
import xml.etree.ElementTree as ET
ns="http://schemas.android.com/apk/res/android"
ET.register_namespace("android",ns)
tree=ET.parse(sys.argv[1])
root=tree.getroot()
app=root.find("application")
app.set("{"+ns+"}label","Diktovka 27 Preview")
for service in app.findall("service"): service.set("{"+ns+"}label","Diktovka 27 Preview")
# Fully qualify implementation names before package rename.
for node in [app]+list(app.findall("activity"))+list(app.findall("service")):
    name=node.get("{"+ns+"}name","")
    if name.startswith("."): node.set("{"+ns+"}name","dev.diktovka27"+name)
tree.write(sys.argv[2],encoding="utf-8",xml_declaration=True)
PYMANIFEST
    preview_args=(--rename-manifest-package dev.diktovka27.preview --custom-package dev.diktovka27)
    preview_suffix="-preview"
elif [[ "${PREVIEW:-0}" != 0 ]]; then
    echo "Use PREVIEW=0 or PREVIEW=1" >&2; exit 2
fi
version=$(python3 -c 'import xml.etree.ElementTree as ET, sys; print(ET.parse(sys.argv[1]).getroot().get("{http://schemas.android.com/apk/res/android}versionName"))' "$src/AndroidManifest.xml")
std=deps/kotlinc/lib/kotlin-stdlib.jar
java -cp 'deps/kotlinc/lib/*' org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-jdk -no-stdlib -no-reflect -jvm-target 1.8 \
    -cp "$jar:$std:deps/classes.jar" "$src/kotlin" -d "$out/speech.jar"
"$bt/aapt2" compile --dir "$src/res" -o "$out/res.zip"
"$bt/aapt2" link -I "$jar" --min-sdk-version 33 --target-sdk-version 36 --manifest "$manifest" "${preview_args[@]}" \
    -A "$src/assets" --java "$out/gen" -o "$out/app.apk" "$out/res.zip"
find "$src/java" "$out/gen" -name '*.java' -print | LC_ALL=C sort > "$out/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -bootclasspath "$jar:$bt/core-lambda-stubs.jar" \
    -classpath "$std:deps/classes.jar:$out/speech.jar" -d "$out/classes" @"$out/sources"
java -m jdk.jartool/sun.tools.jar.Main cf "$out/classes.jar" -C "$out/classes" .
"$bt/d8" --min-api 33 --release --lib "$jar" --output "$out/dex" "$out/classes.jar" "$out/speech.jar" deps/classes.jar "$std"
(cd "$out/dex" && zip -q -6 ../app.apk classes*.dex)
(cd deps && zip -q -6 "$out/app.apk" assets/silero_vad.onnx)
mv "$out/app.apk" "$out/update.apk"
if [[ "${MODEL:-full}" != update ]]; then
  cp "$out/update.apk" "$out/full.apk"
  (cd deps && zip -q -6 "$out/full.apk" assets/models/gigaam-v4/{encoder.int8.onnx,decoder.onnx,tokens.txt})
fi
umask 077
sign_dir=.local
if [[ "${PREVIEW:-0}" == 1 ]]; then
    cp "$out/classes.jar" "$dir/preview-classes.jar"
    sign_dir=build/preview-signing
    mkdir -p "$sign_dir"
fi
if [[ ! -f "$sign_dir/key.p12" && ! -f "$sign_dir/pass" ]]; then
    python3 -c 'import secrets;print(secrets.token_hex(32))' > "$sign_dir/pass"
    keytool -genkeypair -alias local -keystore "$sign_dir/key.p12" -storetype PKCS12 -storepass:file "$sign_dir/pass" -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Diktovka 27 local build"
fi
artifacts=()
for abi in "${targets[@]}"; do
  if [[ "$abi" = universal ]]; then
    (cd deps/jni && for arch in "${all[@]}"; do cp -R "$arch" "$out/lib/"; done)
  else
    cp -R "deps/jni/$abi" "$out/lib/"
  fi
  for variant in "${variants[@]}"; do
    suffix=""
    if [[ "$variant" = update ]]; then suffix="-update"; fi
    cp "$out/$variant.apk" "$out/app.apk"
    (cd "$out" && zip -q -0 app.apk lib/*/*.so)
    "$bt/zipalign" -P 16 -f 4 "$out/app.apk" "$out/aligned.apk"
    name="Diktovka27-$version-$abi$suffix$preview_suffix.apk"
    apk="$dir/$name"
    "$bt/apksigner" sign --ks "$sign_dir/key.p12" --ks-pass file:"$sign_dir/pass" --out "$apk" "$out/aligned.apk"
    "$bt/apksigner" verify --verbose --print-certs "$apk"
    "$bt/zipalign" -c -P 16 4 "$apk"
    artifacts+=("$name")
    rm "$out/app.apk" "$out/aligned.apk"
  done
  rm -r "$out/lib"
  mkdir "$out/lib"
done
(cd "$dir" && sha256sum "${artifacts[@]}" | tee SHA256SUMS)
