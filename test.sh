#!/usr/bin/env bash
# Optional argument is a 16 kHz mono signed PCM16 little endian recording, with 2+ seconds of trailing silence.
set -euo pipefail
cd "$(dirname "$0")"
python3 tests/locales.py
bash prepare.sh tests
jar="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-36/android.jar}"
mkdir -p build/test build/test-gen
bt="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
"$bt/aapt2" compile --dir app/src/main/res -o build/test-res.zip
"$bt/aapt2" link -I "$jar" --manifest app/src/main/AndroidManifest.xml --java build/test-gen -o build/test-res.apk build/test-res.zip
std=deps/kotlinc/lib/kotlin-stdlib.jar
java -cp 'deps/kotlinc/lib/*' org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-jdk -no-stdlib -no-reflect -jvm-target 1.8 \
    -cp "$jar:$std:deps/classes.jar" app/src/main/kotlin -d build/speech.jar
cp1="build/test:build/speech.jar:$std:deps/onnx-jvm.jar:deps/json.jar:$jar"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -cp "$cp1" -d build/test \
    app/src/main/java/dev/diktovka27/{Speech,Login,Protocol,Target,Options,Replies,MaxAi,MaxInbox,FactGuard,ServiceStatus,Releases,Ui,Network}.java build/test-gen/dev/diktovka27/R.java tests/*.java
java -cp "$cp1" dev.diktovka27.Checks
java -cp "$cp1" dev.diktovka27.Robustness
java -cp "$cp1" dev.diktovka27.FactGuardTest
java -cp "$cp1" dev.diktovka27.ServiceStatusTest
java -cp "$cp1" dev.diktovka27.RepliesTest
java -cp "$cp1" dev.diktovka27.MaxInboxTest
java -cp "$cp1" dev.diktovka27.SpeechTest "$@"
