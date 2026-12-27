#!/usr/bin/env bash
# Smoke test of the app's own isolated UI on an empty Android emulator, no account.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}"
adb="$ANDROID_HOME/platform-tools/adb"
emu="$ANDROID_HOME/emulator/emulator"
export ANDROID_AVD_HOME="$PWD/build/avd"
mkdir -p "$ANDROID_AVD_HOME/DiktovkaSmoke.avd"
cat > "$ANDROID_AVD_HOME/DiktovkaSmoke.ini" <<INI
avd.ini.encoding=UTF-8
path=$ANDROID_AVD_HOME/DiktovkaSmoke.avd
target=android-36
INI
cat > "$ANDROID_AVD_HOME/DiktovkaSmoke.avd/config.ini" <<'INI'
AvdId=DiktovkaSmoke
PlayStore.enabled=false
abi.type=x86_64
disk.dataPartition.size=3G
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=2560
hw.lcd.width=1080
hw.lcd.height=2400
hw.lcd.density=420
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
image.sysdir.1=system-images/android-36/default/x86_64/
tag.id=default
tag.display=Default
vm.heapSize=384
INI
"$emu" -accel-check
"$adb" start-server
"$emu" -avd DiktovkaSmoke -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -gpu swiftshader_indirect -port 5560 >build/emulator.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
a(){ "$adb" -s emulator-5560 "$@"; }
boot=""
for _ in $(seq 1 60); do
  boot=$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  [[ "$boot" != 1 ]] || break
  kill -0 "$pid" || { tail -50 build/emulator.log; exit 1; }
  sleep 5
done
[[ "$boot" == 1 ]] || { tail -50 build/emulator.log; exit 1; }
a shell input keyevent 82
a install -r -g build/Diktovka27-1.4-x86_64-preview.apk
a shell am start -W -n dev.diktovka27.preview/dev.diktovka27.Home
dump(){ a shell uiautomator dump /sdcard/smoke.xml >/dev/null && a pull /sdcard/smoke.xml build/ui.xml >/dev/null; }
ready=0
for _ in $(seq 1 40); do
  if dump && grep -q 'Готово к работе' build/ui.xml; then ready=1;break;fi
  sleep 3
done
[[ "$ready" == 1 ]] || { a logcat -d -s AndroidRuntime; exit 1; }
grep -q 'На устройстве' build/ui.xml
grep -q 'Разговор' build/ui.xml
a exec-out screencap -p >build/home-light.png
xy=$(python3 - <<'PY'
import re,xml.etree.ElementTree as ET
for n in ET.parse("build/ui.xml").iter("node"):
    if n.get("content-desc")=="Начать запись":
        x,y,X,Y=map(int,re.findall(r"\d+",n.attrib["bounds"]))
        print((x+X)//2,(y+Y)//2);break
else:
    raise SystemExit("No mic button")
PY
)
read -r x y <<<"$xy"
a shell input tap "$x" "$y"
sleep 2
dump
grep -q 'Проверка диктовки' build/ui.xml
grep -q 'Начать запись' build/ui.xml
a exec-out screencap -p >build/draft-light.png
a shell input keyevent 4
a shell cmd uimode night yes
sleep 3
dump
grep -q 'Разговор' build/ui.xml
a exec-out screencap -p >build/home-dark.png
a logcat -d -s AndroidRuntime >build/android-runtime.log
if grep -q 'FATAL EXCEPTION' build/android-runtime.log; then cat build/android-runtime.log;exit 1;fi
echo "UI smoke passed: model verification, home, direct draft, dark mode. No account or audio used."

# Full interaction with the actual preview UI, using a local deterministic reply provider.
bash tests/device/build.sh
a install -r build/device-tests/tests.apk
a shell am instrument -w dev.diktovka27.preview.tests/dev.diktovka27.ReplyDevice | tee build/replies-instrumentation.log
grep -q 'REPLIES_OK' build/replies-instrumentation.log
a logcat -d -s AndroidRuntime >build/android-runtime.log
if grep -q 'FATAL EXCEPTION' build/android-runtime.log; then cat build/android-runtime.log;exit 1;fi
