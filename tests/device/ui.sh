#!/usr/bin/env bash
# Shared helpers, sourced by tests running on the disposable smoke AVD.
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
external_chat(){
  local mode=$1
  shift
  a shell am start -W -S -n dev.diktovka27.preview.tests/.Chat --es mode "$mode" --es target "$pkg"
  await_screen 'Умный ответ' 'Предложить 5 ответов в ChatGPT' "$@"
  grep -Fq "package=\"$pkg\"" build/ui.xml
  a exec-out screencap -p > "$dir/reply-$mode.png"
  if [[ "$mode" == readonly ]]; then
    tap_label 'Предложить 5 ответов в ChatGPT'
    await_screen 'Подключите ChatGPT в настройках приложения.'
  fi
  tap_label 'Назад'
  await_screen "Returned unchanged $mode" 'Test draft'
  echo "CHAT_OK $mode, no replacement or send"
}
