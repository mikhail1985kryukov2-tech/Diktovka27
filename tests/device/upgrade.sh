#!/usr/bin/env bash
# HISTORICAL ONLY: verifies published 1.4 -> 1.5, not migration to the current source version.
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

source tests/device/ui.sh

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

external_chat readonly 'Встречаемся в 10:30?'
external_chat editable 'Встречаемся в 10:30?'
external_chat share 'Согласуем дату завтра?'
external_chat multi 'Заявка на объект №27' 'Когда можно приехать?'
a logcat -d -s AndroidRuntime >"$dir/runtime.log"
if grep -q 'FATAL EXCEPTION' "$dir/runtime.log"; then cat "$dir/runtime.log"; exit 1; fi
