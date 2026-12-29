#!/usr/bin/env bash
# Временно, для одного прогона: телефоном пользуются, звонок пришёл уведомлением, а телефон просто заперли кнопкой. 1.7 и 1.7.1.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh | sed 's/smena-debug\.apk/smena-old-debug.apk/'
  cat <<'PART'
top() { S dumpsys activity activities | grep -m1 -oE 'ResumedActivity[:=].*' | grep -oE '[a-z.]+/[A-Za-z.]+' | head -1; }
round=0
unlock
for build in smena-old-debug smena-debug; do
  A install -r -g "out/apk/$build.apk" >/dev/null || fail "установка $build"
  open_app; home
  for after in 1 12; do
    round=$((round + 1))
    say ""
    say "$round. $(version), заперли через $((after + 6)) с после звонка"
    debug CLEAR; home
    arm 20
    if expect_alarm "round-$round" 60; then
      note "на экране до: $(top)"
      sleep $after
      S input keyevent KEYCODE_SLEEP
      start=$SECONDS opened=
      while ((SECONDS - start < 30)); do
        if ring_screen && screen_on; then opened=$((SECONDS - start)); break; fi
        sleep 1
      done
      note "на экране после: $(top), наш экран открылся через ${opened:-«не открылся за 30»} с"
      expect "Wakke звонит" playing
      expect "экран горит" screen_on
      shot "round-$round-after"
      save_log "round-$round-after"
      A logcat -d -v epoch | grep -aE 'START u0 .*RingActivity|activity launch blocked.*smena|Going to sleep|Waking up from' |
        sed -E 's/^ +//' | cut -c1-230 | tail -20 | tee -a "$OUT/logs/starts-$round.txt" | sed 's/^/       | /'
      [[ $opened ]] && dismiss_by_sun
    fi
    debug STOP; unlock
  done
done
PART
  echo
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
