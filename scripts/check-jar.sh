#!/bin/sh
# Use the same jar that will be uploaded. Only the smoke mod runs from classes.
set -eu
jar=${1:?Usage: scripts/check-jar.sh path/to/advanced-nodes.jar}
test -f "$jar"
jar="$(cd "$(dirname "$jar")" && pwd)/$(basename "$jar")"
cd "$(dirname "$0")/.."

# A reused world would only run the shorter reload checks.
rm -rf build/packaged-server build/packaged-client
mkdir -p build/packaged-server
echo 'max-tick-time=300000' > build/packaged-server/server.properties
./gradlew runPackagedServer runPackagedClient "-PcheckJar=$jar"
for log in build/packaged-server/logs/latest.log build/packaged-client/logs/latest.log; do
    grep -F "advanced_nodes (jar(mods/${jar##*/}))" "$log"
    grep -F "mods/${jar##*/} > alsderda.advancednodes.nodeworks-patches-" "$log"
done
grep -E 'SMOKE RESULT: [1-9][0-9]* passed, 0 failed' build/packaged-server/logs/latest.log
grep -F 'Client check: passed' build/packaged-client/logs/latest.log
