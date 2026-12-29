#!/usr/bin/env bash
# Проверка будильника на эмуляторе: срабатывает ли он во всех условиях из задания.
# Запускается из корня репозитория. Результат: report/report.txt, снимки и журналы рядом.
# Сборка здесь отладочная; релизную проверяет release-check.sh.
set -u
API=${1:-34}
. "$(dirname "$0")/lib.sh"

# ---------------------------------------------------------------------------

A wait-for-device
# Эмулятор при каждой загрузке возвращает пояс в UTC, поэтому весь прогон идёт в UTC:
# настоящий телефон свой пояс при перезагрузке не меняет.
S settings put global auto_time_zone 0 >/dev/null
# Чужие окна «приложение не отвечает» (лаунчер эмулятора) не должны закрывать экран.
hide_error_dialogs
S settings put system screen_off_timeout 1800000 >/dev/null
S settings put secure lock_screen_lock_after_timeout 0 >/dev/null
S cmd alarm set-timezone Etc/UTC >/dev/null 2>&1
# Эмулятор Android 9 шифрует весь диск, и с PIN он спрашивал бы его ещё до запуска системы, когда звонить некому.
# На телефоне это отдельный выбор, «Безопасный запуск».
((API >= 29)) || S settings put global require_password_to_decrypt 0
# Все ползунки громкости вниз или обратно. С Android 17 их двигает только приложение, открытое на экране.
sliders_low() { open_app; debug VOLUME --ez low "$1"; sleep 3; home; }
gone() { S am kill "$PKG"; sleep 2; [[ -z $(S pidof "$PKG") ]]; }
read_size
say "Эмулятор: Android API $API, экран ${W}x${H}, плотность $DENSITY"

