#!/usr/bin/env bash
# Current preview only: real Android text handoff and explicit insertion; no account or downloads.
set -euo pipefail
[[ "$(a emu avd name | tr -d '\r' | head -n1)" == DiktovkaSmoke ]]
pkg=dev.diktovka27.preview
dir=build/manual
mkdir -p "$dir"
source tests/device/ui.sh
external_chat readonly 'Встречаемся в 10:30?'
external_chat editable 'Встречаемся в 10:30?'
external_chat share 'Согласуем дату завтра?'
external_chat multi 'Заявка на объект №27' 'Когда можно приехать?'
# Only the disposable AVD may have this test setting changed. Neither APK
# changes system settings. Enable the preview service after instrumentation
# has restarted the process, and stop if a different service was configured.
[[ "$ANDROID_AVD_HOME" == "$PWD/build/smoke-avd."?????? ]]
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

a shell settings delete secure enabled_accessibility_services
a shell settings put secure accessibility_enabled 0
a shell am force-stop dev.diktovka27.preview.tests
