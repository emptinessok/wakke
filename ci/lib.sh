# Общие помощники проверок на эмуляторе. Подключаются из emulator-check.sh и ui-check.sh,
# запускаются из корня репозитория. Результат: report/report.txt, снимки и журналы рядом.
API=${API%.*} # у Android 17 номер 37.0
PKG=io.github.emptinessok.smena
RECEIVER=$PKG/.debug.DebugReceiver
PIN=1234
OUT=${OUT:-report}
REPORT=$OUT/${REPORT_NAME:-report.txt}
mkdir -p "$OUT/screens" "$OUT/logs"
: > "$REPORT"
FAILED=0
RINGS=0 HEARD=0 # сколько звонков ждали через expect_alarm и сколько из них было слышно
# Эмулятор иногда не выключается сам, и задача висит до своего предела, хотя проверки давно закончились.
[[ -n ${CI:-} ]] && trap 'pkill -9 "qemu-system|crashpad|netsimd"' EXIT

# На компьютере связь с эмулятором изредка рвётся посреди ответа (adb тогда возвращает 255), и видно только его начало.
# Поэтому вопросы задаём заново. Нажатия и команды не повторяем: они могли бы сработать дважды.
ask() {
  local answer try
  for try in 1 2 3; do answer=$(timeout 90 adb "$@") && break; sleep 1; done
  printf '%s\n' "$answer"
}
A() { if [[ "$1 ${2:-}" == "logcat -d" ]]; then ask "$@"; else timeout 90 adb "$@"; fi; }
S() { if [[ $1 == dumpsys ]]; then ask shell "$@"; else timeout 90 adb shell "$@"; fi | tr -d '\r'; }

say()  { echo "$*" | tee -a "$REPORT"; }
pass() { say "  да   $1"; }
fail() { say "  НЕТ  $1"; FAILED=1; }
note() { say "       $1"; }
expect() { local title=$1; shift; if "$@"; then pass "$title"; else fail "$title"; fi; }

debug() { local action=$1; shift; S am broadcast -n "$RECEIVER" -a "$PKG.debug.$action" "$@" >/dev/null; }
shot()  { A exec-out screencap -p > "$OUT/screens/$1.png"; }
# Файл больше 100 МБ GitHub не принимает, и пропал бы весь отчёт: столько пишет Android, который падает без места на диске.
save_log() { A logcat -d -v epoch 2>/dev/null | tail -c 50000000 > "$OUT/logs/$1.txt"; }
# logcat -c стирает и журнал падений, поэтому сначала забираем его себе.
# Android 10 не стирает последние три секунды журнала: старую запись от новой там отличаем по тому, что было между ними.
clear_log() {
  A logcat -d -b crash >> "$OUT/logs/crashes.txt" 2>/dev/null
  A logcat -d -s Smena | grep 'stuck at' >> "$OUT/logs/stuck.txt"
  A logcat -c
}

wait_for() { # wait_for секунды команда...
  local limit=$1; shift
  local end=$((SECONDS + limit))
  while (( SECONDS < end )); do
    "$@" && return 0
    sleep 2
  done
  return 1
}

