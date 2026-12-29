#!/usr/bin/env bash
# Временно, для одного прогона: Wakke и «Часы» телефона звонят почти разом, а место на диске кончилось, и Android падает.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh
  sed -n '/^life)$/,/^  say "1\. /p' ci/long-check.sh | sed '1d;$d'
  sed -n '/^  say "9\. /,/^  say ""$/p' ci/long-check.sh
  sed -n '/^  say "12\. /,/^  ;;$/p' ci/long-check.sh | sed '$d;/^  SYSTEM=/a\  (sleep 15; S "kill -9 $SYSTEM") &'
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
