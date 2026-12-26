#!/usr/bin/env bash
# Временно, для одного прогона: «Ограничено» до Android 14 и виджет в энергосбережении.
# Сами сценарии берутся из emulator-check.sh как есть, здесь только подробности о каждом снимке экрана.
set -u
API=$1
. "$(dirname "$0")/lib.sh"
part() { sed -n "/^say \"$1\. /,/^say \"\"\$/p" ci/emulator-check.sh; }

# Что было на экране при каждом снимке. Виджета на нём нет: оставляем и сам снимок.
dump_ui() {
  local said now seen
  rm -f "$OUT/ui.xml"
  S rm -f /sdcard/ui.xml
  said=$(S uiautomator dump /sdcard/ui.xml 2>&1)
  A pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  now=$(date +%H%M%S)
  seen=$(grep -oE 'content-desc="[^"]*(до звонка в|Звонка не будет)[^"]*"' "$OUT/ui.xml" 2>/dev/null)
  {
    echo "$now ${seen:-виджета не видно} | $said |$(S dumpsys window | grep -m1 'mCurrentFocus=') |$(S dumpsys power | grep -m1 'mWakefulness=')"
    S dumpsys alarm | grep -A5 "Alarm{.*$PKG" | grep -v "operation=" | head -18
  } >> "$OUT/logs/dumps.txt"
  if [[ -z $seen ]]; then
    shot "dump-$now"
    cp "$OUT/ui.xml" "$OUT/logs/dump-$now.xml" 2>/dev/null
  fi
  [[ -s $OUT/ui.xml ]]
}
clear_log() { # прежний журнал не теряем: сбой виден только в нём
  A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
  save_log "before-$(date +%H%M%S)"
  A logcat -c
}

A wait-for-device
S settings put global auto_time_zone 0 >/dev/null
S settings put global hide_error_dialogs 1 >/dev/null
S settings put system screen_off_timeout 1800000 >/dev/null
S settings put secure lock_screen_lock_after_timeout 0 >/dev/null
S cmd alarm set-timezone Etc/UTC >/dev/null 2>&1
. <(grep -E '^(sliders_low|saver_on|app_resumed|volume_back)\(\)' ci/emulator-check.sh)
. <(sed -n '/^find_system_sound() {/,/^}/p' ci/emulator-check.sh)
read_size
say "Эмулятор: Android API $API, экран ${W}x${H}, «Ограничено» и виджет"
sleep 30
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"
system_sound=
wait_for 120 find_system_sound || note "системных звуков будильника нет"
A install -r -g out/apk/smena-debug.apk >/dev/null || { fail "установка APK"; exit 1; }
APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
A root >/dev/null 2>&1; sleep 3; A wait-for-device # как в полной проверке
open_app; home
S locksettings set-pin "$PIN" >/dev/null; sleep 2

say ""
. <(part 5а)

S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND ignore
((API >= 34)) || RING_SIGN='ServiceRecord{.*RingService'
say "5б. «Ограничено», телефон в руках: выключаем из уведомления"
debug CLEAR; home; arm 30
if expect_alarm restricted-awake 75; then
  S cmd statusbar expand-notifications; sleep 2
  shot restricted-shade
  expect "в шторке есть «Выключить»" tap_text "Выключить"
  expect "и она работает" wait_for 15 silent_now
  expect "уведомления о звонке больше нет" wait_for 10 ring_note_gone
  S cmd statusbar collapse
fi
debug STOP
say ""
say "5в. «Ограничено», экран сигнала открыт две минуты"
debug CLEAR; home; arm 30; lock
if expect_alarm restricted-long 75; then
  expect_full_screen
  sleep 110
  expect "звук всё ещё идёт" playing
  expect "и экран сигнала на месте" ring_screen
  note "звонков за это время: $(A logcat -d -s Smena | grep -c ' fired ')"
  dismiss_by_sun
fi
save_log restricted-long-after
debug STOP; unlock
say ""
say "5г. «Ограничено», телефон разблокирован, и звонок три минуты никто не трогает"
debug CLEAR; home; arm 30
if expect_alarm restricted-idle 75; then
  for i in $(seq 12); do
    sleep 15
    note "$((i * 15)) с: звук $(playing && echo есть || echo нет), уведомление $(ring_note_gone && echo нет || echo есть), звонков $(A logcat -d -s Smena | grep -c ' fired ')"
  done
fi
save_log restricted-idle-after
shot restricted-idle-after
debug STOP
S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow
RING_SIGN=
debug CLEAR

say ""
. <(part 8д)
for i in 1 2 3; do
  say "8е. Энергосбережение и нажатие, повтор $i"
  # Секунды у звонка почти в конце минуты: тогда число на виджете меняется уже в первую ровную минуту.
  debug CLEAR; arm $((3058 - $(S date +%s) % 60)); find_widget
  expect "на виджете новый звонок" wait_for 20 widget_says "до звонка в $(due_time)"
  . <(part 8д | sed -n '/battery unplug/,/нажатие открывает/p')
  say ""
done

A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
if (( FAILED )); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
