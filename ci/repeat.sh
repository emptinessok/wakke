#!/usr/bin/env bash
# Временно, для одного прогона: экран занят чужим будильником или разговором, а тут звонит Wakke. Что видно, когда они закончились.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh
  cat <<'PART'
  focus() { S dumpsys window | grep -m1 mCurrentFocus= | grep -oE '[^ /]+/[^ }]+|NotificationShade|StatusBar|Keyguard|null' | tail -1; }
  opens() { # opens имя: через сколько секунд экран сигнала открылся сам
    local began=$SECONDS
    if wait_for 25 ring_screen; then note "ЭКРАН $1: открылся через $((SECONDS - began)) с"; else note "ЭКРАН $1: за 25 с не открылся, на экране $(focus)"; fi
    shot "$1-later"; dump_ui; note "КНОПКА $1: «Выключить» на экране $(grep -c 'Выключить' "$OUT/ui.xml")"
  }
  call_is() { grep -qE "mCallState=$1" <<< "$(S dumpsys telephony.registry)"; }

  say "А. Первыми зазвонили «Часы», через четыре секунды Wakke"
  debug CLEAR; home
  other=$(S cmd package resolve-activity --brief -a android.intent.action.SET_ALARM | tail -1 | cut -d/ -f1)
  S pm grant "$other" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
  clock "2027-12-01 06:59"
  S am start -a android.intent.action.SET_ALARM --ei android.intent.extra.alarm.HOUR 7 \
    --ei android.intent.extra.alarm.MINUTES 0 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null 2>&1
  sleep 3; home
  arm $(($(at "2027-12-01 07:00") + 4 - $(S date +%s))); lock
  if expect_alarm second 90; then
    note "ОБА А: на экране $(focus)"
    S am force-stop "$other"; sleep 3; shot second-gone
    expect "«Часы» выключили, а Wakke звонит дальше" playing
    opens second
  fi
  debug STOP; unlock

  say ""
  say "Б. Телефон заперт, идёт разговор, и тут звонит Wakke"
  debug CLEAR; home; lock
  A emu gsm call 5550100 >/dev/null
  if wait_for 20 call_is 1; then
    A emu gsm accept 5550100 >/dev/null; wait_for 15 call_is 2; sleep 3
    arm 25
    if expect_alarm in-call 75; then
      note "ОБА Б: на экране $(focus)"
      A emu gsm cancel 5550100 >/dev/null; sleep 3; shot in-call-gone
      expect "договорили, а будильник всё ещё звонит" playing
      opens in-call
    fi
  else
    note "НЕ ПРОВЕРЕНО: позвонить на этот эмулятор не вышло"
  fi
  debug STOP; unlock
PART
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
