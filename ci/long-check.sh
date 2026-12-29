#!/usr/bin/env bash
# Случаи из жизни, до которых не доходит emulator-check.sh: там звонок через секунды после того, как телефон уснул.
# Здесь часы настоящие и спит он часами, поэтому у каждого случая своя машина: подряд вышло бы двенадцать часов.
# long-check.sh 36 hour | reboot | music | night | life. Результат: report/report.txt, снимки и журналы рядом.
set -u
API=${1:-36} CASE=${2:-life}
. "$(dirname "$0")/lib.sh"

# ---------------------------------------------------------------------------

A wait-for-device
A root >/dev/null 2>&1; sleep 3; A wait-for-device
S settings put global auto_time_zone 0 >/dev/null
hide_error_dialogs
S settings put system screen_off_timeout 1800000 >/dev/null
S settings put secure lock_screen_lock_after_timeout 0 >/dev/null
S cmd alarm set-timezone Etc/UTC >/dev/null 2>&1
read_size
say "Случаи из жизни, $CASE: Android API $API, экран ${W}x${H}, плотность $DENSITY"
sleep 30
ensure_unlocked || note "эмулятор не удалось разблокировать перед началом"
A install -r -g out/apk/smena-debug.apk >/dev/null || { fail "установка APK"; exit 1; }
APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
S logcat -G 16M # журнал нужен за два часа
clear_log
open_app; home # пока приложение ни разу не открывали, Android не передаёт ему команд
S locksettings set-pin "$PIN" >/dev/null; sleep 2

gone() { S am kill "$PKG"; sleep 2; [[ -z $(S pidof "$PKG") ]]; }
booted() { [[ $(S getprop sys.boot_completed) == 1 ]]; }
stands_at() { [[ $(last_armed) == "$(date -u -d "@$1" +%Y-%m-%dT%H:%M:%SZ)" ]]; }
not_dismissed() { (($(notified "Будильник не выключили") > 0)); }
dark_and_playing() { ! screen_on && playing; }
# Время, с которым эта запись попала в журнал: when 'music until'
when() { A logcat -d -v epoch -s Smena | grep "$1" | tail -1 | awk '{ printf "%.0f", $1 }'; }

# Вечер: телефон без зарядки, экран погас, приложения в памяти нет, и пользуются им редко.
fall_asleep() {
  S settings put system screen_off_timeout 60000 >/dev/null
  S dumpsys battery unplug
  S dumpsys deviceidle enable all >/dev/null # на телефонах это включено всегда, а на эмуляторе нет
  lock
  S am set-standby-bucket "$PKG" rare >/dev/null 2>&1
  expect "приложения в памяти нет" wait_for 60 gone
}
# Ждёт, пока до звонка останется столько секунд, и записывает, как телефон засыпал.
sleep_until() {
  local left deep last= minutes=0 step
  DEEP=
  while left=$((DUE - $(S date +%s) - $1)); ((left > 0)); do
    deep=$(S dumpsys deviceidle get deep)
    echo "$(((left + $1) / 60)) мин до звонка: лёгкий сон $(S dumpsys deviceidle get light), глубокий $deep" >> "$OUT/logs/sleep.txt"
    [[ $deep == "$last" ]] || note "за $(((left + $1) / 60)) мин до звонка глубокий сон: $deep"
    [[ $deep == IDLE ]] && DEEP=1
    last=$deep
    # Глубоко телефон засыпает минут через сорок, но только с датчиком движения. У эмулятора его нет, поэтому помогаем.
    if ((++minutes == 40 && left > 3600)) && [[ $deep == INACTIVE ]]; then
      for step in 1 2 3 4 5; do [[ $(S dumpsys deviceidle step deep) == *": IDLE" ]] && break; done
    fi
    sleep $((left < 60 ? left : 60))
  done
}

