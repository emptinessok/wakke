#!/usr/bin/env bash
# Временно, для одного прогона: приложение убрали из недавних. В первый раз на этих версиях взмах до рабочего стола не дошёл.
API=$1
{
  sed '/^case \$CASE in/,$d' ci/long-check.sh
  sed -n '/^  say "10\. /,/^  say ""$/p' ci/long-check.sh
  tac ci/long-check.sh | sed '/^esac$/,$d' | tac
} > ci/part.sh
exec bash ci/part.sh "$API" life