# Служба сигнала работает на переднем плане. Где система ей этого не даёт, признак другой, см. часть 5а.
ringing() { S dumpsys activity services "$PKG" | grep -q "${RING_SIGN:-isForeground=true}"; }
silent_now() { ! ringing; }
# Наш проигрыватель играет по «будильничному» каналу.
playing() { S dumpsys audio | grep 'state:started' | grep 'USAGE_ALARM' | grep -q "u/pid:$APP_UID/"; }
screen_on() { S dumpsys power | grep -q 'mWakefulness=Awake'; }
# Окно приложения на экране и уже принимает нажатия, а не только запущено.
app_focused() { S dumpsys window | grep -E 'mCurrentFocus=' | grep -q "$PKG/"; }
# Ползунки громкости: cmd отвечает «volume is 6 in range [1..7]».
MEDIA="cmd media_session"; ((API < 30)) && MEDIA=media # до Android 11 такой команды ещё нет
stream_volume() { S $MEDIA volume --stream "$1" --get 2>/dev/null | grep -oE 'volume is [0-9]+ in range \[[0-9]+\.\.[0-9]+'; }
# Android 11 отвечает на неё не сюда, а в свой журнал, поэтому там читаем сводку: потоки в ней идут по порядку номеров.
((API != 30)) || stream_volume() {
  S dumpsys audio | awk -v n="$1" '/^- STREAM_/ { on = (i++ == n) } !on { next } /Min:/ { min = $2 } /Max:/ { max = $2 }
    sub(/^ *streamVolume:/, "") { print "volume is " $1 " in range [" min ".." max }'
}
stream_level() { stream_volume "$1" | grep -oE 'is [0-9]+' | grep -oE '[0-9]+'; }
stream_floor() { stream_volume "$1" | grep -oE '\[[0-9]+' | grep -oE '[0-9]+'; }
stream_top()   { stream_volume "$1" | grep -oE '[0-9]+$'; }
# Насколько сигнал тише полной громкости телефона, в децибелах: уже вместе с ползунком, как его получит динамик.
check_loudness() { # check_loudness "что проверяем" от до
  S dumpsys media.audio_flinger > "$OUT/logs/audio-flinger.txt"
  local db
  db=$(python3 -I - "$OUT/logs/audio-flinger.txt" "$2" "$3" <<'PY'
import re, sys
path, low, high = sys.argv[1], float(sys.argv[2]), float(sys.argv[3])
# Строка играющей дорожки: … yes … частота, поток 4 (будильник), назначение 4 (будильник), вид, G db, L dB, R dB …
# В Android 9 после потока сразу L dB, это без ползунка. Он стоит выше, в «Stream volumes in dB: … 4:0, …».
slider = 0
for line in open(path, errors="replace"):
    found = re.search(r"Stream volumes in dB: .* 4:([^\s,M]+)", line)
    if found:
        slider = float(found.group(1))
    found = re.search(r"\syes\s.*\s\d{4,6}\s+4\s+4\s+\w+\s+(\S+)\s", line)
    old = re.search(r"\syes\s+\d+\s+\d+\s+\S+\s+0x\w+\s+\w+\s+\w+\s+\d+\s+4\s+(\S+)\s", line)
    if found or old:
        db = float(found.group(1)) if found else slider + float(old.group(1))
        print(f"{db:g}")
        sys.exit(not low <= db <= high)
sys.exit("не прочиталось")
PY
) && pass "$1: $db дБ" || fail "$1: ${db:-не прочиталось} дБ, ждали от $2 до $3"
}
ring_screen() { S dumpsys activity activities | grep -E 'ResumedActivity' | grep -q 'RingActivity'; }
# Мягкий подъём: до звонка играет тихая музыка, у неё своя служба сигнала и свой экран.
rang() { A logcat -d -s Smena | grep -q ' fired '; }
music_on() { ringing && ! rang; }
ring_on() { ringing && rang; }
quiet_screen() { S dumpsys activity activities | grep -E 'ResumedActivity' | grep -q 'QuietActivity'; }
# Ждёт, пока до звонка останется столько секунд; отрицательное число: пока столько пройдёт после него.
wait_until_left() { local left=$((DUE - $(S date +%s) - $1)); ((left > 0)) && sleep "$left"; }
# Цвет точки экрана «R G B» из сырого снимка: без PNG и сторонних библиотек.
pixel() { # pixel x y
  A exec-out screencap | python3 -I -c '
import struct, sys
data = sys.stdin.buffer.read()
w, h = struct.unpack("<II", data[:8])
x, y = int(sys.argv[1]), int(sys.argv[2])
at = len(data) - w * h * 4 + (y * w + x) * 4
print(*data[at:at + 3])' "$1" "$2"
}
# Всплывающее уведомление: светлая карточка там, где на экране сигнала тёмное небо правее названия.
banner_seen() {
  local r g b
  read -r r g b <<< "$(pixel $((W * 70 / 100)) $((H * 12 / 100)))"
  echo "точка вверху экрана: ${r:-?} ${g:-?} ${b:-?}" >> "$OUT/logs/banner.txt"
  ((${r:-0} > 220 && ${g:-0} > 220 && ${b:-0} > 220))
}
no_banner() { local i; for i in 1 2 3; do banner_seen && return 1; sleep 2; done; return 0; }
# Что SystemUI считает всплывающим: для разбора, если проверка выше не сойдётся.
save_headsup() {
  S dumpsys activity service com.android.systemui/.SystemUIService 2>/dev/null \
    | grep -i -A4 'headsup' | head -300 > "$OUT/logs/headsup-$1.txt"
}
# Именно ожидающий будильник, а не строчка в статистике.
alarm_in_system() { S dumpsys alarm | grep -qE "RTC_WAKEUP #[0-9]+: Alarm\{.*$PKG"; }

read_size() {
  read -r W H <<< "$(S wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr 'x' ' ')"
  DENSITY=$(S wm density | grep -oE '[0-9]+' | tail -1)
}
dp() { echo $(( $1 * DENSITY / 160 )); }

