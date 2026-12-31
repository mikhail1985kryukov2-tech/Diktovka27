#!/usr/bin/env bash
# Sourced only inside the temporary AVD from android_smoke.sh.
# Download actual published packages. No signing material or account is required.
set -euo pipefail
[[ "$(a emu avd name | tr -d '\r' | head -n1)" == DiktovkaSmoke ]]
pkg=dev.diktovka27
if a shell pm path "$pkg" | grep -q '^package:'; then
  echo 'Expected a clean test AVD, refusing to touch an existing installation.'
  exit 1
fi
dir=build/upgrade
mkdir -p "$dir"
old=Diktovka27-1.4-x86_64.apk
new=Diktovka27-1.5-x86_64-update.apk
release_apk(){
  local version=$1 file=$2 digest=$3
  local base=https://github.com/mikhail1985kryukov2-tech/Diktovka27/releases/download
  if [[ ! -f "$dir/$file" ]] || ! echo "$digest  $dir/$file" | sha256sum -c - >/dev/null 2>&1; then
    curl -fsSL --retry 3 --max-time 180 --proto '=https' --proto-redir '=https' \
       "$base/v$version/$file" -o "$dir/$file"
  fi
  echo "$digest  $dir/$file" | sha256sum -c -
}
release_apk 1.4 "$old" 0e4cbc45d8fbe5f5e57ffac579260b920d1b00b787c172dafdf19c8f171b70c8
release_apk 1.5 "$new" 2b6fdba6fb67d9b3b9413d4eae532d6faa11113c3060cf4db25ce70b8161abef
python3 - "$dir/$old" "$dir/$new" <<'PY'
import sys,zipfile
for path,expected in zip(sys.argv[1:],[True,False]):
    with zipfile.ZipFile(path) as apk:
        assert ('assets/models/gigaam-v4/encoder.int8.onnx' in apk.namelist()) == expected
PY