# Даём системе договорить загрузку: экран блокировки и BOOT_COMPLETED приходят не сразу.
sleep 30
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"
# Системный будильничный звук: мелодия, которую выбрал бы человек. Сразу после загрузки
# система ещё собирает список своих звуков, поэтому ждём, пока он появится.
find_system_sound() {
  local id
  id=$(S content query --uri content://media/internal/audio/media --projection _id --where is_alarm=1 \
    | grep -oE '_id=[0-9]+' | tail -1 | cut -d= -f2)
  [[ -n $id ]] && system_sound="content://media/internal/audio/media/$id"
}
system_sound=
# Android 11 однажды и за две минуты их не собрал: тогда просим сами.
wait_for 120 find_system_sound || { S content call --uri content://media --method scan_volume --arg internal >/dev/null 2>&1; wait_for 180 find_system_sound; } ||
  note "системных звуков будильника нет"

say ""
say "0. Обновление поверх прежней версии"
if [[ -s out/apk/smena-old-debug.apk ]] && A install -r -g out/apk/smena-old-debug.apk >/dev/null; then
  # Пока приложение ни разу не открывали, Android не передаёт ему команд.
  open_app; home
  debug DEMO; sleep 2
  debug MELODY --es uri "$system_sound"; sleep 3
  debug LOUD --ei volume 3 --ei ramp 60; sleep 1
  state
  if grep -q "^settings 10 60 1 SYSTEM 3 $system_sound 5:tihoe 10\$" "$OUT/state.txt"; then
    note "стояла версия $(version) с графиком, обычными будильниками, выбранной мелодией и громкостью"
  else
    fail "прежняя версия подготовлена к обновлению"
    note "что она сохранила: $(tr '\n' ';' < "$OUT/state.txt")"
  fi
  # В «smena 6» у отложенного записано, сам ли он отложился. Отложенных здесь нет, меняется только номер.
  sed 's/^smena 5$/smena 6/' "$OUT/state.txt" > "$OUT/state-old.txt"
  clear_log
  if A install -r -g out/apk/smena-debug.apk >/dev/null; then
    pass "новая версия $(version) ставится поверх, ничего удалять не нужно"
  else
    fail "новая версия ставится поверх, ничего удалять не нужно"
  fi
  expect "сразу после обновления, не открывая приложение, будильник стоит" wait_for 30 alarm_in_system
  state
  if lost=$(diff "$OUT/state-old.txt" "$OUT/state.txt"); then pass "график, будильники, мелодия, громкость и настройки остались прежними"; else
    fail "график, будильники, мелодия, громкость и настройки остались прежними"; note "$lost"; fi
  # Заявку от прежней версии приложение после обновления снимает и ставит свою: она тоже должна быть срочной.
  urgent() { S dumpsys activity intents "$PKG" | grep -qE 'smena\.FIRE flg=0x1[0-9a-f]{7} '; }
  expect "сигнал помечен срочным" wait_for 30 urgent
  arm 20
  # Держим занятой общую очередь сообщений Android, как другие приложения сразу после включения телефона:
  # на Android 13 и раньше несрочный сигнал в ней застревает.
  busy() { [[ -n $(S pidof "$PKG:busy") ]]; }
  S am broadcast -n "$PKG/.debug.BusyReceiver" --ei seconds 35 >/dev/null &
  wait_for 10 busy
  debug STATE &
  if wait_for 60 ringing; then
    if ((API < 34)); then
      expect "Android занят другими приложениями: обычное сообщение ещё ждёт" \
        bash -c '! adb logcat -d -s Smena | sed "1,/debug arm/d" | grep -q " state smena"'
    fi
    check_on_time "звонит вовремя"
    sleep 5
    if A logcat -d -s Smena | grep -q 'playing file://.*/melody/'; then pass "и звонит прежней мелодией из её копии"; else fail "и звонит прежней мелодией из её копии"; fi
  else
    fail "после обновления сигнал запускается"
  fi
  debug STOP; sleep 1
  save_log update
else
  note "НЕ ПРОВЕРЕНО: прежней версии под рукой нет"
  A install -r -g out/apk/smena-debug.apk >/dev/null || { fail "установка APK"; exit 1; }
fi
APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
clear_log
open_app
shot 01-first-start
app_resumed() { S dumpsys activity activities | grep -E 'ResumedActivity' | grep -q "$PKG/.ui.MainActivity"; }
expect "приложение запускается" wait_for 15 app_resumed

say ""
say "1. Телефон в руках, приложение свёрнуто"
debug CLEAR; ensure_unlocked; home
arm 30
expect "телефон разблокирован" unlocked_now
if expect_alarm unlocked 75; then
  if ring_screen; then
    note "сигнал открылся на весь экран"
  else
    note "показано всплывающее уведомление: так Android поступает, пока телефоном пользуются"
  fi
fi
S cmd statusbar expand-notifications; sleep 2
shot unlocked-shade
if tap_text "Выключить"; then
  expect "кнопка «Выключить» в уведомлении работает" wait_for 15 silent_now
else
  note "кнопку в шторке нажать не удалось (не нашлась на снимке экрана)"
fi
S cmd statusbar collapse
debug STOP; sleep 2

say ""
say "1а. Приложение открыто: уведомление о сигнале не закрывает экран сигнала"
debug CLEAR; home; open_app
arm 20
if wait_for 60 ringing; then
  expect "экран сигнала открылся сам" wait_for 15 ring_screen
  sleep 6
  shot in-app; save_headsup in-app
  expect "поверх него нет всплывающего уведомления" no_banner
  home
  # Эмулятор бывает медленным: уведомлению даём время показаться.
  expect "ушли домой, не выключив: уведомление снова всплыло" wait_for 30 banner_seen
  shot in-app-left; save_headsup left
  expect "сигнал всё ещё звонит" ringing
  open_app
  expect "приложение вернуло на экран сигнала" wait_for 15 ring_screen
  sleep 6
  shot in-app-again; save_headsup again
  expect "и уведомление снова убралось" no_banner
  S input keyevent KEYCODE_SLEEP; sleep 5; S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 4
  expect "после гашения и включения экрана сигнал на месте" wait_for 15 ring_screen
  dismiss_by_sun
else
  fail "сигнал запустился"
  save_log in-app
fi
debug STOP; sleep 2; home

say ""
say "2. Заблокированный экран (PIN)"
debug CLEAR; home
# PIN ставим здесь: первому сценарию нужен открытый телефон, без лишних поводов для сбоя.
S locksettings set-pin "$PIN" >/dev/null
sleep 2
arm 30; lock
expect "телефон действительно заблокирован" wait_for 15 keyguard # сразу после запуска эмулятор за 6 секунд не успевает
if expect_alarm locked 75; then
  expect_full_screen
  S input tap $((W / 2)) $((H * 50 / 100)); sleep 2
  expect "простое касание сигнал не выключает" ringing
  short_swipe; sleep 2
  expect "короткий случайный свайп не выключает" ringing
  # Как кнопкой питания. Без wm dismiss-keyguard: оно открыло бы набор PIN поверх звонка.
  S input keyevent KEYCODE_SLEEP; sleep 5; S input keyevent KEYCODE_WAKEUP; sleep 4
  expect "погасили и включили экран: сигнал на месте" wait_for 15 ring_screen
  dismiss_by_sun
  shot locked-after
fi
debug STOP; unlock

say ""
say "2а. Телефоном пользовались, сигнал пришёл уведомлением, и телефон заперли кнопкой"
debug CLEAR; home
arm 15
if expect_alarm in-use 60; then
  S input keyevent KEYCODE_SLEEP
  lit_ring_screen() { screen_on && ring_screen; }
  expect "экран сигнала открылся сам" wait_for 25 lit_ring_screen # Android 14 его не открывает, см. RingService.reopen
  sleep 2; shot in-use-locked
  dismiss_by_sun
fi
debug STOP; unlock

say ""
say "3. Звук на телефоне убран: звонок, уведомления и музыка на нуле, будильник в самом низу"
debug CLEAR; home
# Звонок в ноль приложению можно убрать только с доступом к «Не беспокоить»: даём на время проверки.
S cmd notification allow_dnd "$PKG" >/dev/null 2>&1
sliders_low true
all_lowest() { local s; for s in 2 5 3 4; do [[ -n $(stream_level $s) && $(stream_level $s) == $(stream_floor $s) ]] || return 1; done; }
note "перед сигналом: звонок $(stream_level 2), уведомления $(stream_level 5), музыка $(stream_level 3), будильник $(stream_level 4)"
# Ноль для будильника Android не принимает: самое низкое положение его ползунка выше нуля.
expect "все ползунки действительно в самом низу" all_lowest
floor=$(stream_floor 4); floor=${floor:-1}
mode=$(ringer)
if [[ $mode == SILENT || $mode == VIBRATE ]]; then pass "звонок выключен (режим $mode)"; else note "режим звонка: ${mode:-не прочитался}"; fi
arm 30; lock
if expect_alarm silent 75; then
  expect_full_screen
  level=$(stream_level 4)
  note "громкость будильника во время сигнала: ${level:-не прочиталась}"
  expect "приложение само подняло громкость будильника" test "${level:-0}" -gt "$floor"
  dismiss_by_sun
  sleep 2
  expect "после сигнала громкость вернулась, как была" test "$(stream_level 4)" = "$floor"
fi
debug STOP; unlock
sliders_low false
S cmd notification disallow_dnd "$PKG" >/dev/null 2>&1

say ""
say "3а. Громкость, выбранная в приложении"
debug CLEAR; home
before=$(stream_level 4)
debug LOUD --ei volume 1 --ei ramp 0; sleep 1
arm 30; lock
if expect_alarm volume-1 75; then
  expect_full_screen
  expect "ползунок телефона на время сигнала на самом верху ($(stream_level 4) из $(stream_top 4))" test "$(stream_level 4)" = "$(stream_top 4)"
  # Полная громкость это 0 дБ, шаг выбора 5 дБ.
  check_loudness "1 из 10 еле слышно" -47 -43
  dismiss_by_sun
  sleep 2
  expect "после сигнала ползунок вернулся, как был ($before)" test "$(stream_level 4)" = "$before"
fi
debug STOP; unlock
debug LOUD --ei volume 10 --ei ramp 60; sleep 1
arm 30; lock
if expect_alarm volume-10 75; then
  check_loudness "10 из 10 с нарастанием начинается тихо" -25 -5
  sleep 55
  check_loudness "и доходит до полной громкости" -1 1
  dismiss_by_sun
fi
debug STOP; unlock

say ""
say "4. «Не беспокоить»"
debug CLEAR; home
set_dnd priority
dnd() { [[ $(S settings get global zen_mode) == "$1" ]]; }
expect "«Не беспокоить» действительно включён" wait_for 15 dnd 1
arm 30; lock
if expect_alarm dnd 75; then
  expect_full_screen
  dismiss_by_sun
fi
debug STOP; unlock
set_dnd off
expect "«Не беспокоить» снова выключен" wait_for 15 dnd 0

say ""
say "5. Режим энергосбережения"
debug CLEAR; home
S dumpsys battery unplug
# Режим включается, только когда система уже знает, что зарядка отключена: пробуем несколько раз.
saver_on() { S cmd power set-mode 1 >/dev/null; sleep 2; [[ $(S settings get global low_power) == 1 ]]; }
expect "энергосбережение действительно включено" wait_for 40 saver_on
arm 30; lock
if expect_alarm battery-saver 90; then
  expect "во время сигнала энергосбережение всё ещё включено" test "$(S settings get global low_power)" = 1
  expect_full_screen
  dismiss_by_sun
fi
S cmd power set-mode 0 >/dev/null
S dumpsys battery reset
debug STOP; unlock

say ""
say "5а. Батарея в режиме «Ограничено»: работа в фоне запрещена"
debug CLEAR; home
S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND ignore
# До Android 14 служба звонка в этом режиме остаётся в фоне, а своё уведомление приложение показывает и убирает само.
((API >= 34)) || RING_SIGN='ServiceRecord{.*RingService'
arm 30; lock
# Как ночью: приложением давно не пользовались. Иначе система ещё минуту относится к нему мягче.
S am make-uid-idle "$PKG" >/dev/null
if expect_alarm restricted 75; then
  expect_full_screen
  dismiss_by_sun
  ring_note_gone() { (($(notified "Проверка") == 0)); }
  expect "и уведомления о звонке больше нет" wait_for 10 ring_note_gone
fi
debug STOP; unlock
RING_SIGN=
# Предупреждение видно, только когда впереди есть звонок.
arm 3000
warned() { sees "Сигнал под угрозой. Исправить"; }
open_app --es screen home
expect "главный экран об этом предупреждает" wait_for 15 warned
tap_text "Сигнал под угрозой. Исправить"
expect "нажали на предупреждение: видно, что исправить" wait_for 15 sees "Работа в фоне запрещена"
shot restricted-settings
S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow
open_app --es screen home
if warned; then fail "разрешили: предупреждение пропало"; else pass "разрешили: предупреждение пропало"; fi
home

say ""
say "6. Глубокий сон системы (Doze)"
debug CLEAR; home
# Android сам выводит телефон из глубокого сна за 2–15 минут до будильника и не даёт уснуть,
# если до него меньше получаса. Чтобы проверить худший случай, оба запаса здесь убраны.
A root >/dev/null 2>&1; sleep 3; A wait-for-device
S device_config put alarm_manager min_device_idle_fuzz 0 >/dev/null
S device_config put alarm_manager max_device_idle_fuzz 0 >/dev/null
S device_config put device_idle min_time_to_alarm 1000 >/dev/null
S settings put global device_idle_constants min_time_to_alarm=1000 >/dev/null
S dumpsys deviceidle enable all >/dev/null
# До Android 12 первый запас не убрать: перед будильником телефон ненадолго просыпается. Усыпляем ещё раз перед самой проверкой.
# А второй на Android 9 сервисы Google могут вернуть посреди проверки, тогда телефон не уснёт. Поэтому убираем его заново.
deep() {
  if ((API < 31)); then
    S settings put global device_idle_constants min_time_to_alarm=1000 >/dev/null; sleep 1
    S dumpsys deviceidle force-idle deep >/dev/null
  fi
  S dumpsys deviceidle get deep
}
sleep 3
arm 60; lock
S dumpsys battery unplug
forced=$(S dumpsys deviceidle force-idle deep)
# Смотрим не сразу после усыпления, а за несколько секунд до сигнала.
left=$((DUE - $(S date +%s) - 6))
((left > 0)) && sleep "$left"
state=$(deep)
if [[ $state == IDLE ]]; then
  pass "за несколько секунд до сигнала телефон в глубоком сне"
else
  fail "за несколько секунд до сигнала телефон в глубоком сне (состояние $state: $forced)"
  { S dumpsys deviceidle; S device_config list alarm_manager; S device_config list device_idle; } > "$OUT/logs/doze-state.txt"
fi
if expect_alarm doze 120; then
  expect_full_screen
  dismiss_by_sun
fi
S dumpsys deviceidle unforce >/dev/null
debug STOP; unlock

say ""
say "6а. Мягкий подъём в глубоком сне: тихая музыка за минуту до звонка, потом сам звонок"
debug CLEAR; home
# С Android 17 система глушит звук из фона. Для проверки просим её делать это без поблажек.
((API >= 37)) && S cmd audio set-enable-hardening enable >/dev/null 2>&1
arm 100 10 --ei gentle 1; lock
forced=$(S dumpsys deviceidle force-idle deep)
wait_until_left 66
state=$(deep)
expect "перед музыкой телефон в глубоком сне ($state)" test "$state" = IDLE
if wait_for 30 music_on; then
  pass "музыка началась раньше звонка на $((DUE - $(S date +%s))) с"
  expect "открыт её экран" wait_for 10 quiet_screen
  expect "звук идёт по каналу будильника" playing
  # Громкость будильника 8, это -10 дБ, а музыка ещё на 34 дБ тише. К самому звонку остаётся 10.
  check_loudness "сначала еле слышно" -46 -36
  sleep 4 # Android 17 рисует экран дольше, чем идёт замер
  shot gentle-music
  S input keyevent KEYCODE_SLEEP
  wait_until_left 12
  dark_and_playing() { ! screen_on && playing; }
  expect "экран погас, а музыка играет дальше" dark_and_playing
  check_loudness "и к концу она громче" -28 -20
  ((API >= 37)) && note "жалобы Android на звук из фона: $(A logcat -d | grep -i 'AudioHardening' | grep -c "$PKG")"
  save_log gentle-music
  if expect_alarm gentle-ring 45; then
    expect_full_screen
    check_loudness "звонок сразу на своей громкости" -11 -9
    dismiss_by_sun
  fi
else
  fail "музыка началась до звонка"
  save_log gentle-music
  S dumpsys alarm | grep -B3 -A8 "$PKG" > "$OUT/logs/gentle-alarm.txt"
fi
S dumpsys deviceidle unforce >/dev/null
debug STOP; unlock

say ""
say "6б. Восемь тяжёлых ночей подряд: глубокий сон, энергосбережение, «Не беспокоить», процесса приложения нет"
debug CLEAR; home
set_dnd priority
expect "«Не беспокоить» и энергосбережение включены" wait_for 40 eval 'saver_on && dnd 1'
deep_and_gone() { [[ $(deep) == IDLE && -z $(S pidof "$PKG") ]]; }
for night in 1 2 3 4 5 6 7 8; do
  arm 45; lock
  wait_for 10 gone
  S dumpsys deviceidle force-idle deep >/dev/null
  wait_until_left 5
  expect "ночь $night: телефон спит глубоко, процесса нет" deep_and_gone
  expect_alarm "night-$night" 60 && expect_full_screen
  debug STOP; wait_for 10 silent_now
  S dumpsys deviceidle unforce >/dev/null
done
unlock
S cmd power set-mode 0 >/dev/null
set_dnd off
S settings delete global device_idle_constants >/dev/null
S device_config delete device_idle min_time_to_alarm >/dev/null
S device_config delete alarm_manager min_device_idle_fuzz >/dev/null
S device_config delete alarm_manager max_device_idle_fuzz >/dev/null
S dumpsys battery reset
debug STOP; unlock

say ""
say "7. Процесс приложения убит"
debug CLEAR; home
arm 45
sleep 2
S am kill "$PKG"; sleep 2
expect "процесс действительно остановлен" test -z "$(S pidof "$PKG")"
lock
if expect_alarm killed 90; then
  expect_full_screen
  dismiss_by_sun
fi
debug STOP; unlock

say ""
say "7а. Приложение упало посреди сигнала"
debug CLEAR; home
arm 30; lock
if expect_alarm crash-first 75; then
  # Процессы убивает только root, он включён в сценарии 6.
  crashed=$SECONDS
  S kill -9 "$(S pidof "$PKG")"; sleep 2
  # Службу поднимает сама система. Не подняла: не позже чем через две минуты зазвонит запасной.
  wait_for 130 playing && note "звук вернулся через $((SECONDS - crashed)) с"
  DUE=
  if expect_alarm crash-again 5; then
    expect_full_screen
    dismiss_by_sun
  fi
  check_no_state "выключили: запасного больше нет" '^snooze '
fi
debug STOP; unlock

say ""
say "8. Отложить"
debug CLEAR; home
arm 30 1; lock
if expect_alarm snooze-first 75; then
  tap_snooze
  expect "кнопка «Отложить» замолкает" wait_for 15 silent_now
  expect "повтор стоит в системе" alarm_in_system
  DUE=
  note "ждём повтор через минуту"
  if expect_alarm snooze-again 100; then
    expect_full_screen
    dismiss_by_sun
  fi
fi
debug STOP; unlock

say ""
say "8а. Обычный будильник по дням недели"
debug CLEAR; home
arm 30 10 --ez weekly true; lock
if expect_alarm weekly 75; then
  expect_full_screen
  # Оборвётся этот звонок, прозвенит запасной: пока сигнал не выключили, он ближайший в системе.
  spare=$(($(date -u -d "$(last_armed)" +%s) - $(S date +%s)))
  expect "пока звонит, рядом стоит запасной, через $spare с" test "$spare" -gt 40 -a "$spare" -le 110
  dismiss_by_sun
  tomorrow=$(date -u -d "@$((DUE + 86400))" +%Y-%m-%dT%H:%M:%SZ)
  expect "выключили: следующий раз стоит на завтра, на то же время" test "$(last_armed)" = "$tomorrow"
fi
check_state "будильник остался включённым" '^alarm 1 [0-9:]+ 1 WEEKLY 1234567 '
debug STOP; unlock

say ""
say "8б. Встали под тихую музыку и подняли солнце: сегодня больше не звонит"
not_rung() { (($(notified "не прозвен") > 0)); }
debug CLEAR; home
arm 75 10 --ez weekly true --ei gentle 1; lock
if wait_for 60 music_on && wait_for 10 quiet_screen; then
  sleep 8 # первый кадр эмулятор рисует до 7 секунд, а до него касания на экран не попадают
  dismiss_by_sun
  tomorrow=$(date -u -d "@$((DUE + 86400))" +%Y-%m-%dT%H:%M:%SZ)
  expect "следующий раз уже стоит на завтра" test "$(last_armed)" = "$tomorrow"
  wait_until_left -10
  still() { silent_now && ! rang && ! not_rung; }
  expect "время звонка прошло: тишина, и пропущенным он не считается" still
else
  fail "экран тихой музыки открылся"
fi
save_log gentle-up # до check_state: он очищает журнал
check_state "будильник остался включённым" '^alarm 1 [0-9:]+ 1 WEEKLY 1234567 '
debug STOP; unlock

say ""
say "8в. «Ещё посплю» под тихую музыку, потом процесс приложения убит"
debug CLEAR; home
arm 75 10 --ei gentle 1; lock
if wait_for 60 music_on && wait_for 10 quiet_screen; then
  sleep 8
  tap_snooze # большая кнопка у обоих экранов на одном месте
  expect "музыка замолчала" wait_for 15 silent_now
  expect "процесс действительно остановлен" wait_for 20 gone
  if expect_alarm gentle-more-sleep 95; then
    expect_full_screen
    dismiss_by_sun
  fi
else
  fail "экран тихой музыки открылся"
fi
debug STOP; unlock

say ""
say "8г. Приложение упало посреди тихой музыки"
debug CLEAR; home
before=$(stream_level 4)
volume_back() { [[ $(stream_level 4) == "$before" ]]; }
arm 75 10 --ei gentle 1
if wait_for 60 music_on; then
  sleep 3
  S cmd statusbar expand-notifications; sleep 2; shot gentle-shade
  expect "в шторке написано, когда зазвонит" sees "Зазвонит в *"
  S cmd statusbar collapse
  # Процессы убивает только root, он включён в сценарии 6.
  S kill -9 "$(S pidof "$PKG")"; sleep 2
  expect "процесс действительно упал" test -z "$(S pidof "$PKG")"
  if expect_alarm gentle-crash 95; then
    debug STOP
    expect "сигнал выключился" wait_for 15 silent_now
  fi
  open_app
  expect "ползунок громкости вернулся, как был ($before)" wait_for 15 volume_back
else
  fail "тихая музыка началась"
fi
debug STOP; home

say ""
say "8д. Виджет на рабочем столе"
# Весь виджет одна картинка, а слова с неё есть в описании.
widget() { wait_for 10 dump_ui; grep -oE 'content-desc="[^"]*(до звонка в [0-9]{2}:[0-9]{2}|Звонка не будет)"' "$OUT/ui.xml" | head -1 | cut -d'"' -f2; }
widget_says() { [[ $(widget) == *"$1" ]]; }
widget_changed() { local now; now=$(widget); [[ -n $now && $now != "$before" ]]; }
find_widget() { # лаунчер мог поставить его не на первую страницу
  local i
  home
  for i in 1 2 3; do
    [[ -n $(widget) ]] && return 0
    S input swipe $((W * 80 / 100)) $((H / 2)) $((W * 20 / 100)) $((H / 2)) 300; sleep 2
  done
  return 1
}
debug CLEAR; home; open_app
debug WIDGET; sleep 5
shot widget-ask
# «Add to Home screen» пробуем последней: в Android 12 это кнопка, а в 10 и 11 заголовок этого же окна.
wait_for 20 tap_text "Add to home screen" || tap_text "Add automatically" || tap_text "ADD AUTOMATICALLY" \
  || tap_text "Add to Home screen"
sleep 3
if find_widget; then
  pass "виджет встал на рабочий стол"
  expect "звонить нечему, так и написано" widget_says "Звонка не будет"
  arm 3000
  expect "поставили будильник, и он сразу на виджете" wait_for 20 widget_says "до звонка в $(due_time)"
  shot widget
  before=$(widget)
  # Проверочный звонок не на ровной минуте: в первую из них «50 мин» ещё верно, меняется со второй.
  expect "время на нём меняется само" wait_for 130 widget_changed
  S dumpsys battery unplug
  expect "энергосбережение включено" wait_for 40 saver_on
  # Энергосбережение меняет тему, и рабочий стол Android 17 от этого возвращается на первую страницу.
  find_widget
  before=$(widget)
  # До Android 12 в энергосбережении он может отстать, так и сказано в README.
  ((API < 31)) || expect "и в энергосбережении меняется каждую минуту" wait_for 75 widget_changed
  S cmd power set-mode 0 >/dev/null
  S dumpsys battery reset
  find_widget
  S input tap $(find_ui "desc:$(widget)")
  expect "нажатие открывает приложение" wait_for 15 app_resumed
  # Пока экран погашен, виджет не обновляется. Его минута приходит вместе со звонком и не должна его задержать.
  debug CLEAR; home
  arm 75; lock
  if expect_alarm widget-ring 120; then
    tap_snooze
    expect "кнопка «Отложить» замолкает" wait_for 15 silent_now
    unlock; find_widget
    expect "и на виджете теперь отложенный звонок" wait_for 20 widget_says "до звонка в $(date -u -d "@$(snoozed_until)" +%H:%M)"
  fi
  debug STOP; unlock
else
  fail "виджет встал на рабочий стол"
  shot widget-missing
fi

say ""
say "8е. Никто не отзывается: звонит минуту, откладывается сам, после третьего повтора замолкает"
debug CLEAR; home
arm 30 1 --ei ring 1; lock
for turn in 1 2 3 4; do
  expect_alarm "unanswered-$turn" 100 || break
  expect_full_screen
  DUE= # у повторов своего срока в журнале нет
  expect "через минуту замолчал сам" wait_for 75 silent_now
  lock # к следующему разу экран погас, как ночью
done
save_log unanswered # до check_no_state: он очищает журнал
gaps=$(awk '/ fired / { if (last) printf "%.0f ", $1 - last; last = $1 }' "$OUT/logs/unanswered.txt")
expect "от звонка до звонка две минуты, минута звонка и минута тишины: ${gaps}с" \
  grep -qE '^(1[12][0-9] ){3}$' <<< "$gaps"
not_dismissed() { (($(notified "Будильник не выключили") > 0)); }
expect "об этом пришло уведомление" wait_for 10 not_dismissed
check_no_state "повторов больше не будет" '^snooze '
debug STOP; unlock

say ""
say "8ж. На один будильник не отозвались, другой выключили: первый больше не возвращается"
debug CLEAR; home
arm 30 3 --ei ring 1; lock
if expect_alarm slept-through 75; then
  expect "через минуту замолчал сам" wait_for 75 silent_now
  back=$(snoozed_until)
  expect "и отложился" test "$(notified "Отложен до")" = 1
  arm 30 3; lock
  if expect_alarm got-up 75; then
    expect_full_screen
    dismiss_by_sun
    check_no_state "выключили другой: первый больше не ждёт" '^snooze '
    expect "и «Отложен до» пропало" test "$(notified "Отложен до")" = 0
    # Он замолчал за три минуты до того, как должен был вернуться.
    told() { S dumpsys notification --noredact | grep -q "android.text=.*звонил до $1"; }
    hushed=$(date -u -d "@$((back - 180))" +%H:%M)
    expect "вместо него: не выключили, звонил до $hushed" wait_for 10 told "$hushed"
    DUE=$back; wait_until_left -10
    still() { silent_now && ! rang; }
    expect "и в свой срок он не зазвонил" still
  fi
fi
debug STOP; unlock

say ""
say "9. Перезагрузка в беззвучном режиме, телефон после неё не разблокирован"
debug CLEAR; home
clear_log
# На одной версии Android мелодия из телефона, на другой свой файл: до разблокировки должны играть обе.
if ((API >= 37)); then
  debug OWN; sleep 4
  expect "свой файл добавлен и выбран" bash -c 'adb logcat -d -s Smena | grep -q "debug own Added"'
  own_path=/sounds/
else
  debug MELODY --es uri "$system_sound"; sleep 3
  expect "мелодия телефона выбрана и скопирована" bash -c 'adb logcat -d -s Smena | grep -q "debug melody kept=true"'
  own_path=/melody/
fi
arm 240
# Служба звука читает этот режим при загрузке.
S settings put global mode_ringer 0 >/dev/null
sleep 3
# Памяти, закрытой до первой разблокировки, у эмулятора Android 9 нет: команда изображает её и сама перезагружает.
if ((API >= 29)); then A reboot; else S sm set-emulate-fbe true; fi
sleep 15
A wait-for-device
wait_for 240 bash -c '[[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r") == 1 ]]'
sleep 15
user=$(S dumpsys activity | grep -m1 -oE 'RUNNING_LOCKED|RUNNING_UNLOCKED|RUNNING_UNLOCKING')
note "пользователь после загрузки: ${user:-не прочитался}"
expect "после перезагрузки телефон ещё ни разу не разблокирован" test "$user" = RUNNING_LOCKED
mode=$(ringer)
if [[ $mode == SILENT ]]; then pass "беззвучный режим включён"; else note "режим звонка после загрузки: ${mode:-не прочитался}"; fi
expect "будильник восстановлен после перезагрузки" wait_for 30 alarm_in_system
lock
if expect_alarm reboot 240; then
  expect "до разблокировки играет выбранная мелодия, а не запасная" \
    bash -c "adb logcat -d -s Smena | grep -q 'playing file://.*$own_path'"
  expect_full_screen
  dismiss_by_sun
fi
debug STOP
unlock
# Возвращаем звук звонка: из беззвучного режима это можно только с доступом к «Не беспокоить».
S cmd notification allow_dnd "$PKG" >/dev/null 2>&1
sliders_low false
S cmd notification disallow_dnd "$PKG" >/dev/null 2>&1

say ""
say "9а. Перезагрузка посреди сигнала"
debug CLEAR; home
before=$(stream_level 4)
arm 25; lock
expect_alarm reboot-first 75
expect "ползунок будильника на время сигнала поднят (был $before)" test "$(stream_level 4)" = "$(stream_top 4)"
A reboot
sleep 15
A wait-for-device
wait_for 240 bash -c '[[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r") == 1 ]]'
note "сигнал оборвался, телефон ещё не разблокирован: ждём, что зазвонит снова"
DUE=
if expect_alarm reboot-again 150; then
  expect_full_screen
  dismiss_by_sun
fi
# Android 17 не даёт приложению в фоне менять громкость: там она возвращается, когда приложение откроют.
((API >= 37)) || expect "после перезагрузки ползунок вернулся" wait_for 60 volume_back
sleep 15
unlock; open_app
expect "когда приложение открыли, ползунок стоит как был" wait_for 15 volume_back
save_log reboot-ringing
# Рабочий стол после разблокировки сам загружается не сразу.
expect "виджет после перезагрузок снова рисуется" wait_for 60 find_widget

say ""
say "10. Смена часового пояса"
# Запись от прежней команды бывает с опозданием и попадает в тот же журнал: ждём ту, что после смены пояса.
rearmed() { A logcat -d -s Smena | sed '0,/TIMEZONE_CHANGED/d' | grep -qE 'armed |nothing to arm'; }
to_zone() { clear_log; S cmd alarm set-timezone "$1" >/dev/null; wait_for 90 rearmed; }
stands_at() { [[ $(last_armed) == "$(date -u -d "@$1" +%Y-%m-%dT%H:%M:%SZ)" ]]; }
# Каждый день, первый раз через полчаса. В Лагосе на час больше: часы через него перескочат, опоздание полчаса.
debug CLEAR; home
arm 1800 10 --ez weekly true
planned=$DUE; DUE=
lock
to_zone Africa/Lagos
if expect_alarm timezone-late 60; then
  expect_full_screen
  dismiss_by_sun
  expect "следующий раз стоит на завтра, на то же время на часах" stands_at $((planned + 86400 - 3600))
fi
debug STOP; unlock
to_zone Etc/UTC
expect "вернулись в прежний пояс: снова стоит на своё время" stands_at "$planned"
save_log timezone-back
to_zone Africa/Lagos
sleep 10
quiet() { silent_now && ! not_rung; }
expect "часы ещё раз перескочили через него: второй раз не звонит и пропущенным не считается" quiet
to_zone Etc/UTC
# Разовый через час. В Екатеринбурге на пять часов больше: опоздал бы на четыре.
debug CLEAR
arm 3600
to_zone Asia/Yekaterinburg
expect "опоздал больше чем на час: об этом пришло уведомление" wait_for 15 not_rung
S cmd statusbar expand-notifications; sleep 2; shot timezone-not-rung; S cmd statusbar collapse
expect "звонить с таким опозданием не стал" silent_now
save_log timezone
to_zone Etc/UTC
# За весь прогон пропасть должен был только этот, опоздавший на четыре часа.
open_app --es screen settings; dump_ui; shot counted
counted=$(grep -oE 'text="[0-9]+ из [0-9]+"' "$OUT/ui.xml" | grep -oE '[0-9]+ из [0-9]+'); counted=${counted:-0 из 0}
expect "в настройках счёт $counted, пропал один" test $((${counted##* } - ${counted%% *})) -eq 1
home

say ""
say "11. Повторная установка той же версии"
debug DEMO; sleep 2
A install -r -g out/apk/smena-debug.apk >/dev/null
expect "будильник на месте" wait_for 30 alarm_in_system

# ---------------------------------------------------------------------------
# Снимки экранов в разное время суток.
S locksettings clear --old "$PIN" >/dev/null
A root >/dev/null 2>&1; sleep 3; A wait-for-device
S input keyevent KEYCODE_WAKEUP; S wm dismiss-keyguard; sleep 1
S settings put global auto_time 0
# Понедельник: в субботу утром звонит «Тренировка» из примеров и закрыла бы собой снимки.
today=$(date -d "next monday" +%m%d)
year=$(date -d "next monday" +%Y)
# Сначала без будильников переводим часы на утро, потом ставим график: тогда прыжки
# по часам вперёд не пересекают время звонка и сигнал не лезет в кадр.
debug CLEAR
S date "${today}0715${year}.00" >/dev/null
debug DEMO
for moment in 0715:morning 1300:day 1840:evening 2230:night; do
  S date "${today}${moment%:*}${year}.00" >/dev/null
  for tab in home shifts; do
    home; open_app --es screen "$tab"; sleep 3
    shot "$tab-${moment#*:}"
  done
done
S date "${today}1300${year}.00" >/dev/null
home; open_app --es screen shifts
if tap_text "desc:Будить по сменам"; then sleep 2; shot shifts-paused; tap_text "desc:Будить по сменам"; sleep 1; fi
for screen in graph calendar alarm:1 alarm:3 alarm:new settings; do
  open_app --es screen "$screen"; sleep 2
  shot "screen-${screen/:/-}"
done
open_app --es screen alarm:1; if tap_text "Мелодия"; then sleep 2; shot screen-sounds; S input keyevent KEYCODE_BACK; sleep 1; fi
open_app --es screen graph; if tap_text "Перед дневной сменой"; then sleep 2; shot sheet-wheel; S input keyevent KEYCODE_BACK; sleep 1; fi
open_app --es screen "calendar:$(S date +%F)"; sleep 2; shot sheet-day; S input keyevent KEYCODE_BACK; sleep 1
if tap_text "Отметить несколько дней"; then sleep 1; shot calendar-picking; fi
S cmd uimode night yes >/dev/null
for screen in home shifts calendar alarm:1 settings; do
  open_app --es screen "$screen"; sleep 2
  shot "dark-${screen/:/-}"
done
S cmd uimode night no >/dev/null
S date -u "$(date -u +%m%d%H%M%Y.%S)" >/dev/null 2>&1
S settings put global auto_time 1

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
if [[ -s $OUT/logs/stuck.txt ]]; then fail "мелодия ни разу не застряла (logs/stuck.txt)"; else pass "мелодия ни разу не застряла"; fi
rm -f "$OUT/ui.xml"
say ""
say "Звонков за прогон: $RINGS, слышно было: $HEARD"
if (( FAILED )); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
