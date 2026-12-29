#!/usr/bin/env bash
# Временно: чем на эмуляторе убрать приложение из недавних, если взмах до рабочего стола не доходит.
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
in_recents() { S dumpsys activity recents | grep -qE "Recent #[0-9]+: .*$PKG"; }
result() { sleep 3; shot "$1"; if in_recents; then say "$1: остался"; else say "$1: ушёл"; fi; }
recents() { S input keyevent KEYCODE_HOME; sleep 2; open_app; sleep 2; S input keyevent KEYCODE_APP_SWITCH; sleep 6; }
for turn in 1 2; do
  recents; S input keyevent KEYCODE_DEL; result "$turn-del"
  recents; S input keyevent KEYCODE_DPAD_DOWN; sleep 1; S input keyevent KEYCODE_DEL; result "$turn-down-del"
  recents; S input touchscreen swipe $((W / 2)) $((H * 62 / 100)) $((W / 2)) $((H * 10 / 100)) 400; result "$turn-touch-400"
  recents
  for m in "DOWN $((W / 2)) $((H * 60 / 100))" "MOVE $((W / 2)) $((H * 50 / 100))" "MOVE $((W / 2)) $((H * 40 / 100))" \
    "MOVE $((W / 2)) $((H * 30 / 100))" "MOVE $((W / 2)) $((H * 20 / 100))" "MOVE $((W / 2)) $((H * 8 / 100))" "UP $((W / 2)) $((H * 8 / 100))"; do
    S input motionevent $m
  done
  result "$turn-motion"
  recents
  for i in 1 2 3; do
    dump_ui; [[ -n $(find_ui "Clear all") ]] && break
    S input swipe $((W * 20 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 600; sleep 3
  done
  say "Clear all: $(find_ui "Clear all")"
  S input tap $(find_ui "Clear all"); result "$turn-clear"
done
S input 2>&1 | head -40
