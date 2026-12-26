#!/usr/bin/env bash
# Временно, для одного прогона. До Android 13 весь интерфейс заново: он споткнулся на кнопке «Включить» у уведомлений.
# С Android 13 только начало, до части 3, и дважды: прошлая версия показывает ошибку, новая её исправление.
API=$1
((${API%.*} < 33)) && exec bash ci/ui-check.sh "$API"
{ sed -e '/^say "3\. /,$d' -e '/^device_test "/d' ci/ui-check.sh; echo 'save_log begin; exit $FAILED'; } > ci/begin.sh
sed 's/smena-debug.apk/smena-old-debug.apk/' ci/begin.sh > ci/begin-old.sh
CI= OUT=report/before bash ci/begin-old.sh "$API"
OUT=report/after bash ci/begin.sh "$API"
