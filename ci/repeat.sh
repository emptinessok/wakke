#!/usr/bin/env bash
# Временно, для одного прогона: два случая из двенадцати, до которых в первый раз не дошло. Заставку с Android 14 включают
# иначе, а взмах из недавних эмулятор терял.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh
  echo 'S settings put global auto_time 0 >/dev/null'
  sed -n -e '/^  say "8\. /,/^  say ""$/p' -e '/^  say "10\. /,/^  say ""$/p' ci/long-check.sh
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
