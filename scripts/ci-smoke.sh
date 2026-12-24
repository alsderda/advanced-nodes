#!/bin/sh
# Runs the smoke server and fails unless its checks ran: a server that stops before them can still exit
# without an error. Arguments go to Gradle.
set -eu
cd "$(dirname "$0")/.."
rm -f run/smoke/logs/latest.log
./gradlew runSmokeServer "$@"
grep -Eq 'SMOKE RESULT: [1-9][0-9]* passed, 0 failed' run/smoke/logs/latest.log
