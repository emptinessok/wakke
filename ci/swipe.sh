#!/usr/bin/env bash
# Временно: почему приложение не смахивается из недавних.
set -u
API=${1:-36}
. "$(dirname "$0")/lib.sh"
A wait-for-device
A root >/dev/null 2>&1; sleep 3; A wait-for-device
hide_error_dialogs
S settings put system screen_off_timeout 1800000 >/dev/null
read_size
sleep 30
ensure_unlocked || note "не разблокирован"
A install -r -g out/apk/smena-debug.apk >/dev/null || { fail "установка APK"; exit 1; }
list() { S dumpsys activity recents | grep -E 'Recent #[0-9]+: ' | cut -c1-170 | while read -r line; do note "$line"; done; }
in_recents() { S dumpsys activity recents | grep -qE "Recent #[0-9]+: .*$PKG"; }
n=0
for ms in 300 1000 2000 300; do
  open_app; sleep 2
  S input keyevent KEYCODE_APP_SWITCH; sleep 6
  shot "$((++n))-$ms-do"; dump_ui; cp "$OUT/ui.xml" "$OUT/logs/$n.xml"
  say "$n. взмах $ms мс, впереди $(S dumpsys window | grep -m1 -oE 'mCurrentFocus=.*')"; list
  S input swipe $((W / 2)) $((H / 2)) $((W / 2)) $((H / 20)) $ms; sleep 4
  shot "$n-$ms-posle"
  if in_recents; then say "   остался"; list; else say "   ушёл"; fi
  S input keyevent KEYCODE_HOME; sleep 2
done
