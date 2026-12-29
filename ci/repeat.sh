#!/usr/bin/env bash
# Временно, для одного прогона: чего в полной проверке 1.7 не хватило, и всё не из-за приложения.
# Письмо с отзывом не прочиталось нигде: журнал Android прячет его текст. На Android 12, 15 и 17 системное окно не скачало мелодию.
# И то, из-за чего оборвался Android 13: завис рабочий стол, и его окно «не отвечает» легло поверх нашего экрана.
API=$1
{
  sed -e '/^say "1\. /,$d' -e '/^device_test "/{/ui\.FeedbackTest/!d}' ci/ui-check.sh
  if [[ $API == 31 || $API == 35 || $API == 37* ]]; then
    echo 'S pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1'
    echo 'open_app; wait_for 40 app_focused; debug DEMO; sleep 2' # мелодия смен видна в настройках, только когда есть график
    sed -n -e '/^say "8\. /,/^say ""$/p' -e '/^say "10\. /,/^say ""$/p' ci/ui-check.sh
  fi
  cat <<'E'
say ""
say "Временно: рабочий стол завис"
DESK=$(S cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -1 | cut -d/ -f1)
desk_hung() { A logcat -d -s ActivityManager | grep -q "ANR in $DESK"; }
home; clear_log
S "kill -STOP \$(pidof $DESK)"
for press in "tap 540 1200" "keyevent KEYCODE_DPAD_DOWN" "tap 540 1200"; do
  timeout 60 adb shell input $press >/dev/null 2>&1 & sleep 1
done
if wait_for 150 desk_hung; then
  note "Android заметил: ANR in $DESK"; sleep 5
  if S dumpsys window windows | grep -q "Application Not Responding"; then fail "окна «не отвечает» нет"; failed_shot
  else pass "окна «не отвечает» нет"; fi
  open_app
  expect "наш экран впереди" wait_for 40 app_focused
else note "подвесить $DESK не удалось"; fi
E
  tac ci/ui-check.sh | sed '/^debug CLEAR; real_time$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API"
