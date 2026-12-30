#!/usr/bin/env bash
# Проверка интерфейса нажатиями: обычные будильники, мелодии, смены, календарь, настройки.
# Запускается из корня репозитория на загруженном эмуляторе. Результат: report/ui.txt.
set -u
API=${1:-34}
REPORT_NAME=ui.txt
. "$(dirname "$0")/lib.sh"

MISSED=0
SHOTS=0

failed_shot() { shot "fail-$((++SHOTS))"; note "снимок: fail-$SHOTS, впереди $(S dumpsys window | grep -m1 -oE 'mCurrentFocus=.*')"; }

check_sees() { # check_sees "что проверяем" "текст или начало*"
  if wait_for 8 sees "$2"; then pass "$1"; else fail "$1"; failed_shot; fi
}
check_gone() {
  sleep 1
  if dump_ui && [[ -z $(find_ui "$2") ]]; then pass "$1"; else fail "$1"; failed_shot; fi
}

# Столько промахов значит, что проверка сбилась с экрана: дальше она только жгла бы время.
give_up() {
  say ""
  say "Прервано: слишком много элементов не нашлось на экране."
  say "Итог: есть непройденные проверки"
  A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
  save_log ui-final
  exit 1
}

app_in_front() { S dumpsys activity activities | grep -E 'ResumedActivity' | grep -q "$PKG/"; }
not_playing() { ! playing; }
keyboard_open() { S dumpsys input_method | grep -q 'mInputShown=true'; }
keyboard_gone() { ! keyboard_open; }

scroll_down() { S input swipe $((W / 2)) $((H * 66 / 100)) $((W / 2)) $((H * 40 / 100)) 500; }
scroll_up()   { S input swipe $((W / 2)) $((H * 42 / 100)) $((W / 2)) $((H * 72 / 100)) 300; }
scroll_top()  { local i; for i in 1 2 3; do scroll_up; sleep 0.5; done; sleep 1; }

# Нажать на элемент; если его не видно, пролистать вниз, потом обратно вверх.
# Листаем только внутри приложения: свайп по рабочему столу открывает шторку уведомлений.
tap() {
  local i at
  for i in 1 2 3 4 5 6 7 8; do
    if dump_ui; then
      at=$(find_ui "$1")
      if [[ -n $at ]]; then S input tap $at; sleep "${PAUSE:-1.5}"; return 0; fi
    fi
    if app_in_front; then
      if ((i >= 2 && i <= 4)); then scroll_down; elif ((i >= 5)); then scroll_up; fi
    elif ((i >= 4)); then
      break
    fi
    sleep 1
  done
  fail "не нашлось на экране: $1"
  shot "missing-$((++MISSED))"
  ((MISSED < 20)) || give_up
  return 1
}
back() { S input keyevent KEYCODE_BACK; sleep 1.5; }
# На медленном эмуляторе рабочий стол может открыться позже приложения и закрыть его: тогда открываем ещё раз.
to() { home; open_app --es screen "$1"; wait_for 8 app_focused || open_app --es screen "$1"; }

