#!/usr/bin/env bash
# Временно, для одного прогона: только то, что в полном проходе на Android 9–12L не прошло или осталось непроверенным
# не из-за приложения. Условия те же, части берутся из самих проверок.
# repeat.sh 28 read: читается ли на Android 9 экран, на котором что-то мигает.
# repeat.sh 28: «Не беспокоить» и всё, что тогда шло с ним. repeat.sh 30: мелодия телефона, её звуки не успели появиться.
# repeat.sh 29 ui: песня из файла и мелодия телефона через системные окна.
set -u
API=$1 KIND=${2:-signal}
part() { sed -n "/^say \"$1\. /,/^say \"\"\$/p" "ci/$2-check.sh"; }

if [[ $KIND == signal ]]; then
  . "$(dirname "$0")/lib.sh"
  . <(sed -n '/^A wait-for-device/,$p;/системных звуков будильника нет/q' ci/emulator-check.sh)
  note "системные звуки: ${system_sound:-нет}, прошло $SECONDS с"
  save_log start
  if ((API == 30)); then
    . <(part 0 emulator)
    debug CLEAR; home
    S locksettings set-pin "$PIN" >/dev/null; sleep 2
    . <(part 9 emulator)
  else
    A install -r -g out/apk/smena-debug.apk >/dev/null || fail "установка APK"
    APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
    open_app; home
    S locksettings set-pin "$PIN" >/dev/null; sleep 2
    for n in 4 5 5а 6 6а 6б; do . <(part $n emulator); done
  fi
else
  . <(sed '/^# -----/,$d' ci/ui-check.sh)
  . <(sed -n '/^# -----/,$p;/^ensure_unlocked/q' ci/ui-check.sh)
  A install -r -g out/apk/smena-debug.apk >/dev/null || fail "установка APK"
  APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
  S date 031009002027.00 >/dev/null
  clear_log
  open_app; wait_for 40 app_focused; sleep 3
fi

if [[ $KIND == ui ]]; then
  for n in 8 9 10; do . <(part $n ui); done
elif [[ $KIND == read ]]; then
  read_it() { # read_it "где" "что там написано"
    local start=$(date +%s%N) answer=НЕТ
    if sees "$2"; then answer=да; else FAILED=1; cp "$OUT/ui.xml" "$OUT/logs/unread-$((++SHOTS)).xml"; shot "unread-$SHOTS"; fi
    say "  $answer   $1: $((($(date +%s%N) - start) / 1000000)) мс"
  }
  read_it "главный" "Новый будильник"
  tap "Новый будильник"
  read_it "редактор" "Мелодия"
  tap "class:EditText:0"; S input text "Gym"; sleep 1; S input keyevent KEYCODE_ENTER; sleep 1
  if keyboard_open; then back; fi
  for i in 1 2 3; do read_it "редактор, курсор в названии" "Мелодия"; done
  tap "Мелодия"; read_it "шторка с мелодиями" "desc:Послушать: Рассвет"
  back; back; home
  arm 15; lock
  if wait_for 45 ringing && wait_for 15 ring_screen; then
    sleep 3; shot read-ring
    for i in 1 2 3; do read_it "звонок" "Проверка"; done
    expect "и он всё ещё звонит" playing
    dismiss_by_sun
  else
    fail "звонок запустился"
  fi
  debug STOP; unlock
  arm 75 10 --ei gentle 1; lock
  if wait_for 45 music_on && wait_for 15 quiet_screen; then
    sleep 3; shot read-music
    for i in 1 2; do read_it "тихая музыка" "Ещё посплю"; done
  else
    fail "тихая музыка запустилась"
  fi
  debug STOP; unlock
fi

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml" "$OUT/state.txt"
((RINGS == 0)) || note "прозвенело $HEARD из $RINGS"
if ((FAILED)); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
