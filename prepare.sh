#!/usr/bin/env bash
# Release artifacts are fetched unmodified over HTTPS and pinned by SHA-256.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p deps
cd deps
fetch() {
  if [[ ! -s "$1" ]]; then
    local url="$3" central="https://repo.maven.apache.org/maven2/"
    if ! curl -fsSL --retry 2 --proto '=https' --proto-redir '=https' "$url" -o "$1.part"; then
      # Shared CI runners sometimes hit Maven Central HTTP 429. Keep the same pinned digest.
      [[ "$url" == "$central"* ]] || return 1
      echo "Using the Google mirror of Maven Central for $1"
      curl -fsSL --retry 2 --proto '=https' --proto-redir '=https' \
        "https://maven-central.storage-download.googleapis.com/maven2/${url#"$central"}" -o "$1.part"
    fi
    mv "$1.part" "$1"
  fi
  python3 - "$1" "$2" <<'PY'
import sys,hashlib
h=hashlib.sha256()
with open(sys.argv[1],"rb") as f:
 for chunk in iter(lambda:f.read(1024*1024),b''): h.update(chunk)
if h.hexdigest()!=sys.argv[2]: sys.exit("SHA-256 mismatch: "+sys.argv[1])
print("Verified",sys.argv[1])
PY
}
fetch Govorun-Android-2.3.2.apk 42a9c5cb4d8e0dfa3ec1d90484642654999106bbc46f65a56b6b74677d5a0697 https://github.com/amidexe/govorun-lite/releases/download/v2.3.2/Govorun-Android-2.3.2.apk
fetch kotlin.zip a623871f1cd9c938946948b70ef9170879f0758043885bbd30c32f024e511714 https://github.com/JetBrains/kotlin/releases/download/v2.2.21/kotlin-compiler-2.2.21.zip
fetch onnx.zip 01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip
if [[ "${1:-}" = tests ]]; then
  fetch onnx-jvm.jar e0ab4a1af57d2da09097202f2dfd691e390c82e81183314788ccde4cf7c3cc38 https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.23.2/onnxruntime-1.23.2.jar
  fetch json.jar 3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796 https://repo.maven.apache.org/maven2/org/json/json/20250517/json-20250517.jar
fi
unzip -qo kotlin.zip
unzip -qo onnx.zip 'classes.jar' 'jni/*'
unzip -qo Govorun-Android-2.3.2.apk 'assets/models/gigaam-v4/*' 'assets/silero_vad.onnx'