# Никто не отзывается: столько минут звонит, столько молчит, и так четыре раза.
nobody_answers() { # nobody_answers имя минут_звонка минут_тишины
  local turn gaps
  for turn in 1 2 3 4; do
    expect_alarm "$1-$turn" 75 || break
    expect_full_screen
    DUE= # у повторов своего срока в журнале нет
    sleep $(($2 * 60 - 60))
    expect "до конца $2 мин меньше минуты, всё ещё звонит" playing
    expect "и замолчал сам" wait_for 75 silent_now
    lock
    S am make-uid-idle "$PKG" >/dev/null # как будто приложением давно не пользовались
    ((turn == 4)) || sleep $(($3 * 60 - 40))
  done
  save_log "$1" # до check_no_state: он очищает журнал
  gaps=$(awk '/ Smena *: fired / { if (last) printf "%.0f ", $1 - last; last = $1 }' "$OUT/logs/$1.txt")
  expect "от звонка до звонка $(($2 + $3)) мин: ${gaps}с" \
    awk -v gaps="$gaps" -v want=$((($2 + $3) * 60)) 'BEGIN { n = split(gaps, g, " "); for (i in g) if (g[i] < want - 5 || g[i] > want + 15) exit 1; exit n != 3 }'
  expect "об этом пришло уведомление" wait_for 10 not_dismissed
  check_no_state "повторов больше не будет" '^snooze '
}

# Ложатся спать, как многие: режим полёта и «Не беспокоить». До звонка тихая музыка.
with_music() { # with_music секунд_до_звонка минут_музыки
  local early
  debug CLEAR; home
  set_dnd priority
  if ((API >= 30)); then S cmd connectivity airplane-mode enable; else note "режим полёта: команды до Android 11 нет"; fi
  arm "$1" 10 --ez weekly true --ei gentle "$2"
  fall_asleep
  sleep_until $(($2 * 60 + 20))
  if [[ $DEEP ]]; then pass "телефон спал глубоко"; else note "НЕ ПРОВЕРЕНО: глубоко так и не уснул"; fi
  if ! wait_for 60 music_on; then
    fail "музыка началась до звонка"
    save_log no-music
    S dumpsys alarm | grep -B3 -A8 "$PKG" > "$OUT/logs/no-music-alarm.txt"
    return
  fi
  early=$((DUE - $(when 'music until')))
  expect "музыка началась за $early с до звонка" test "$early" -gt $(($2 * 60 - 5)) -a "$early" -le $(($2 * 60 + 1))
  expect "открыт её экран" wait_for 10 quiet_screen
  check_loudness "сначала еле слышно" -46 -40
  shot music
  wait_until_left $(($2 * 30))
  expect "полпути: экран давно погас сам, а музыка играет" dark_and_playing
  check_loudness "и уже громче" -36 -30
  wait_until_left 12
  expect "за 12 секунд до звонка всё ещё играет" dark_and_playing
  check_loudness "и ещё громче" -24 -19
  if expect_alarm music-ring 45; then
    expect_full_screen
    check_loudness "звонок сразу на своей громкости" -11 -9
    dismiss_by_sun
    expect "следующий раз стоит на завтра, на то же время" stands_at $((DUE + 86400))
  fi
}

case $CASE in
hour)
  say "Звонок через час, телефон засыпает сам. Никто не отзывается: 10 минут звонит, 10 молчит"
  debug CLEAR; home
  arm 3600; fall_asleep; sleep_until 20
  nobody_answers hour 10 10
  ;;
reboot)
  say "Ночью телефон перезагрузился сам, PIN не введён, звонок через час. Никто не отзывается: по 5 минут"
  debug CLEAR; home
  arm 3900 10 --ei ring 5
  A reboot; sleep 15; A wait-for-device
  wait_for 240 booted; sleep 15
  S logcat -G 16M
  user=$(S dumpsys activity | grep -m1 -oE 'RUNNING_LOCKED|RUNNING_UNLOCKED|RUNNING_UNLOCKING')
  expect "после перезагрузки телефон ещё ни разу не разблокирован" test "$user" = RUNNING_LOCKED
  fall_asleep; sleep_until 20
  nobody_answers reboot 5 10
  ;;
music)
  say "Звонок через два часа с лишним, тихая музыка за 10 минут до него"
  with_music 7800 10
  ;;
night)
  say "Целая ночь: звонок через пять часов, тихая музыка за 5 минут до него"
  with_music 18000 5
  ;;
