#!/usr/bin/env bash
# Временно, для одного прогона: новый звонок, когда рядом уже висит «Отложен до…». На этом споткнулся Android 16.
# repeat.sh 36: сначала прежняя версия, где ошибка есть, потом новая несколько раз. На остальных только новая, по разу.
set -u
. <(sed '/^# -----/,$d' ci/ui-check.sh)
. <(sed -n '/^# -----/,$p;/^ensure_unlocked/q' ci/ui-check.sh)
. <(sed -n '/^snooze_on_screen()/p;/^snooze_next() {/,/^}/p;/^banner_stays()/p' ci/ui-check.sh)

fresh() {
  A uninstall "$PKG" >/dev/null 2>&1
  A install -r -g "$1" >/dev/null || fail "установка APK"
  APP_UID=$(S pm list packages -U "$PKG" | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
  open_app; home
}
# Что решил сам Android: открыть ли экран, показать ли всплывающее.
decisions() {
  S dumpsys activity service com.android.systemui/.SystemUIService 2>/dev/null |
    grep "$PKG" | grep -iE 'FSI|full.?screen|interrupt|heads' | tail -80 > "$OUT/logs/decisions-$1.txt"
}
ring_records() { S dumpsys notification --noredact | grep "NotificationRecord(.*pkg=$PKG.*channel=ring"; }
no_ring_records() { [[ -z $(ring_records) ]]; }
one_snoozed() {
  home; arm 15 10; lock
  wait_for 45 ringing && snooze_on_screen || { fail "один сигнал отложен заранее"; failed_shot; return 1; }
  unlock; home
}

# Само место из полной проверки: два отложенных подряд, потом звонит первый, а второй ещё ждёт.
two() { home; . <(sed -n '/^if snooze_next/,/^fi$/p' ci/ui-check.sh); debug STOP; unlock; debug CLEAR; }

in_hand() {
  one_snoozed || return
  arm 20 10
  if wait_for 45 ringing; then
    expect "телефон в руках: уведомление всплыло и не пропадает" banner_stays
    shot "banner-$1"
    ring_records > "$OUT/logs/records-$1.txt"
    S cmd statusbar expand-notifications; sleep 2; shot "shade-$1"; S cmd statusbar collapse; sleep 1
    debug STOP; wait_for 15 silent_now
    expect "выключили: уведомлений о звонке не осталось" wait_for 10 no_ring_records
  else
    fail "телефон в руках: второй сигнал зазвонил"
  fi
  debug STOP; debug CLEAR
}

music() {
  one_snoozed || return
  arm 75 10 --ei gentle 1; lock
  if wait_for 60 music_on; then
    expect "тихая музыка рядом с отложенным: её экран открыт" wait_for 15 quiet_screen
    wait_for 90 ring_on
    expect "а потом и экран звонка" wait_for 15 ring_screen
    shot music-then-ring
  else
    fail "тихая музыка началась"
  fi
  debug STOP; unlock; debug CLEAR
}

heard() { S dumpsys audio | grep 'state:started' | grep -q USAGE_ALARM; }
not_heard() { ! heard; }
fallback() {
  one_snoozed || return
  clear_log
  debug FALLBACK
  expect "запасное уведомление рядом с отложенным слышно" wait_for 15 heard
  sleep 6
  expect "и через шесть секунд тоже" heard
  S dumpsys notification --noredact | grep -E "mSoundNotificationKey|pkg=$PKG" > "$OUT/logs/fallback.txt"
  shot fallback; save_log fallback
  debug CLEAR
  expect "убрали: тихо" wait_for 15 not_heard
}

times=1
if ((API == 36)); then
  times=3
  say ""
  say "Было, версия 1.6.1: здесь НЕТ и должно быть"
  fresh out/apk/smena-old-debug.apk
  two; in_hand before; decisions before
  if ((FAILED)); then note "ошибка на прежней версии видна"; FAILED=0; else fail "ошибка на прежней версии видна"; fi
fi
say ""
say "Стало"
fresh out/apk/smena-debug.apk
for i in $(seq $times); do two; in_hand "$i"; done
((API != 36)) || { music; fallback; }
decisions after

say ""
A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
save_log final
if grep -q "$PKG" "$OUT/logs/crashes.txt"; then fail "без падений"; else pass "без падений за весь прогон"; fi
rm -f "$OUT/ui.xml" "$OUT/state.txt"
if ((FAILED)); then say "Итог: есть непройденные проверки"; else say "Итог: всё пройдено"; fi
exit $FAILED