# Взмах нарочно долгий: пока эмулятор рисует затянувшийся кадр, input не шлёт движений, и от короткого остаётся одно касание.
sun_swipe()   { S input swipe $((W / 2)) $((H * 70 / 100)) $((W / 2)) $((H * 18 / 100)) 2000; }
short_swipe() { S input swipe $((W / 2)) $((H * 66 / 100)) $((W / 2)) $((H * 58 / 100)) 250; }
tap_snooze()  { S input tap $((W / 2)) $((H - $(dp 100))); }

dump_ui() {
  rm -f "$OUT/ui.xml"
  S rm -f /sdcard/ui.xml
  # uiautomator ждёт секунды покоя, а в Android 9 её сбивают и мигающий курсор, и сияние вокруг солнца на звонке.
  # Поэтому там приложение, пока он ждёт, замирает раз в две секунды на две. Нужен root; замрёт раньше, его экрана не увидят.
  if ((API >= 29)); then S uiautomator dump /sdcard/ui.xml; else
    S "p=\$(pidof $PKG); for i in 1 2 3; do sleep 2; kill -STOP \$p; sleep 2; kill -CONT \$p; done >/dev/null 2>&1 &
      uiautomator dump /sdcard/ui.xml; kill \$!; kill -CONT \$p"
  fi >/dev/null 2>&1
  A pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
  [[ -s $OUT/ui.xml ]]
}
# Ищет на последнем снятом экране: find_ui "текст или начало*" [center|text|box]
find_ui() { python3 ci/find.py "$OUT/ui.xml" "$@" 2>/dev/null; }
sees() { dump_ui && [[ -n $(find_ui "$1") ]]; }
tap_text() { # по тексту или описанию
  local at
  dump_ui || return 1
  at=$(find_ui "$1")
  [[ -n $at ]] || return 1
  S input tap $at
}

# «Не беспокоить»: priority или off. До Android 11 такой команды ещё нет, нажимаем плитку в шторке.
set_dnd() {
  if ((API >= 30)); then S cmd notification set_dnd "$1" >/dev/null 2>&1; return; fi
  local try mode=1
  [[ $1 == off ]] && mode=0
  # Плитка только переключает, а шторка не всегда читается с первого раза.
  for try in 1 2 3; do
    [[ $(S settings get global zen_mode) == "$mode" ]] && return
    S cmd statusbar expand-settings; sleep 2
    # В Android 9 она называется иначе. Точка нужна: без неё так же подписан и значок в строке состояния.
    tap_text "desc:Do Not Disturb*" || tap_text "desc:Do not disturb.*"; sleep 1
    S cmd statusbar collapse; sleep 1
  done
}

# Что сейчас стоит в колонке барабана времени: wheel_value Часы
wheel_value() { dump_ui; find_ui "desc:$1: *" text | grep -oE '[0-9]+$'; }

# Сохранённое состояние приложения, по записи на строку.
state() {
  clear_log
  # До Android 12 журнал придерживает строку, слово в слово повторяющую прошлую: пишем между ними другую.
  S log -t check state
  debug STATE
  sleep 1
  A logcat -d -s Smena | grep -oE 'state smena [0-9].*' | tail -1 | sed 's/^state //' | tr -d '\r' | tr ';' '\n' > "$OUT/state.txt"
}
check_state() { # check_state "что проверяем" "шаблон строки"
  state
  if grep -qE -- "$2" "$OUT/state.txt"; then pass "$1"; else
    fail "$1"; note "сохранено: $(tr '\n' ';' < "$OUT/state.txt")"; fi
}
check_no_state() {
  state
  if [[ -s $OUT/state.txt ]] && ! grep -qE -- "$2" "$OUT/state.txt"; then pass "$1"; else
    fail "$1"; note "сохранено: $(tr '\n' ';' < "$OUT/state.txt")"; fi
}
# Уведомления, которые сейчас висят у приложения и содержат такой текст.
notified() { S dumpsys notification --noredact | grep -c "android.title=.*$1"; }
# Какая версия приложения сейчас установлена и её внутренний номер: имя у двух сборок бывает одно.
version() { S dumpsys package "$PKG" | grep -m2 -oE 'version(Code|Name)=[0-9.]+' | cut -d= -f2 | tac | paste -sd/; }
# На какой момент сейчас поставлен будильник в системе (по журналу приложения).
last_armed() { A logcat -d -s Smena | grep -oE 'armed [0-9TZ:.-]+' | tail -1 | cut -d' ' -f2; }
# До какой секунды отложен последний сигнал (оттуда же).
snoozed_until() { date -u -d "$(A logcat -d -s Smena | grep -oE 'snoozed until [0-9TZ:.-]+' | tail -1 | cut -d' ' -f3)" +%s; }

