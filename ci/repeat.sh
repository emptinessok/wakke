#!/usr/bin/env bash
# Временно, для одного прогона: только то, что в полном проходе на Android 9–12L не прошло или осталось непроверенным
# не из-за приложения. Условия те же, части берутся из самих проверок.
# repeat.sh 28: ночи в глубоком сне и всё, что идёт перед ними. repeat.sh 30 ui: песня из файла и мелодия телефона
# через системные окна.
set -u
API=$1 KIND=${2:-signal}
part() { sed -n "/^say \"$1\. /,/^say \"\"\$/p" "ci/$2-check.sh"; }

if [[ $KIND == signal ]]; then
  . "$(dirname "$0")/lib.sh"
  . <(sed -n '/^A wait-for-device/,$p;/системных звуков будильника нет/q' ci/emulator-check.sh)
  note "системные звуки: ${system_sound:-нет}, прошло $SECONDS с"
  save_log start
  A install -r -g out/apk/smena-debug.apk >/dev/null || fail "установка APK"
  APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
  open_app; home
  S locksettings set-pin "$PIN" >/dev/null; sleep 2
  for n in 4 5 5а 6 6а 6б; do
    . <(part $n emulator)
    note "запас перед глубоким сном: $(S settings get global device_idle_constants | grep -oE 'min_time_to_alarm=[0-9]+|null')"
  done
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
  debug DEMO; sleep 2 # мелодия и громкость смен видны в настройках, только когда есть график
  for n in 8 9 10; do . <(part $n ui); done
fi

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml" "$OUT/state.txt"
((RINGS == 0)) || note "прозвенело $HEARD из $RINGS"
if ((FAILED)); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
