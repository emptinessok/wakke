#!/usr/bin/env bash
# Релизная сборка, ровно та, что ставится на телефон: обновление с прежней версии, как у человека,
# и звонок, когда процесса приложения уже нет и всё сохранённое читается с диска заново.
# Отладочных команд в ней нет, поэтому только нажатия. Результат: report/release.txt.
set -u
API=${1:-34}
REPORT_NAME=release.txt
. "$(dirname "$0")/lib.sh"

# Нажимает на элемент, давая ему время появиться.
press() {
  if wait_for 15 tap_text "$1"; then sleep 2; else fail "не нашлось на экране: $1"; shot "missing-$1"; fi
}
check_sees() { # check_sees "что проверяем" "текст или начало*"
  if wait_for 15 sees "$2"; then pass "$1"; else fail "$1"; shot "fail-$((++SHOTS))"; note "снимок: fail-$SHOTS"; fi
}
SHOTS=0
# Время в открытом редакторе: у нового будильника это нынешнее время телефона.
editor_time() { printf '%02d:%02d' "$(wheel_value Часы)" "$(wheel_value Минуты)"; }
# Сразу после «Домой» приложение ещё считается видимым, и система его не трогает: пробуем несколько раз.
process_gone() { S am kill "$PKG"; sleep 2; [[ -z $(S pidof "$PKG") ]]; }

A wait-for-device
S settings put global auto_time_zone 0 >/dev/null
S settings put global hide_error_dialogs 1 >/dev/null
S settings put system screen_off_timeout 1800000 >/dev/null
S settings put secure lock_screen_lock_after_timeout 0 >/dev/null
S cmd alarm set-timezone Etc/UTC >/dev/null 2>&1
read_size
say "Релизная сборка: Android API $API, экран ${W}x${H}, плотность $DENSITY"
sleep 30
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"

say ""
say "1. Обновление с прежней релизной версии"
A install -r -g out/apk/smena-old.apk >/dev/null || fail "установка прежней версии"
open_app
check_sees "прежняя версия открылась" "Будильников пока нет"
press "Новый будильник"
OLD=$(editor_time)
press "Сохранить"
press "Смены"
press "Настроить график"
press "Сохранить график"
check_sees "в ней заведён график 2/2" "desc:Будить по сменам"
press "Будильник"
check_sees "и будильник по будням" "desc:по будням"
shot release-old
home
if A install -r -g out/apk/smena.apk >/dev/null; then
  pass "новая версия встала поверх, удалять ничего не нужно"
else
  fail "новая версия встала поверх, удалять ничего не нужно"
fi
APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
expect "сразу после обновления, не открывая приложение, будильник стоит" wait_for 30 alarm_in_system
open_app
check_sees "будильник по будням на месте" "desc:по будням"
check_sees "время у него прежнее" "desc:Будильник $OLD"
shot release-updated
press "Смены"
check_sees "график смен на месте" "desc:Будить по сменам"
press "Будильник"
# Не та же минута: иначе у двух будильников одно время, и в части 4 их не различить.
until [[ $(S date +%H:%M) != "$OLD" ]]; do sleep 1; done
press "Новый будильник"
NEW=$(editor_time) # по нему он зазвонит в части 4
check_sees "у нового будильника мягкий подъём уже включён" "за 5 минут"
press "Один раз"
press "Сохранить"
check_sees "новый разовый будильник появился в списке" "Один раз, *"

say ""
say "2. Звонок, когда процесса приложения уже нет"
S locksettings set-pin "$PIN" >/dev/null
((API >= 29)) || { A root >/dev/null 2>&1; sleep 3; A wait-for-device; } # без него экран сигнала там не прочитать, см. dump_ui
clear_log
press "desc:Настройки"
press "Позвонить через минуту"
DUE=$(( $(S date +%s) + 58 ))
shot release-settings
home
expect "процесс действительно остановлен" wait_for 25 process_gone
lock
if expect_alarm release-ring 120; then
  expect_full_screen
  check_sees "сохранённое прочитано с диска: на экране имя будильника" "Проверка"
  dismiss_by_sun
fi
unlock

say ""
say "3. Ещё один перезапуск: в списке всё то же самое"
home
expect "процесс действительно остановлен" wait_for 40 process_gone
open_app --activity-clear-task
check_sees "разовый будильник" "Один раз, *"
check_sees "будильник по будням" "desc:по будням"
if sees "Проверка"; then fail "проверочный сигнал из списка убран"; shot release-list; else pass "проверочный сигнал из списка убран"; fi
shot release-after
press "Смены"
check_sees "график смен" "desc:Будить по сменам"

say ""
say "4. Мягкий подъём, как он включён у нового будильника: музыка за 5 минут до звонка в $NEW"
# Смена и прежний будильник здесь лишние, часы перескочат и через них: выключаем.
press "desc:Будить по сменам"
press "Будильник"
press "desc:Будильник $OLD"
home
clear_log
A root >/dev/null 2>&1; sleep 3; A wait-for-device
S settings put global auto_time 0 >/dev/null
DUE=$(date -u -d "$NEW" +%s)
((DUE - 600 > $(date +%s))) || DUE=$((DUE + 86400))
clock() { S date -u "$(date -u -d "@$1" +%m%d%H%M%Y.%S)" >/dev/null; }
clock $((DUE - 312))
lock
if wait_for 45 music_on; then
  pass "музыка началась раньше звонка на $((DUE - $(S date +%s))) с"
  expect "открыт её экран" wait_for 10 quiet_screen
  expect "и её слышно" wait_for 10 playing
  shot release-gentle
  clock $((DUE - 15))
  if wait_for 45 rang && expect_alarm release-gentle-ring 5; then
    expect_full_screen
    dismiss_by_sun
  else
    fail "после музыки пришёл звонок"
  fi
else
  fail "музыка началась до звонка"
fi

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log release-final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml"
say ""
if ((FAILED)); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
