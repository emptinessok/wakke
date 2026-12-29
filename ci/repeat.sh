#!/usr/bin/env bash
# Временно, для одного прогона: «Часы» телефона зазвонили первыми, их экран уже поверх блокировки. Что с нашим в 1.7 и в 1.7.1.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh | sed 's/smena-debug\.apk/smena-old-debug.apk/'
  sed -n '/^life)$/,/^  say "1\. /p' ci/long-check.sh | sed '1d;$d'
  cat <<'PART'
  other=$(S cmd package resolve-activity --brief -a android.intent.action.SET_ALARM | tail -1 | cut -d/ -f1)
  other_plays() { S dumpsys audio | grep 'state:started' | grep 'USAGE_ALARM' | grep -qv "u/pid:$APP_UID/"; }
  S pm grant "$other" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
  top() { S dumpsys activity activities | grep -m1 -oE 'ResumedActivity[:=].*' | grep -oE '[a-z.]+/[A-Za-z.]+' | head -1; }
  round=0
  for build in smena-old-debug smena-debug; do
    A install -r -g "out/apk/$build.apk" >/dev/null || fail "установка $build"
    open_app; home
    for lag in 1 2 4 8; do
      round=$((round + 1)) day=2027-12-$(printf %02d $((round + 1))) hour=$((6 + round))
      say ""
      say "$round. $(version), «Часы» раньше на $lag с"
      debug CLEAR; home
      clock "$day $(printf %02d $((hour - 1))):59"
      S am start -a android.intent.action.SET_ALARM --ei android.intent.extra.alarm.HOUR $hour \
        --ei android.intent.extra.alarm.MINUTES 0 --ez android.intent.extra.alarm.SKIP_UI true >/dev/null 2>&1
      sleep 5; home
      note "у «Часов» стоит: $(S dumpsys alarm | grep -cE "RTC_WAKEUP #[0-9]+: Alarm\{.*$other")"
      arm $(($(at "$day $(printf %02d $hour):00") + lag - $(S date +%s))); lock
      if expect_alarm "round-$round" 90; then
        if other_plays; then note "«Часы» звонят"; else note "НЕ ПРОВЕРЕНО: «Часы» не звонят"; fi
        note "на экране до: $(top)"
        S am force-stop "$other"
        start=$SECONDS opened=
        while ((SECONDS - start < 30)); do
          if ring_screen; then opened=$((SECONDS - start)); break; fi
          sleep 1
        done
        note "на экране после: $(top), наш экран открылся через ${opened:-«не открылся за 30»} с"
        expect "Wakke звонит" playing
        shot "round-$round-after"
        save_log "round-$round-after"
        A logcat -d -v epoch | grep -aE 'START u0 .*RingActivity|activity launch blocked.*smena|setOccluded\(|renew|Force stopping' |
          sed -E 's/^ +//; s/(callingPackage|callingUid|appSwitchState|callingUidHas)[^;]*;?//g' | cut -c1-230 | tail -20 | tee -a "$OUT/logs/starts-$round.txt" | sed 's/^/       | /'
      fi
      debug STOP; unlock
    done
  done
PART
  echo
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
