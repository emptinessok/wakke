#!/usr/bin/env bash
# Временно, для одного прогона: только то, что не прошло. Сами сценарии берутся из полных проверок как есть.
# repeat.sh 31 signal    громкость и виджет
# repeat.sh 36 ui        тесты на самом устройстве и двенадцать раз два отложенных подряд
set -u
part() { sed -n "/^say \"$1\. /,/^say \"\"\$/p" "$2"; }

if [[ $2 == signal ]]; then
  API=$1
  . "$(dirname "$0")/lib.sh"
  . <(sed -n '/^A wait-for-device$/,$p;/^wait_for 120 find_system_sound/q' ci/emulator-check.sh)
  . <(grep -E '^(saver_on|app_resumed|volume_back)\(\)' ci/emulator-check.sh)
  A install -r -g out/apk/smena-debug.apk >/dev/null || { fail "установка APK"; exit 1; }
  APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
  A root >/dev/null 2>&1; sleep 3; A wait-for-device # как в полной проверке
  open_app; home
  S locksettings set-pin "$PIN" >/dev/null; sleep 2
  say ""
  for p in 3 3а 8г 8д 9 9а; do . <(part "$p" ci/emulator-check.sh); done
  say "Звонков за прогон: $RINGS, слышно было: $HEARD"
else
  . <(sed '/^# -----/,$d' ci/ui-check.sh)
  . <(sed -n '/^# -----/,$p;/^ensure_unlocked/q' ci/ui-check.sh)
  say ""
  . <(part 0 ci/ui-check.sh)
  S pm grant "$PKG" android.permission.POST_NOTIFICATIONS
  open_app
  . <(sed -n '/^snooze_on_screen()/p;/^snooze_next() {/,/^}/p' ci/ui-check.sh)
  say "Два отложенных подряд"
  for i in $(seq 12); do
    home
    if snooze_next && snooze_next; then pass "повтор $i"; else
      fail "повтор $i"; failed_shot; save_log "two-snoozes-$i"; S dumpsys window > "$OUT/logs/window-$i.txt"; fi
    debug STOP; unlock; debug CLEAR
  done
fi

A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml"
if (( FAILED )); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