life)
  # Часы здесь переводим: ждать по-настоящему пришлось бы неделями. Всё время в журнале и в отчёте по Гринвичу.
  S settings put global auto_time 0 >/dev/null
  at() { date -u -d "$1" +%s; }
  clock() { S date -u "$(date -u -d "$1" +%m%d%H%M%Y.%S)" >/dev/null; sleep 2; }
  rearmed() { A logcat -d -s Smena | sed '0,/TIMEZONE_CHANGED/d' | grep -qE 'armed |nothing to arm'; }
  to_zone() { clear_log; S cmd alarm set-timezone "$1" >/dev/null; wait_for 90 rearmed; }
  # Проверяет, что следующим стоит именно он, подводит к нему часы и ждёт: ring_at имя секунды
  ring_at() {
    expect "следующий звонок стоит на $(date -u -d "@$2" '+%d.%m %H:%M')" stands_at "$2"
    clear_log
    clock "@$(($2 - 15))"
    DUE=$2
    expect_alarm "$1" 45 && expect_full_screen
    dismiss_by_sun
    debug STOP; lock
  }

  say ""
  say "1. Неделя по сменам и обычные будильники вместе: две дневные, две ночные, четыре выходных"
  clock "2027-02-01 05:00"
  debug DEMO; sleep 2; lock
  for day in "01 06:00" "01 07:00" "02 06:00" "02 07:00" "03 07:00" "03 17:30" "04 07:00" "04 17:30" \
    "05 07:00" "06 09:30" "08 07:00" "09 06:00"; do
    ring_at "week-${day//[ :]/-}" "$(at "2027-02-$day")" # с двоеточием в имени GitHub отчёт не принимает
  done
  unlock

  say ""
  say "2. Ночь перевода часов в Киеве: весной времени с 3 до 4 нет, осенью оно повторяется"
  debug CLEAR; home
  to_zone Europe/Kiev
  clock "2027-03-28 00:58" # 02:58
  arm 14520 10 --ez weekly true; morning=$DUE # 07:00, часы к утру уже переведены
  arm 1920 10 --ez weekly true; lock # 03:30, а такого времени в эту ночь нет
  ring_at spring-gap "$(at "2027-03-28 01:00")" # в миг перевода, на часах сразу 04:00
  ring_at spring-morning "$morning"
  unlock; debug CLEAR; home
  clock "2027-10-31 00:28" # 03:28, часы ещё летние
  arm 12720 10 --ez weekly true; morning=$DUE # 07:00 по зимним
  arm 120 10 --ez weekly true; lock # 03:30, сегодня такое время дважды
  first=$DUE
  ring_at autumn-first "$first"
  ring_at autumn-morning "$morning" # значит, второй раз в 03:30 звонить не собирался
  expect "а в 03:30 зазвонит только завтра" stands_at $((first + 90000))
  unlock; debug CLEAR; home
  to_zone Etc/UTC

  say ""
  say "3. Поставили на день через месяц"
  arm 2592000; lock
  ring_at month "$DUE"
  unlock

  say ""
  say "4. Три будильника через минуту, ни один не выключают"
  debug CLEAR; home
  times_rang() { (($(A logcat -d -s Smena | grep -c ' fired ') >= $1)); }
  arm 60; first=$DUE
  arm $((first + 60 - $(S date +%s))); second=$DUE
  arm $((first + 120 - $(S date +%s))); third=$DUE
  lock; DUE=$first
  expect_alarm three-1 90 && expect_full_screen
  for at in "2 $second" "3 $third"; do
    expect "первый не выключили, пришёл ${at% *}-й" wait_for 75 times_rang "${at% *}"
    DUE=${at#* }
    expect_alarm "three-${at% *}" 5 && expect_full_screen
  done
  expect "о тех, что не выключили, пришло уведомление" not_dismissed
  dismiss_by_sun
  check_no_state "выключили последний: больше ничего не зазвонит" '^(snooze|alarm) '
  debug STOP; unlock

  say ""
  say "5. Отложили четыре раза подряд и уснули"
  debug CLEAR; home
  arm 30 1 --ei ring 1; lock
  for turn in 1 2 3 4; do
    expect_alarm "sleepy-$turn" 100 || break
    expect_full_screen
    DUE=
    tap_snooze
    expect "отложили в $turn-й раз, замолчал" wait_for 15 silent_now
  done
  if expect_alarm sleepy-last 100; then
    expect "никто не отозвался: через минуту замолчал сам" wait_for 75 silent_now
    expect "об этом пришло уведомление" wait_for 10 not_dismissed
    check_no_state "и больше не вернётся" '^snooze '
  fi
  debug STOP; unlock

  say ""
  say "6. Разговор по телефону"
  debug CLEAR; home
  call_is() { grep -qE "mCallState=$1" <<< "$(S dumpsys telephony.registry)"; } # 1: звонят, 2: говорят
  A emu gsm call 5550100 >/dev/null
  if wait_for 20 call_is 1; then
    A emu gsm accept 5550100 >/dev/null
    expect "сняли трубку" wait_for 15 call_is 2
    arm 30
    if expect_alarm talking 75; then
      expect "разговор не оборвался" call_is 2
      A emu gsm cancel 5550100 >/dev/null; sleep 5
      expect "договорили, а будильник всё ещё звонит" playing
    fi
    debug STOP; sleep 2; home
    arm 30; lock
    if expect_alarm called 75; then
      A emu gsm call 5550100 >/dev/null
      expect "звонит будильник, а тут звонят по телефону" wait_for 20 call_is 1
      sleep 5; shot called-over-ring
      expect "будильник не замолчал" playing
      A emu gsm cancel 5550100 >/dev/null; sleep 5
      shot called-gone
      expect "звонить перестали: экран сигнала снова открыт" wait_for 15 ring_screen
      dismiss_by_sun
    fi
  else
    note "НЕ ПРОВЕРЕНО: позвонить на этот эмулятор не вышло"
  fi
  debug STOP; unlock

  say ""
  say "7. Во время звонка телефон сам сменил тему: ночная выключается утром"
  debug CLEAR; home
  arm 30; lock
  if expect_alarm theme 75; then
    for night in yes no; do
      S cmd uimode night "$night" >/dev/null; sleep 6
      expect "тёмная тема $night: экран сигнала на месте" ring_screen
      expect "и звонит" playing
    done
    dismiss_by_sun
  fi
  debug STOP; unlock

  say ""
  say "8. Телефон на зарядке показывает заставку"
  debug CLEAR; home
  dreaming() { S dumpsys power | grep -q 'mWakefulness=Dreaming'; }
  S settings put secure screensaver_enabled 1 >/dev/null
  arm 60
  S am start -n com.android.systemui/.Somnambulator >/dev/null 2>&1
  wait_for 10 dreaming || S cmd dreams start-dreaming >/dev/null 2>&1 # с Android 13 первый способ не действует
  if wait_for 20 dreaming; then
    shot dream
    if expect_alarm dream-ring 90; then
      expect_full_screen
      dismiss_by_sun
    fi
  else
    note "НЕ ПРОВЕРЕНО: заставка не включилась"
  fi
  debug STOP; unlock

  say ""
  say "9. В ту же минуту звонят и «Часы» телефона"
  debug CLEAR; home
  other=$(S cmd package resolve-activity --brief -a android.intent.action.SET_ALARM | tail -1 | cut -d/ -f1)
  other_plays() { S dumpsys audio | grep 'state:started' | grep 'USAGE_ALARM' | grep -qv "u/pid:$APP_UID/"; }
  S pm grant "$other" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
  # Кто второй, у того вместо экрана уведомление. Время у «Часов» каждый раз новое: на прежнее после остановки не звонят.
  for order in "-4 7 первым Wakke" "4 8 первыми «Часы»"; do
    read -r lag hour who <<< "$order"
    clock "2027-12-01 0$((hour - 1)):59"
    S am start -a android.intent.action.SET_ALARM --ei android.intent.extra.alarm.HOUR "$hour" \
      --ei android.intent.extra.alarm.MINUTES 0 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null 2>&1
    sleep 3; home
    arm $(($(at "2027-12-01 0$hour:00") + lag - $(S date +%s))); lock
    if expect_alarm "two-apps$lag" 90; then
      if other_plays; then note "«Часы» ($other) звонят тоже, $who"; else note "НЕ ПРОВЕРЕНО: «Часы» (${other:-не нашлись}) не зазвонили"; fi
      S am force-stop "$other"; sleep 3
      expect "«Часы» выключили, а Wakke звонит дальше" playing
      expect "и экран сигнала открылся сам" wait_for 25 ring_screen
      sleep 2; shot "two-apps$lag-after"
      dismiss_by_sun
    fi
    debug STOP; unlock
  done

  say ""
  say "10. Приложение смахнули из недавних"
  debug CLEAR; open_app
  in_recents() { S dumpsys activity recents | grep -qE "Recent #[0-9]+: .*$PKG"; }
  arm 90
  S input keyevent KEYCODE_APP_SWITCH; sleep 4
  shot recents
  S input swipe $((W / 2)) $((H * 62 / 100)) $((W / 2)) $((H * 2 / 100)) 1000; sleep 3
  if in_recents; then # взмах эмулятор часто теряет, тогда «Clear all» слева от карточки: убирает она так же
    S input swipe $((W * 20 / 100)) $((H / 2)) $((W * 85 / 100)) $((H / 2)) 600; sleep 3
    S input tap $((W * 19 / 100)) $((H * 48 / 100)); sleep 3
  fi
  if in_recents; then note "НЕ ПРОВЕРЕНО: смахнуть не вышло"; else pass "среди недавних его больше нет"; fi
  home; lock
  if expect_alarm swiped 120; then
    expect_full_screen
    dismiss_by_sun
  fi
  debug STOP; unlock

  say ""
  say "11. Батарея в режиме «Ограничено», и никто не отзывается: по минуте"
  debug CLEAR; home
  S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND ignore
  ((API >= 34)) || RING_SIGN='ServiceRecord{.*RingService' # см. emulator-check.sh, 5а
  arm 40 1 --ei ring 1; lock
  S am make-uid-idle "$PKG" >/dev/null
  nobody_answers restricted 1 1
  RING_SIGN=
  S cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow
  debug STOP; unlock

  say ""
  say "12. Память телефона забита до отказа"
  debug CLEAR; home
  arm 60 10 --ez weekly true; lock
  full=0
  fill() {
    S fallocate -l $(($(S df -k /data | awk 'END { print $4 }') * 1024)) "/data/local/tmp/full$((++full))" 2>/dev/null
    ! S "run-as $PKG sh -c 'head -c 20000 /dev/zero > room' && echo ok" 2>/dev/null | grep -q ok
  }
  SYSTEM=$(S pidof system_server)
  expect "приложению уже некуда записать" wait_for 30 fill
  if expect_alarm full 130; then
    expect_full_screen
    dismiss_by_sun
    expect "следующий раз стоит на завтра, на то же время" stands_at $((DUE + 86400))
  fi
  S "rm -f /data/local/tmp/full*"
  check_state "место освободили: будильник остался включённым" '^alarm 1 [0-9:]+ 1 WEEKLY 1234567 '
  debug STOP; unlock

  say ""
  say "13. Будильники на 7:00 и на 7:05, звонить минуту. Первый проспали, второй отложили"
  debug CLEAR; home
  clock "2027-12-02 06:59"
  arm 360 10 --ei ring 1; second=$DUE
  arm 60 10 --ei ring 1; lock
  if expect_alarm overslept 90; then
    expect "через минуту замолчал сам" wait_for 75 silent_now
    lock
    clear_log; clock "@$((second - 15))"; DUE=$second
    if expect_alarm woke-up 45; then
      expect_full_screen
      tap_snooze
      expect "отложили второй: замолчал" wait_for 15 silent_now
      lock
      # Первый вернулся бы на четыре минуты раньше: в системе стоял бы он.
      ring_at postponed "$(snoozed_until)"
      check_no_state "первый так и не вернулся" '^(snooze|alarm) '
    fi
  fi
  debug STOP
  ;;
esac

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
if [[ -s $OUT/logs/stuck.txt ]]; then fail "мелодия ни разу не застряла (logs/stuck.txt)"; else pass "мелодия ни разу не застряла"; fi
rm -f "$OUT/ui.xml" "$OUT/state.txt"
say ""
say "Звонков за прогон: $RINGS, слышно было: $HEARD"
if (( FAILED )); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
# Отчёт со снимками появится только после самой долгой ночи, а журнал задания виден сразу.
if ((FAILED)); then grep -hE ' Smena *: ' "$OUT"/logs/*.txt | tail -300; fi
exit $FAILED