lock() { S input keyevent KEYCODE_SLEEP; sleep 6; }
keyguard() { S dumpsys activity activities | grep -q 'KeyguardShowing=true'; }
unlock() {
  S input keyevent KEYCODE_WAKEUP; sleep 1
  S wm dismiss-keyguard; sleep 2
  if keyguard; then
    # Ввод PIN строкой свежий эмулятор может потерять: ждём клавиатуру и набираем по цифре.
    sleep 2
    local digit
    for digit in $(grep -o . <<< "$PIN"); do S input keyevent "KEYCODE_$digit"; done
    S input keyevent KEYCODE_ENTER; sleep 2
  fi
}
unlocked_now() { ! keyguard && screen_on; }
# Свежезагруженный эмулятор может показать блокировку с опозданием: открываем и перепроверяем.
ensure_unlocked() {
  local i
  for i in 1 2 3 4 5 6; do
    unlock
    sleep 3
    unlocked_now || continue
    tap_text "Close app" # «… не отвечает», если чужая программа зависла раньше, чем hide_error_dialogs такие окна запретил
    return 0
  done
  return 1
}
# Окно «… не отвечает» от чужой программы ложится поверх нашего экрана. Саму настройку Android перечитывает, только когда
# меняется что-то общее для всех, например тема.
hide_error_dialogs() {
  S settings put global hide_error_dialogs 1 >/dev/null
  S cmd uimode night yes >/dev/null; S cmd uimode night no >/dev/null
}
home() { S input keyevent KEYCODE_HOME; sleep 1; }
open_app() { S am start -W -n "$PKG/.ui.MainActivity" "$@" >/dev/null; sleep 3; }
ringer() { S dumpsys audio | grep -m1 -E 'mode \(internal\)' | sed 's/.*= *//'; }

# Ставит будильник через N секунд и запоминает, когда он должен прозвучать.
arm() { # arm секунды [отложить_на_минут] [ключи DebugReceiver...]
  clear_log
  debug ARM --ei seconds "$1" --ei snooze "${2:-10}" "${@:3}"
  DUE=
  wait_for 30 read_due # на занятом телефоне команда доходит не сразу
}
read_due() { DUE=$(A logcat -d -s Smena | grep -oE 'debug arm [0-9]+' | tail -1 | grep -oE '[0-9]+$'); [[ -n $DUE ]]; }
# Часы и минуты последнего будильника, поставленного через arm (пояс эмулятора UTC).
due_time() { date -u -d "@$DUE" +%H:%M; }

# Обычно сигнал опаздывает меньше чем на секунду, пять это запас на медленный эмулятор.
check_on_time() { # check_on_time "что проверяем"
  local fired late limit=5
  fired=$(A logcat -d -v epoch -s Smena | grep ' fired ' | tail -1 | awk '{print $1}')
  [[ -n $fired && -n ${DUE:-} ]] || return
  late=$(awk -v a="$fired" -v b="$DUE" 'BEGIN { printf "%.1f", a - b }')
  # Без места на диске Android может упасть сам, а звонок отдаёт, когда запустится заново.
  if [[ -n ${SYSTEM:-} && $(S pidof system_server) != "$SYSTEM" ]]; then note "Android упал и запустился заново"; limit=60; fi
  expect "$1, опоздание $late с" awk -v late="$late" -v limit="$limit" 'BEGIN { exit !(late < limit) }'
}

# Ждёт сигнал и проверяет всё, что должно происходить.
expect_alarm() { # expect_alarm имя секунды_ожидания
  local name=$1 limit=$2
  RINGS=$((RINGS + 1))
  if wait_for "$limit" ring_on; then
    pass "сигнал запустился"
  else
    fail "сигнал запустился"
    save_log "$name"
    S dumpsys alarm | grep -B3 -A8 "$PKG" > "$OUT/logs/$name-alarm.txt"
    return 1
  fi
  check_on_time "вовремя"
  sleep 6
  if playing; then
    pass "звук идёт по каналу будильника"
    HEARD=$((HEARD + 1))
  else
    fail "звук идёт по каналу будильника"
    S dumpsys audio > "$OUT/logs/$name-audio.txt"
  fi
  expect "экран включён" screen_on
  shot "$name"
  save_log "$name"
}

expect_full_screen() {
  if wait_for 15 ring_screen; then
    pass "открыт экран сигнала"
  else
    fail "открыт экран сигнала"
    S dumpsys activity activities > "$OUT/logs/activities.txt"
  fi
}

dismiss_by_sun() {
  sun_swipe
  if ! wait_for 10 silent_now; then
    local log=swipe-lost-$SECONDS
    save_log "$log"
    note "первый взмах не сработал, повторяем; почему, видно в logs/$log.txt"
    sun_swipe
  fi
  expect "выключается восходом солнца" wait_for 15 silent_now
}
