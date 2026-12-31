#!/usr/bin/env bash
# Smoke test of the app's own isolated UI on an empty Android emulator, no account.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}"
adb="$ANDROID_HOME/platform-tools/adb"
emu="$ANDROID_HOME/emulator/emulator"
check_upgrade=${CHECK_RELEASE_UPGRADE:-0}
if [[ "${GITHUB_HEAD_REF:-}" == test/upgrade-* ]]; then check_upgrade=1; fi
export ANDROID_AVD_HOME="$PWD/build/avd"
if [[ "$check_upgrade" == 1 ]]; then
  # The upgrade test must start with an empty, disposable device.
  ANDROID_AVD_HOME=$(mktemp -d "$PWD/build/upgrade-avd.XXXXXX")
fi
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
listener=""
cleanup(){
  if [[ -n "${listener:-}" ]]; then
    a shell cmd notification disallow_listener "$listener" >/dev/null 2>&1 || true
  fi
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
  if [[ "$ANDROID_AVD_HOME" == "$PWD/build/upgrade-avd."?????? ]]; then rm -rf -- "$ANDROID_AVD_HOME"; fi
}
trap cleanup EXIT
a(){ "$adb" -s emulator-5560 "$@"; }
boot=""
for _ in $(seq 1 60); do
  boot=$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  [[ "$boot" != 1 ]] || break
  kill -0 "$pid" || { tail -50 build/emulator.log; exit 1; }
  sleep 5
done
[[ "$boot" == 1 ]] || { tail -50 build/emulator.log; exit 1; }
a emu avd name | tr -d '\r' | grep -Fx 'DiktovkaSmoke'
a shell settings put system screen_off_timeout 1800000
a shell input keyevent KEYCODE_WAKEUP
a shell wm dismiss-keyguard
a shell input keyevent 82
version=$(python3 -c 'import xml.etree.ElementTree as ET; print(ET.parse("app/src/main/AndroidManifest.xml").getroot().get("{http://schemas.android.com/apk/res/android}versionName"))')
a install --no-incremental -r -g "build/Diktovka27-$version-x86_64-preview.apk"
home=dev.diktovka27.preview/dev.diktovka27.Home
a shell am start -W -n "$home"
dump(){
  a shell rm -f /sdcard/smoke.xml &&
    a shell uiautomator dump /sdcard/smoke.xml >/dev/null &&
    a pull /sdcard/smoke.xml build/ui.xml >/dev/null
}
# A cold AOSP boot can leave the launcher or System UI unresponsive. "Wait" can reopen
# the prompt repeatedly. Let Android restart only the named system process in this AVD.
restart_frozen_system_ui(){
  local pos x y
  pos=$(python3 - <<'PY'
import re, xml.etree.ElementTree as ET
nodes=list(ET.parse("build/ui.xml").iter("node"))
if any(n.get("package")=="android" and n.get("text") in
       ("Quickstep isn't responding", "System UI isn't responding") for n in nodes):
    for n in nodes:
        if n.get("package")=="android" and n.get("text")=="Close app" and n.get("enabled")=="true":
            x,y,X,Y=map(int,re.findall(r"\d+",n.attrib["bounds"]))
            print((x+X)//2,(y+Y)//2)
            break
PY
  ) || return 1
  [[ -n "$pos" ]] || return 1
  a shell dumpsys window | grep -E 'mCurrentFocus=.*Application Not Responding: com\.android\.(launcher3|systemui)\}' || return 1
  read -r x y <<<"$pos"
  echo "Restarting unresponsive AOSP launcher or System UI on the smoke emulator"
  a shell input tap "$x" "$y"
}
dump_test_screen(){
  local retry
  for retry in 1 2 3; do
    if dump; then
      if ! restart_frozen_system_ui; then return 0; fi
    fi
    sleep 2
  done
  return 1
}
ready=0
for attempt in $(seq 1 18); do
  if dump_test_screen && grep -q 'Готово к работе' build/ui.xml; then ready=1;break;fi
  if [[ "$attempt" == 3 || "$attempt" == 12 ]]; then
    a shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=' || true
    if [[ -s build/ui.xml ]]; then
      python3 -c 'import xml.etree.ElementTree as E; print([(n.get("package"),n.get("text")) for n in E.parse("build/ui.xml").iter("node") if n.get("text")][:12])'
    fi
    if a logcat -d -s AndroidRuntime | grep -F 'FATAL EXCEPTION'; then break; fi
    a shell input keyevent KEYCODE_WAKEUP
    a shell wm dismiss-keyguard
    a shell am start -W -n "$home"
  fi
  sleep 3
done
[[ "$ready" == 1 ]] || { a logcat -d -s AndroidRuntime; exit 1; }
grep -q 'На устройстве' build/ui.xml
grep -q 'Умный ответ' build/ui.xml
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
dump_test_screen
grep -q 'Проверка диктовки' build/ui.xml
grep -q 'Начать запись' build/ui.xml
a exec-out screencap -p >build/draft-light.png
a shell input keyevent 4
a shell cmd uimode night yes
sleep 3
dump_test_screen
grep -q 'Разговор' build/ui.xml
a exec-out screencap -p >build/home-dark.png
a logcat -d -s AndroidRuntime >build/android-runtime.log
if grep -q 'FATAL EXCEPTION' build/android-runtime.log; then cat build/android-runtime.log;exit 1;fi
echo "UI smoke passed: model verification, home, direct draft, dark mode. No account or audio used."

# Full interaction with the actual preview UI, using a local deterministic reply provider.
bash tests/device/build.sh
a install -r build/device-tests/tests.apk
a shell am instrument -w dev.diktovka27.preview.tests/dev.diktovka27.ReplyDevice | tee build/replies-instrumentation.log

# Exercise the real Android binding only on this disposable AVD and preview package.
listener=dev.diktovka27.preview/dev.diktovka27.MaxListener
a shell cmd notification allow_listener "$listener"
a shell am instrument -w -e mode listener dev.diktovka27.preview.tests/dev.diktovka27.ReplyDevice | tee build/listener-instrumentation.log
a shell cmd notification disallow_listener "$listener"
unset listener
grep -q 'REPLIES_OK' build/replies-instrumentation.log
grep -q 'MAX_DEVICE_OK' build/replies-instrumentation.log
grep -q 'MAX_LISTENER_OK' build/listener-instrumentation.log
a logcat -d -s AndroidRuntime >build/android-runtime.log
if grep -q 'FATAL EXCEPTION' build/android-runtime.log; then cat build/android-runtime.log;exit 1;fi


# Opt in to the larger download only for a release upgrade test.
if [[ "$check_upgrade" == 1 ]]; then
  source tests/device/upgrade.sh
fi