screen_has(){
  local phrase
  for phrase in "$@"; do grep -Fq -- "$phrase" build/ui.xml || return 1; done
}
await_screen(){
  local attempt
  for attempt in $(seq 1 14); do
    if dump_test_screen && screen_has "$@"; then return 0; fi
    sleep 1
  done
  echo "Missing expected UI: $*"
  a shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=' || true
  a logcat -d -s AndroidRuntime | tail -40
  python3 -c 'import xml.etree.ElementTree as ET; print([(i.get("text"),i.get("content-desc")) for i in ET.parse("build/ui.xml").iter("node") if i.get("text") or i.get("content-desc")])'
  return 1
}
tap_label(){
  local pos tx ty
  pos=$(python3 - "$1" <<'PY'
import re,sys,xml.etree.ElementTree as ET
for n in ET.parse('build/ui.xml').iter('node'):
    if sys.argv[1] in (n.get('text'),n.get('content-desc')):
        x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
        if x<X and y<Y:
            print((x+X)//2,(y+Y)//2)
            break
else:
    raise SystemExit('Not found: '+sys.argv[1])
PY
  )
  read -r tx ty <<<"$pos"
  a shell input tap "$tx" "$ty"
}
home_ready(){
  a shell dumpsys package "$pkg" > "$dir/package-$1.txt"
  grep -F "versionName=$1" "$dir/package-$1.txt"
  grep -F 'android.permission.RECORD_AUDIO: granted=true' "$dir/package-$1.txt"
  a shell am start -W -n "$pkg/.Home"
  await_screen 'Готово к работе' 'На устройстве'
  a exec-out screencap -p >"$dir/home-$1.png"
}
show_style(){
  if ! screen_has 'Стиль'; then
    a shell input swipe 800 1680 800 840 450
    await_screen 'Стиль'
  fi
}

a shell cmd uimode night no
a install --no-incremental -g "$dir/$old"
home_ready 1.4
show_style
tap_label 'Стиль'
await_screen 'Стиль сообщения' 'Деловой'
tap_label 'Деловой'
await_screen 'Деловой' 'Стиль' 'Обработка текста'
echo 'Ready on 1.4, style selected. Installing the smaller update without clearing data.'
a install --no-incremental -r "$dir/$new"
home_ready 1.5
screen_has 'Умный ответ' 'ИИ-секретарь MAX' 'Выключен'
if a shell settings get secure enabled_notification_listeners | grep -qF 'dev.diktovka27/'; then
  echo 'Unexpected notification access for the upgraded app'
  exit 1
fi
echo 'MAX_OFF_OK secretary off, notification listener permission not granted to the release package'
show_style
screen_has 'Деловой'
echo 'UPGRADE_OK 1.4 to 1.5, model verified again, style and microphone permission retained'

external_chat(){
  local mode=$1
  shift
  a shell am start -W -S -n dev.diktovka27.preview.tests/.Chat --es mode "$mode"
  await_screen 'Умный ответ' 'Предложить 5 ответов в ChatGPT' "$@"
  grep -Fq 'package="dev.diktovka27"' build/ui.xml
  a exec-out screencap -p > "$dir/reply-$mode.png"
  if [[ "$mode" == readonly ]]; then
    tap_label 'Предложить 5 ответов в ChatGPT'
    await_screen 'Подключите ChatGPT в настройках приложения.'
  fi
  tap_label 'Назад'
  await_screen "Returned unchanged $mode" 'Test draft'
  echo "CHAT_OK $mode, no replacement or send"
}
external_chat readonly 'Встречаемся в 10:30?'
external_chat editable 'Встречаемся в 10:30?'
external_chat share 'Согласуем дату завтра?'
external_chat multi 'Заявка на объект №27' 'Когда можно приехать?'
a logcat -d -s AndroidRuntime >"$dir/runtime.log"
if grep -q 'FATAL EXCEPTION' "$dir/runtime.log"; then cat "$dir/runtime.log"; exit 1; fi

# Only the disposable AVD may have this test setting changed. Neither APK
# changes system settings. Enable the preview service after instrumentation
# has restarted the process, and stop if a different service was configured.
[[ "$ANDROID_AVD_HOME" == "$PWD/build/upgrade-avd."?????? ]]
[[ "$(a shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
prior=$(a shell settings get secure enabled_accessibility_services | tr -d '\r')
[[ -z "$prior" || "$prior" == null ]]
# Drop the previous share fixture before starting instrumentation, otherwise
# am start can deliver a new intent to the previous (non-editor) instance.
a shell am force-stop dev.diktovka27.preview.tests
a shell settings put secure show_ime_with_hard_keyboard 1
a shell am instrument -w -e mode overlay \
  dev.diktovka27.preview.tests/dev.diktovka27.ReplyDevice >"$dir/overlay.log" 2>&1 &
instrument=$!
for _ in $(seq 1 30); do
  if a logcat -d -s ReplyQA | grep -q 'Awaiting preview service'; then break; fi
  if ! kill -0 "$instrument" 2>/dev/null; then cat "$dir/overlay.log"; exit 1; fi
  sleep 1
done
a logcat -d -s ReplyQA | grep 'Awaiting preview service'
a shell settings put secure enabled_accessibility_services dev.diktovka27.preview/dev.diktovka27.Dictation
a shell settings put secure accessibility_enabled 1
sleep 2
a shell am start -W --activity-multiple-task -n dev.diktovka27.preview.tests/.Chat --es mode editor
wait "$instrument" || { cat "$dir/overlay.log"; exit 1; }
cat "$dir/overlay.log"
if ! grep -q 'OVERLAY_OK' "$dir/overlay.log"; then
  a shell dumpsys window | grep -E 'mCurrentFocus=|mFocusedApp=|mInputMethodWindow=|mImeInputTarget=' || true
  a shell dumpsys input_method | grep -E 'mInputShown=|mShowRequested=|mCurFocusedWindow=' || true
  a logcat -d -s ReplyQA ActivityTaskManager | tail -22
  a logcat -d -s AndroidRuntime | grep -E 'Exception|Error|FATAL' | tail -20 || true
  exit 1
fi
a logcat -d -s AndroidRuntime >"$dir/runtime.log"
if grep -q 'FATAL EXCEPTION' "$dir/runtime.log"; then cat "$dir/runtime.log"; exit 1; fi