# Барабан времени крутим нажатием на соседнюю строку.
wheel_center() {
  local x0 y0 x1 y1
  dump_ui
  read -r x0 y0 x1 y1 <<< "$(find_ui "desc:$1: *" box)"
  WX=$(((x0 + x1) / 2)); WY=$(((y0 + y1) / 2))
}
wheel_step() { # wheel_step Часы 2: вперёд на два значения, -1: назад на одно
  local i
  wheel_center "$1"
  for ((i = 0; i < ${2#-}; i++)); do
    if (($2 > 0)); then S input tap $WX $((WY + $(dp 72))); else S input tap $WX $((WY - $(dp 72))); fi
    sleep 1.2
  done
}
# Новый будильник начинается с нынешнего времени, а сколько минут уже прошло, заранее не известно.
wheel_to() { local at; at=$(wheel_value "$1"); wheel_step "$1" $(($2 - ${at:-$2})); } # wheel_to Часы 8

# Громкость столбиками: нажимает на нужный. Первое нажатие, по середине, только находит их на экране.
tap_volume() { # tap_volume 3
  local x0 y0 x1 y1
  tap "desc:Громкость сигнала"
  dump_ui
  read -r x0 y0 x1 y1 <<< "$(find_ui "desc:Громкость сигнала" box)"
  S input tap $((x0 + (x1 - x0) * (2 * $1 - 1) / 20)) $(((y0 + y1) / 2))
  sleep 1
}

check_countdown() { # check_countdown "что проверяем" "в четверг"
  local text=""
  dump_ui && text=$(find_ui "Зазвонит через*" text)
  if [[ $text == *", $2" ]]; then pass "$1: «$text»"; else
    fail "$1: ждали «…, $2», на экране «${text:-ничего}»"; failed_shot; fi
}

count_ui() { dump_ui; find_ui "$1" count; }
# Что сейчас играет сигнал: по журналу приложения.
playing_source() { A logcat -d -s Smena | tr -d '\r' | grep -oE 'playing .*' | tail -1; }

device_test() { # device_test "что проверяем" Класс[#метод]
  local result
  result=$(timeout 300 adb shell am instrument -w -e class "$PKG.$2" \
    "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r')
  { echo "== $2"; echo "$result"; } >> "$OUT/logs/instrumentation.txt"
  if grep -q '^OK (' <<< "$result"; then pass "$1"; else
    fail "$1"; note "$(grep -m1 -E 'slow=|Exception|Error|expected|FAILURES' <<< "$result" | cut -c1-200)"; fi
}

# ---------------------------------------------------------------------------

A wait-for-device
A root >/dev/null 2>&1; sleep 3; A wait-for-device
S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard >/dev/null; sleep 1
if keyguard; then S input text "$PIN"; S input keyevent KEYCODE_ENTER; sleep 2; fi
S locksettings clear --old "$PIN" >/dev/null 2>&1
S settings put global auto_time 0 >/dev/null
S settings put global auto_time_zone 0 >/dev/null
hide_error_dialogs
S settings put system screen_off_timeout 1800000 >/dev/null
S cmd alarm set-timezone Etc/UTC >/dev/null 2>&1
read_size
say "Интерфейс нажатиями: Android API $API, экран ${W}x${H}, плотность $DENSITY"

# Свежезагруженный эмулятор ещё договаривает загрузку, экран может погаснуть с опозданием.
sleep 30
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"

# Временно: меняет ли клавиатура название, если набирать его на экране, как человек, и если нажать Enter.
say ""
say "Временно: что остаётся в названии"
note "клавиатура $(S dumpsys package com.google.android.inputmethod.latin | grep -m1 -oE 'versionName=[^ ]+')"
name_now() { dump_ui; find_ui "class:EditText:0" text; }
fresh() { S am force-stop "$PKG"; sleep 1; open_app; tap "Новый будильник"; tap "class:EditText:0"; wait_for 10 keyboard_open; sleep 2; }
see_keys() {
  S rm -f /sdcard/windows.xml; S uiautomator dump --windows /sdcard/windows.xml >/dev/null 2>&1
  A pull /sdcard/windows.xml "$OUT/windows.xml" >/dev/null 2>&1
}
press_keys() {
  local key at
  for key in "$@"; do
    at=$(python3 ci/keys.py "$OUT/windows.xml" "$key")
    [[ -n $at ]] || { note "нет клавиши $key"; continue; }
    S input tap $at; sleep 0.5
  done
}
DONE="key_pos_ime_action|done|готово"; SPACE="key_pos_space|space|english|пробел"
for apk in smena-old-debug smena-debug; do
  A uninstall "$PKG" >/dev/null 2>&1
  A install -r -g out/apk/$apk.apk >/dev/null
  fresh; shot "keys-$apk"; see_keys
  note "$(version), клавиши: $(python3 ci/keys.py "$OUT/windows.xml" | cut -c1-1500)"
  for i in 1 2 3 4; do
    fresh; press_keys g y m; sleep 1; typed=$(name_now); shot "typed-$apk-$i"
    press_keys "$DONE"; sleep 1
    note "$(version), на экране «Gym» и «Готово»: набрано «$typed», осталось «$(name_now)»"
  done
  for i in 1 2 3 4; do
    fresh; press_keys t e h; sleep 1; typed=$(name_now)
    press_keys "$SPACE"; sleep 1; spaced=$(name_now)
    press_keys a; sleep 1; press_keys "$DONE"; sleep 1
    note "$(version), на экране «Teh» и пробел: набрано «$typed», после пробела «$spaced», осталось «$(name_now)»"
  done
  for i in 1 2 3 4; do
    fresh; S input text "Gym"; sleep 1; typed=$(name_now); S input keyevent KEYCODE_ENTER; sleep 2
    note "$(version), кнопками «Gym» и Enter: набрано «$typed», осталось «$(name_now)»"
  done
done
say "Итог: опыт закончен"
exit 0

say ""
say "0. Тесты на самом устройстве: барабан, письмо с отзывом и мелодии"
A uninstall "$PKG" >/dev/null 2>&1
A uninstall "$PKG.test" >/dev/null 2>&1
A install -r out/apk/smena-debug.apk >/dev/null || fail "установка APK"
A install -r -t out/apk/smena-test.apk >/dev/null || fail "установка тестового APK"
device_test "взмах уносит барабан заметно дальше, чем медленное ведение того же пути" ui.WheelInertiaTest
device_test "в письме с отзывом версия приложения, Android и телефон" ui.FeedbackTest
T=alarm.SoundLibraryTest
device_test "все встроенные мелодии открываются, и у каждой свой файл" "$T#everyBuiltInSoundOpensAndIsItsOwn"
device_test "свой файл добавляется, играет и удаляется" "$T#ownFileIsAddedPlayedAndDeleted"
device_test "текст и картинка под видом mp3 не принимаются" "$T#notASoundIsRefused"
device_test "файл больше 30 МБ не принимается" "$T#tooBigFileIsRefused"
device_test "свой файл испортился: сигнал всё равно звучит" "$T#brokenOwnFileStillRings"
device_test "ползунок телефона на время сигнала встаёт на максимум и потом возвращается" "$T#phoneVolumeGoesUpForTheRingAndComesBack"
A uninstall "$PKG.test" >/dev/null 2>&1

A uninstall "$PKG" >/dev/null 2>&1
# Без -g: разрешение на уведомления приложение должно попросить само.
A install -r out/apk/smena-debug.apk >/dev/null || fail "установка APK"
APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
# Среда, 10 марта 2027 года, 09:00: даты в проверках всегда одни и те же.
S date 031009002027.00 >/dev/null
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"
clear_log

say ""
say "1. Первый запуск и первый обычный будильник"
open_app
expect "окно приложения принимает нажатия" wait_for 40 app_focused
sleep 3
check_sees "первой открывается вкладка обычного будильника" "Будильников пока нет"
shot ui-first-start
tap "Новый будильник"
check_sees "открыт редактор: сразу нынешнее время, десятый час" "desc:Часы: 9"
check_countdown "сразу видно, когда зазвонит" "в четверг"
shot ui-editor-new
wheel_step Часы -1
[[ $(wheel_value Часы) == 8 ]] && pass "нажатие на соседнее значение крутит барабан" || { fail "нажатие на соседнее значение крутит барабан"; failed_shot; }
home; open_app
check_sees "свернули приложение и вернулись: несохранённое время на месте" "desc:Часы: 8"
back
check_no_state "ушли без сохранения: ничего не появилось" '^alarm '
tap "Новый будильник"
check_sees "новый редактор открывается заново, без прошлого черновика" "desc:Часы: 9"
wheel_to Часы 8
wheel_to Минуты 1
tap "desc:пятница"
tap "desc:суббота"
tap "class:EditText:0"
S input text "Gym"
sleep 1
S input keyevent KEYCODE_ENTER # по нему клавиатура и вставляла свою автозамену
sleep 1
if keyboard_open; then back; fi

tap "Мелодия"
check_sees "открыта шторка с мелодиями, выбран «Рассвет»" "desc:Послушать: Рассвет"
tap "Капель"
expect "нажатая мелодия сразу звучит" wait_for 6 playing
check_sees "она выбрана, и её можно остановить" "desc:Остановить: Капель"
shot ui-sounds
tap "desc:Остановить: Капель"
expect "повторное нажатие останавливает" wait_for 6 not_playing
tap "desc:Послушать: Капель"
expect "и включает снова" wait_for 6 playing
tap "Готово"
expect "шторку закрыли: прослушивание замолчало" wait_for 6 not_playing
check_sees "в редакторе видно выбранную мелодию" "Капель"
phone=$(stream_level 4)
tap_volume 3
expect "выбранную громкость сразу слышно" wait_for 6 playing
expect "и через несколько секунд мелодия замолкает" wait_for 10 not_playing
expect "ползунок громкости самого телефона остался где был ($phone)" test "$(stream_level 4)" = "$phone"

check_sees "у нового будильника мягкий подъём уже включён" "за 5 минут"
tap "Мягкий подъём"
check_sees "в шторке видно, когда начнётся музыка" "07:56"
shot ui-gentle
tap "10 мин"
check_sees "выбрали другой срок: время музыки сменилось" "07:51"
tap "Музыка"
check_sees "выбрано «Тихое утро»" "desc:Послушать: Тихое утро"
tap "Утро в лесу"
expect "музыку до звонка сразу слышно" wait_for 6 playing
shot ui-gentle-music
tap "Готово"
expect "шторку закрыли: музыка замолчала" wait_for 6 not_playing
tap "Готово"
check_sees "в редакторе видно выбранный срок" "за 10 минут"
shot ui-editor-filled
tap "Сохранить"
if ((API < 33)); then
  note "до Android 13 разрешения на уведомления нет, спрашивать нечего"
elif wait_for 10 sees "id:permission_allow_button"; then
  pass "после первого будильника спрошено разрешение на уведомления"
  shot ui-permission
  tap "id:permission_deny_button"
else
  fail "после первого будильника спрошено разрешение на уведомления"; failed_shot
fi
check_state "сохранено всё: время, дни, мелодия, громкость, мягкий подъём, название" '^alarm 1 08:01 1 WEEKLY 12346 - 3 0 kapel 10:les - Gym$'
check_sees "главный: название ближайшего" "Gym"
check_sees "главный: крупное время" "08:01"
check_countdown "отсчёт на главном" "в четверг"
check_sees "в списке видно дни недели" "desc:пн, вт, ср, чт, сб"
shot ui-home-first
tap "Новый будильник"
tap "class:EditText:0"
if wait_for 10 keyboard_open; then
  # Листаем выше обычного: низ экрана занят клавиатурой и кнопкой «Сохранить».
  S input swipe $((W / 2)) $((H * 45 / 100)) $((W / 2)) $((H * 25 / 100)) 500; sleep 1
  tap "Мелодия"
  expect "клавиатура от названия уступает место шторке с мелодиями" wait_for 8 keyboard_gone
  shot ui-sounds-after-name
else
  note "НЕ ПРОВЕРЕНО: клавиатура для названия не открылась"
fi
to home

say ""
say "2. Уведомления запрещены"
# На экране уведомлений приложения первый переключатель главный. До Android 13 им и запрещаем.
flip_switch() { sleep 3; dump_ui; shot "ui-notifications-$1"; S input tap $(find_ui "class:Switch:0"); sleep 2; }
if ((API < 33)); then
  S am start -a android.settings.APP_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE "$PKG" >/dev/null
  flip_switch off
  to home
fi
check_sees "главный предупреждает об этом" "Уведомления выключены. Исправить"
arm 20
lock
if wait_for 60 ringing; then
  sleep 6
  if playing; then pass "звук будильника всё равно идёт"; else fail "звук будильника всё равно идёт"; fi
  if wait_for 8 ring_screen; then note "экран сигнала при запрете уведомлений: открылся"; else note "экран сигнала при запрете уведомлений: сам НЕ открывается"; fi
else
  fail "сигнал запускается без разрешения на уведомления"
fi
debug STOP; sleep 1
unlock
to home
tap "Уведомления выключены. Исправить"
check_sees "ссылка ведёт в настройки приложения" "Позвонить через минуту"
# Рамка вокруг нужной строки загорается на треть секунды при каждом нажатии, поэтому экран подряд снимает сам телефон.
# Её левый край в 12 dp от края экрана. В снимке до первой точки 16 байт, на точку 4.
read -r x y <<< "$(find_ui "Включить")"
frame=
for i in 1 2 3 4 5; do
  to home; dump_ui
  S "input tap $(find_ui "Уведомления выключены. Исправить"); for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
    screencap /data/local/tmp/frame; dd if=/data/local/tmp/frame bs=4 skip=$((4 + ${y:-0} * W + $(dp 12))) count=1 2>/dev/null | od -An -tu1
  done" > "$OUT/logs/frame-$i.txt"
  awk '$1 > 200 && $3 < 170 { seen = 1 } END { exit !seen }' "$OUT/logs/frame-$i.txt" && frame=1 && break
done
if [[ $frame ]]; then pass "нажали ещё раз: вокруг строки «Уведомления» мигнула рамка"; else note "НЕ ПРОВЕРЕНО: рамка мигнула быстрее, чем эмулятор рисует кадр"; fi
buttons=$(count_ui "Включить")
tap "Включить" # эта строка в настройках первая, кнопка открывает тот же экран телефона
flip_switch on
back
sleep 4
left=$(count_ui "Включить")
if ((left == buttons - 1)); then pass "настройки сразу видят выданное разрешение"; else
  fail "настройки сразу видят выданное разрешение (кнопок «Включить» было $buttons, стало $left)"; failed_shot; fi
to home
check_gone "после разрешения предупреждение пропало" "Уведомления выключены. Исправить"
if ((API >= 30)); then
  S cmd notification set_dnd none >/dev/null 2>&1; sleep 3
  check_sees "полная тишина «Не беспокоить»: главный предупреждает, что будильник не прозвучит" "Будильник заглушён. Исправить"
  shot ui-silenced
  S cmd notification set_dnd off >/dev/null 2>&1; sleep 3
  check_gone "режим выключили: предупреждение пропало" "Будильник заглушён. Исправить"
else
  note "НЕ ПРОВЕРЕНО: команды для полной тишины до Android 11 нет"
fi

say ""
say "3. Переключатель, сигнал при открытом приложении, отложенный"
tap "desc:Будильник 08:01"
check_state "переключатель выключает будильник" '^alarm 1 08:01 0 WEEKLY 12346 '
check_sees "главный говорит, что всё выключено" "Всё выключено"
shot ui-home-off
tap "desc:Будильник 08:01"
check_state "и включает обратно" '^alarm 1 08:01 1 WEEKLY 12346 '
to home
arm 15
if wait_for 45 ringing; then
  expect "при открытом приложении сигнал открывается на весь экран" wait_for 10 ring_screen
  sleep 6
  shot ui-ring-over-app
  expect "поверх него нет всплывающего уведомления" no_banner
  dismiss_by_sun
else
  fail "сигнал при открытом приложении запустился"
fi
debug STOP
to home
# Занятый эмулятор показывает экран сигнала не сразу, и раннее нажатие доходит до него с опозданием.
snooze_on_screen() { wait_for 10 ring_screen; wait_for 20 app_focused; sleep 2; tap_snooze; wait_for 20 silent_now; }
arm 15
lock
if wait_for 45 ringing; then
  expect "«Отложить» на экране сигнала замолкает" snooze_on_screen
  unlock
  to home
  check_sees "главный показывает, какой сигнал отложен" "Отложен: Проверка"
  check_countdown "и сколько до него ждать" "сегодня"
  shot ui-home-snoozed
  tap "Не звонить"
  check_no_state "«Не звонить» снимает повтор" '^snooze '
else
  fail "сигнал для проверки отложенного запустился"
  unlock
fi
debug STOP
to home
arm 15 10 --ez weekly true
lock
if wait_for 45 ringing; then
  snooze_on_screen
  unlock
  to home
  check_state "будильник отложен" '^snooze [0-9]+ 1 [0-9]+ '
  tap "desc:Будильник $(due_time)"
  check_no_state "выключили сам будильник: повтор снят вместе с ним" '^snooze '
  tap "$(due_time)"
  tap "Удалить будильник"
  check_sees "удаление переспрашивает" "Точно удалить?"
  tap "Точно удалить?"
  check_no_state "будильник удалён" 'Проверка'
else
  fail "сигнал для проверки отложенного по дням недели запустился"
  unlock
fi
debug STOP
home
# Отложили один, следом зазвонил и тоже отложен второй: прозвенеть потом должны оба.
snooze_next() {
  arm 15 2; lock
  wait_for 45 ringing && snooze_on_screen
}
banner_stays() { wait_for 30 banner_seen && sleep 5 && banner_seen; }
if snooze_next && snooze_next; then
  waiting=$(notified "Отложен до")
  if ((waiting == 2)); then pass "отложены два сигнала: уведомление у каждого своё"; else
    fail "отложены два сигнала: уведомление у каждого своё (их $waiting)"; fi
  S cmd statusbar expand-notifications; sleep 2; shot ui-two-snoozed; S cmd statusbar collapse
  unlock; home
  for which in первый второй; do
    expect "$which отложенный прозвенел" wait_for 150 ringing
    # Уведомление второго ещё висит, и рядом с ним Android 16 новое глушит: сразу или через три секунды.
    [[ $which == второй ]] || expect "его уведомление всплыло и не пропадает" banner_stays
    debug STOP; wait_for 10 silent_now
  done
  check_no_state "больше ничего не отложено" '^snooze '
  waiting=$(notified "Отложен до")
  if ((waiting == 0)); then pass "и уведомлений об отложенных не осталось"; else
    fail "и уведомлений об отложенных не осталось (их $waiting)"; fi
else
  fail "два сигнала для проверки отложенных запустились"; failed_shot; save_log two-snoozes
fi
debug STOP
unlock

say ""
say "4. Вкладка «Смены» и график 3/3"
to home
tap "Смены"
check_sees "график ещё не настроен" "График не настроен"
shot ui-shifts-empty
tap "Настроить график"
tap "3/3"
tap "2-й день"
tap "Перед дневной сменой"
check_sees "открылся барабан времени" "desc:Часы: *"
wheel_step Часы 1
back
check_sees "«Назад» закрывает барабан и не меняет время" "06:00"
tap "Перед дневной сменой"
wheel_step Часы 2
shot ui-wheel
tap "Готово"
check_sees "выбранное время видно в графике" "08:00"
tap "Сохранить график"
check_state "график 3/3 сохранён, сегодня второй рабочий день" '^plan DDDOOO 2027-03-09 08:00 17:30 1 -$'
check_sees "вкладка смен: следующий сигнал завтра" "Завтра в день"
check_countdown "отсчёт на вкладке смен" "в четверг"
shot ui-shifts-33
tap "Будильник"
check_sees "главный показывает ближайший из двух: смену" "Смена: завтра в день"
shot ui-home-both
tap "Смены"
tap "desc:Будить по сменам"
check_state "переключатель выключает звонки по сменам" '^plan DDDOOO \S+ 08:00 17:30 0 -$'
check_sees "вкладка смен говорит об этом" "Звонок по сменам выключен"
shot ui-shifts-off
tap "Будильник"
check_gone "и главный больше не ждёт смену" "Смена: завтра в день"
check_countdown "теперь ближайший обычный" "в четверг"
tap "Смены"
tap "desc:Будить по сменам"
check_state "и включает обратно" '^plan DDDOOO \S+ 08:00 17:30 1 -$'

say ""
say "5. Календарь: подмена и отпуск"
to shifts
tap "Календарь"
check_sees "открыт текущий месяц" "Март 2027"
tap "Четверг, 11 марта, дневная смена"
check_sees "у дня видно смену и время подъёма" "Дневная смена, подъём в 08:00"
shot ui-day-sheet
tap "Выходной"
PAUSE=0.3 tap "Готово"
check_countdown "после подмены посчитан новый сигнал" "в понедельник"
check_state "день сохранён как выходной" '^change 2027-03-11 O -$'
check_sees "в календаре он помечен изменённым" "Четверг, 11 марта, выходной, изменено"
check_sees "цикл не сдвинулся: 12-е по-прежнему выходной" "Пятница, 12 марта, выходной"
check_sees "цикл не сдвинулся: 15-е по-прежнему рабочий" "Понедельник, 15 марта, дневная смена"
shot ui-calendar-changed

tap "Четверг, 11 марта, выходной, изменено"
tap "Вернуть по графику"
tap "Готово"
check_no_state "«Вернуть по графику» убирает изменение" '^change 2027-03-11'

tap "Пятница, 12 марта, выходной"
tap "В ночь"
tap "Подъём в этот день"
check_sees "у дня можно задать своё время" "desc:Часы: *"
wheel_step Часы 1
tap "Готово"
tap "Готово"
check_state "подмена в ночь со своим временем сохранена" '^change 2027-03-12 N 18:30$'

tap "Отметить несколько дней"
tap "Понедельник, 15 марта, дневная смена"
tap "Вторник, 16 марта, дневная смена"
check_sees "счётчик отмеченных дней" "Выбрано: 2 дня"
shot ui-picking
tap "Выходные"
check_state "отпуск: первый день" '^change 2027-03-15 O -$'
check_state "отпуск: второй день" '^change 2027-03-16 O -$'

tap "desc:Следующий месяц"
check_sees "стрелка листает вперёд" "Апрель 2027"
tap "desc:Прошлый месяц"
check_sees "стрелка листает назад" "Март 2027"
S input swipe $((W * 80 / 100)) $((H * 40 / 100)) $((W * 20 / 100)) $((H * 40 / 100)) 250
sleep 1
check_sees "месяц листается пальцем" "Апрель 2027"
tap "desc:Назад"

say ""
say "6. График с ночными сменами, свой цикл и 5/2"
to shifts
# Название графика вверху и есть вход в него.
tap "График 3/3"
tap "С ночными"
tap "1-я ночь"
tap "+ выходной"
tap "Убрать последний день"
tap "Перед ночной сменой"
check_sees "у ночной смены своё время" "desc:Часы: *"
back
shot ui-graph-nights
PAUSE=0.3 tap "Сохранить график"
check_countdown "сигнал сегодня в ночную" "сегодня"
check_state "цикл 2 дня, 2 ночи, 4 выходных; сегодня первая ночь" '^plan DDNNOOOO 2027-03-08 08:00 17:30 1 -$'
check_state "отпуск остался на своей дате" '^change 2027-03-16 O -$'
check_state "подмена со своим временем осталась" '^change 2027-03-12 N 18:30$'
check_sees "вкладка смен: сегодня в ночь" "Сегодня в ночь"
shot ui-shifts-nights
tap "2 дня, 2 ночи, 4 дома"
tap "Свой"
tap "desc:Больше: Рабочих дней"
tap "desc:Больше: Рабочих дней"
tap "desc:Меньше: Выходных дней"
shot ui-graph-own
tap "Сохранить график"
check_state "свой цикл 6 через 1" '^plan DDDDDDO 2027-03-10 '
tap "График 6/1"
tap "5/2"
tap "Сохранить график"
check_state "пятидневка встаёт по дням недели (сегодня среда)" '^plan DDDDDOO 2027-03-08 '
tap "График 5/2"
tap "С ночными"
tap "desc:Назад"
tap "График 5/2"
check_gone "ушли без сохранения: черновик не остался" "+ выходной"
check_state "и график не изменился" '^plan DDDDDOO 2027-03-08 '
tap "desc:Назад"

say ""
say "7. Обычный будильник один раз и по датам"
to home
tap "Новый будильник"
tap "Один раз"
wheel_to Часы 7
check_countdown "видно, на какой день он встанет" "в четверг"
tap "Сохранить"
check_state "разовый стоит на завтра, мелодия, громкость и мягкий подъём как у прошлого будильника" '^alarm [0-9]+ 07:[0-9]{2} 1 ONCE - 2027-03-11 3 0 kapel 10:les - ?$'
check_sees "в списке видно, что он на один раз" "Один раз, завтра"
tap "desc:Будильник 07:*"
check_state "разовый выключается" '^alarm [0-9]+ 07:[0-9]{2} 0 ONCE '
tap "desc:Будильник 07:*"
check_state "и включается снова на ближайший раз" '^alarm [0-9]+ 07:[0-9]{2} 1 ONCE - 2027-03-11 '

tap "Новый будильник"
wheel_to Часы 6
tap "По датам"
check_sees "без отмеченных дней сохранить нельзя" "Отметьте хотя бы один день"
tap "Понедельник, 1 марта"
tap "Пятница, 19 марта"
tap "Суббота, 20 марта"
shot ui-dates
scroll_top
check_countdown "первый звонок в первую из отмеченных дат" "19 марта"
tap "Сохранить"
check_state "сохранены две даты, прошедшая не отмечается" '^alarm [0-9]+ 06:[0-9]{2} 1 DATES - 2027-03-19,2027-03-20 3 0 kapel 10:les - ?$'
check_sees "в списке видно ближайшую дату" "По датам: 19 марта"
shot ui-home-list
tap "06:*"
check_sees "открывается тот самый будильник" "desc:Часы: 6"
tap "Удалить будильник"
tap "Точно удалить?"
check_no_state "будильник по датам удалён" ' DATES '

say ""
say "8. Настройки"
to settings
shot ui-settings
tap "5 минут" # таких две, первая в «Отложить на»
tap "1 минуту"
tap "1 мин"
tap "desc:Вибрация"
check_state "отложить на 5 минут, звонить минуту, нарастать минуту, без вибрации" '^settings 5 60 0 SYSTEM 8 rassvet 5:tihoe 1$'
tap "Нет"
check_state "нарастание выключается" '^settings 5 0 0 SYSTEM 8 rassvet 5:tihoe 1$'
tap "1 мин"
tap_volume 1
check_state "громкость смен: самая тихая" '^settings 5 60 0 SYSTEM 1 rassvet 5:tihoe 1$'
tap_volume 10
check_state "громкость смен: самая громкая" '^settings 5 60 0 SYSTEM 10 rassvet 5:tihoe 1$'
shot ui-settings-volume
tap "Мягкий подъём"
tap "10 мин"
shot ui-settings-gentle
tap "Готово"
check_state "мягкий подъём перед сменами: за 10 минут" '^settings 5 60 0 SYSTEM 10 rassvet 10:tihoe 1$'
tap "Тёмная"
check_state "тёмная тема сохранена" '^settings 5 60 0 DARK '
shot ui-settings-dark
tap "Как в телефоне"
tap "Отправить отзыв"
expect "«Отправить отзыв» открывает почту телефона" wait_for 15 eval '! app_in_front'
sleep 3; shot ui-feedback
for i in 1 2 3; do app_in_front && break; back; done

say ""
say "9. Своя песня с телефона"
documents_in_front() { S dumpsys activity activities | grep -E 'ResumedActivity' | grep -qi 'documentsui'; }
# В системном окне файлов: сначала «Недавние», если там пусто, папка «Загрузки».
pick_file() {
  local at i
  wait_for 15 documents_in_front || return 1
  sleep 2
  for i in 1 2 3; do
    dump_ui; cp "$OUT/ui.xml" "$OUT/logs/files-$i.xml" 2>/dev/null; shot "ui-files-$i"
    at=$(find_ui "$1")
    if [[ -n $at ]]; then
      # В Android 11 это окно ждёт именно палец, а input tap не говорит, чем нажали. Поэтому там нажимает сам эмулятор.
      if ((API == 30)); then A emu event mouse $at 0 1; sleep 0.1; A emu event mouse $at 0 0; else S input tap $at; fi >/dev/null
      wait_for 20 app_in_front; return
    fi
    at=$(find_ui "desc:Show roots")
    [[ -n $at ]] || return 1
    S input tap $at; sleep 2
    dump_ui; at=$(find_ui "Downloads")
    [[ -n $at ]] || return 1
    S input tap $at; sleep 3
  done
  return 1
}
A push app/src/main/res/raw/marimba.ogg /sdcard/Download/MySong.ogg >/dev/null
S content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1
sleep 2
to settings
tap "Мелодия"
tap "Своя песня из файла"
if pick_file "MySong.ogg"; then
  pass "файл выбран в системном окне"
  check_sees "он появился среди мелодий" "desc:Удалить: MySong"
  check_state "и сразу выбран" '^settings .* own:MySong.ogg 10:tihoe 1$'
  expect "и сразу звучит" wait_for 6 playing
  shot ui-own-sound
  tap "Готово"
  arm 15
  if wait_for 45 ringing; then
    sleep 6
    source=$(playing_source)
    if playing && [[ $source == *"/sounds/MySong.ogg at "* ]]; then pass "сигнал звонит своим файлом"; else fail "сигнал звонит своим файлом (${source:-нет записи})"; fi
  else
    fail "сигнал со своим файлом запустился"
  fi
  debug STOP; sleep 2
  to settings
  tap "Мелодия"
  tap "desc:Удалить: MySong"
  check_sees "перед удалением сказано, что будет с будильниками" "Будильники с этой мелодией перейдут на «Рассвет»."
  tap "desc:Точно удалить: MySong"
  check_state "свой звук удалён, вместо него «Рассвет»" '^settings .* rassvet 10:tihoe [0-9]+$'
  check_gone "и из списка он пропал" "MySong"
else
  note "НЕ ПРОВЕРЕНО: до файла в системном окне добраться не удалось"
  for i in 1 2 3; do app_in_front && break; back; done
fi

say ""
say "10. Мелодия телефона"
# Настоящее время на время выбора: с часами, переведёнными в будущее, сертификаты сервера звуков
# выглядят просроченными, и системное окно не может скачать мелодию.
fake_date=$(S date +%m%d%H%M%Y.%S)
S date "$(date -u +%m%d%H%M%Y.%S)" >/dev/null

# Выбирает какой-нибудь звук в открытом системном окне. Возвращает 1, если сохранить не вышло.
# Окно выбора на разных телефонах своё: простой список или разделы со звуками.
pick_sound() {
  if [[ -n $(find_ui "class:CheckedTextView:2") ]]; then
    note "выбрана: $(find_ui "class:CheckedTextView:2" text)"
    S input tap $(find_ui "class:CheckedTextView:2"); sleep 2
    tap "id:button1"
    wait_for 20 app_in_front
  elif [[ -n $(find_ui "Pixel Sounds") ]]; then
    local row rx ry title
    S input tap $(find_ui "Pixel Sounds"); sleep 3
    dump_ui; cp "$OUT/ui.xml" "$OUT/logs/picker-list.xml" 2>/dev/null; shot ui-ringtones-list
    row=$(python3 -I - "$OUT/ui.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
rows = []
for node in ET.parse(sys.argv[1]).getroot().iter("node"):
    text = node.get("text") or ""
    top = int(re.findall(r"\d+", node.get("bounds"))[1])
    skip = text in ("", "Pixel Sounds", "Sounds", "Currently set") or re.fullmatch(r"\d+ Sounds?", text)
    if not skip and top > 300:
        x0, y0, x1, y1 = map(int, re.findall(r"\d+", node.get("bounds")))
        rows.append(((x0 + x1) // 2, (y0 + y1) // 2, text, node.get("resource-id", "").endswith("/track_title")))
rows = [r for r in rows if r[3]] or rows  # в новом окне, на Android 17, над звуками есть и другие надписи
if rows:
    x, y, text, _ = rows[min(2, len(rows) - 1)]
    print(x, y, text)
PY
)
    if [[ -n $row ]]; then
      read -r rx ry title <<< "$row"
      note "выбрана: $title"
      S input tap "$rx" "$ry"; sleep 3
    fi
    # Кнопка «Save» (на Android 12L и новее «SAVE») оживает, только когда выбранный звук загрузился.
    local save=save; [[ -n $(find_ui "id:action_button") ]] && save=action_button # так её зовут в новом окне
    save_ready() { dump_ui && grep -qE "resource-id=\"[^\"]*:id/$save\"[^>]* enabled=\"true\"" "$OUT/ui.xml"; }
    local ready=1
    wait_for 90 save_ready || ready=
    cp "$OUT/ui.xml" "$OUT/logs/picker-selected.xml" 2>/dev/null; shot ui-ringtones-selected
    [[ -n $ready ]] || return 1
    S input tap $(find_ui "id:$save")
    # Окно отдаёт выбор приложению в два шага. «Назад» посередине отменил бы его, поэтому ждём.
    wait_for 20 app_in_front
  else
    return 1
  fi
}

# Открывает системное окно, выбирает звук и возвращается. 2: окно не открылось, 1: не дало сохранить.
choose_sound() {
  tap "Мелодии телефона"
  sleep 3
  dump_ui
  shot ui-ringtones
  cp "$OUT/ui.xml" "$OUT/logs/ringtone-picker.xml" 2>/dev/null
  app_in_front && return 2
  local result=0 i
  pick_sound || result=1
  # Окно выбора может быть в несколько шагов.
  for i in 1 2 3; do app_in_front && break; back; done
  sleep 2
  return $result
}

to home # шторка с мелодиями осталась открытой: настройки должны открыться заново, уже без неё
to settings
tap "Мелодия"
choose_sound; chosen=$?
if ((chosen == 2)); then
  fail "открывается системный выбор мелодии"
else
  pass "открывается системный выбор мелодии"
  if ((chosen != 0)); then
    note "НЕ ПРОВЕРЕНО: системное окно так и не дало сохранить выбор, возврат мелодии из него не виден"
  elif app_in_front; then
    check_state "выбранная мелодия сохранена" '^settings .* content://'
    shot ui-phone-sound
    tap "Готово"
    arm 15
    if wait_for 45 ringing; then
      sleep 6
      source=$(playing_source)
      if playing && [[ -n $source && $source != "playing builtin"* ]]; then pass "выбранная мелодия играет на сигнале"; else fail "выбранная мелодия играет на сигнале"; fi
      note "что играет: ${source:-нет записи}"
    else
      fail "сигнал с выбранной мелодией запустился"
    fi
    debug STOP; sleep 2
    to settings
    tap "Мелодия"
    tap "Рассвет"
    check_state "встроенная мелодия возвращается" '^settings .* rassvet 10:tihoe [0-9]+$'
  else
    fail "из выбора мелодии удаётся вернуться в приложение"; failed_shot
  fi
fi
save_log picker
# Часы обратно. Сначала останавливаем приложение: иначе его «просроченный» будильник зазвонит сразу.
S am force-stop "$PKG"
sleep 1
S date "$fake_date" >/dev/null
open_app

say ""
say "11. Назад, перезапуск"
to home
tap "Смены"
tap "Календарь"
back
check_sees "«Назад» из календаря ведёт на смены" "desc:Будить по сменам"
back
check_sees "«Назад» со смен ведёт на главную вкладку" "Новый будильник"
back
if app_in_front; then fail "«Назад» с главной закрывает приложение"; else pass "«Назад» с главной закрывает приложение"; fi
S am force-stop "$PKG"
sleep 2
open_app
check_state "после перезапуска всё на месте" '^plan DDDDDOO '
expect "после принудительной остановки открытие приложения снова ставит будильник" wait_for 15 alarm_in_system

# ---------------------------------------------------------------------------
# Снимки для глаз: иконка, тёмная тема, крупный системный шрифт, маленький экран.
# Иконка среди чужих: список всех приложений открывается взмахом вверх, наша в нём последняя.
home
for i in 1 2 3; do
  S input swipe $((W / 2)) $((H * 70 / 100)) $((W / 2)) $((H * 20 / 100)) 300; sleep 3
  sees "Wakke" && break
done
shot ui-launcher
debug DEMO; sleep 2
# В тёмной теме отметка «сегодня» однажды слилась с цветом дневной смены.
S cmd uimode night yes >/dev/null; sleep 2
for screen in graph calendar; do
  to "$screen"; sleep 2
  shot "dark-$screen"
done
S cmd uimode night no >/dev/null; sleep 2
S settings put system font_scale 1.3 >/dev/null; sleep 2
for screen in home shifts graph calendar alarm:1 alarm:3 settings; do
  to "$screen"; sleep 2
  shot "big-font-${screen/:/-}"
done
to alarm:1; tap "Мелодия"; shot big-font-sounds
arm 15; lock
if wait_for 45 ringing; then wait_for 10 ring_screen; sleep 3; shot big-font-ring; fi
debug STOP; sleep 1; unlock
S settings put system font_scale 1.0 >/dev/null

# После смены размера система не сразу сообщает высоту своей нижней полосы: даём ей время.
S wm size 720x1280 >/dev/null; S wm density 320 >/dev/null; sleep 20; read_size
to home; sleep 5
for screen in home shifts graph calendar alarm:1 alarm:3; do
  to "$screen"; sleep 2
  shot "small-${screen/:/-}"
done
arm 15; lock
if wait_for 45 ringing; then wait_for 10 ring_screen; sleep 3; shot small-ring; fi
debug STOP; sleep 1; unlock
for screen in home shifts; do
  to "$screen"; sleep 3
  dump_ui
  read -r _ _ _ bottom <<< "$(find_ui "Смены" box)"
  if [[ -n ${bottom:-} ]] && ((bottom <= H - $(dp 30))); then
    pass "на маленьком экране вкладки не заезжают под системную полосу ($screen)"
  else
    fail "на маленьком экране вкладки не заезжают под системную полосу ($screen: низ подписи ${bottom:-?} из $H)"
  fi
done

# Худший случай: маленький экран и крупный шрифт вместе.
S settings put system font_scale 1.3 >/dev/null; sleep 2
for screen in home shifts graph alarm:1; do
  to "$screen"; sleep 2
  shot "small-big-${screen/:/-}"
done
arm 15; lock
if wait_for 45 ringing; then wait_for 10 ring_screen; sleep 3; shot small-big-ring; fi
debug STOP; sleep 1; unlock
S settings put system font_scale 1.0 >/dev/null
S wm size reset >/dev/null; S wm density reset >/dev/null; sleep 3; read_size
debug CLEAR

say ""
say "12. Телефон был выключен в минуту звонка"
# Здесь время настоящее: переведённые часы перезагрузку эмулятора не переживают.
S date "$(date -u +%m%d%H%M%Y.%S)" >/dev/null
sleep 2
home
arm 20
# Перезагрузка занимает дольше этих двадцати секунд: минута звонка проходит, пока телефон выключен.
A reboot
sleep 15
A wait-for-device
booted() { [[ $(S getprop sys.boot_completed) == 1 ]]; }
wait_for 240 booted
if wait_for 90 ringing; then
  pass "после включения пропущенный будильник всё равно звонит"
else
  fail "после включения пропущенный будильник всё равно звонит"
fi
if A logcat -d -s Smena | grep -q 'ringing now'; then
  pass "это догоняющий звонок: в назначенную минуту телефон был выключен"
else
  note "НЕ ПРОВЕРЕНО: перезагрузка уложилась в двадцать секунд, догоняющий звонок не понадобился"
fi
sleep 3
shot ui-catch-up
save_log catch-up
debug STOP; sleep 2
A root >/dev/null 2>&1; sleep 3; A wait-for-device
ensure_unlocked
later() { S date "$(date -u -d '+20 minutes' +%m%d%H%M%Y.%S)" >/dev/null; }
real_time() { S date "$(date -u +%m%d%H%M%Y.%S)" >/dev/null; sleep 2; }
not_rung() { (($(notified "Будильник не прозвенел") > 0)); }
# Часы перевели вперёд через минуту звонка: если Android отдаст этот звонок сразу, пропуском он не считается.
debug CLEAR; real_time
arm 120; later
if wait_for 30 ringing; then
  sleep 3
  if not_rung; then fail "часы перевели вперёд: будильник звонит, а не числится пропущенным"; else pass "часы перевели вперёд: будильник звонит, а не числится пропущенным"; fi
else
  expect "часы перевели вперёд, звонка не было: об этом пришло уведомление" not_rung
fi
save_log clock-forward
debug STOP; sleep 1
# Прошло больше четверти часа: звонить уже поздно, но сказать об этом надо.
debug CLEAR; real_time
arm 120 10 --ez weekly true
S am force-stop "$PKG"
later
open_app
expect "приложение остановили, звонок пропущен: об этом пришло уведомление" wait_for 15 not_rung
expect "звонить с таким опозданием не стал" silent_now
S cmd statusbar expand-notifications; sleep 2; shot ui-not-rung; S cmd statusbar collapse
save_log not-rung
debug CLEAR; real_time

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log ui-final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml" "$OUT/state.txt"
say ""
if ((FAILED)); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
