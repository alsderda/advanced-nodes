#!/bin/sh
# Starts the fork jar alone (no Advanced Nodes) on a dedicated server in run/fork-smoke,
# waits until the world is up, then stops it with SIGTERM so it saves and quits.
# Run it twice: the first run makes a fresh world (pass --fresh), the second reloads it.
# Usage: scripts/fork-only-smoke.sh [--fresh] [path/to/nodeworks.jar]
set -eu
cd "$(dirname "$0")/.."
if [ "${1:-}" = "--fresh" ]; then rm -rf run/fork-smoke; shift; fi
JAR_ARG=""
if [ -n "${1:-}" ]; then JAR_ARG="-Pnodeworks_fork_jar=$1"; fi
LOG=build/fork-only-smoke.log
mkdir -p build
./gradlew runForkOnlySmokeServer $JAR_ARG --console=plain > "$LOG" 2>&1 &
GRADLE=$!
i=0
until grep -q 'Done (' "$LOG" 2>/dev/null; do
  if ! kill -0 "$GRADLE" 2>/dev/null; then echo "server exited before starting, see $LOG"; exit 1; fi
  i=$((i + 1)); [ "$i" -gt 300 ] && { echo "timed out, see $LOG"; kill "$GRADLE"; exit 1; }
  sleep 1
done
SERVER=$(pgrep -f 'forkOnlySmokeServerRunVmArgs' | head -1)
kill -TERM "$SERVER"
wait "$GRADLE" || true
grep -E '^ - (nodeworks|advanced_nodes) |Preparing level|Done \(|Stopping server|All dimensions are saved' "$LOG"
if grep -q '^ - advanced_nodes ' "$LOG"; then echo "FAIL: advanced_nodes was loaded"; exit 1; fi
grep -q 'Stopping server' "$LOG" && echo "OK: started and saved with the fork jar alone"
