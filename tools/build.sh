#!/bin/bash
# Usage: tools/build.sh <gradle tasks…>   Works from any checkout.
# Takes a machine-wide lock so parallel checkouts share one Gradle daemon instead of starting several.
cd "$(dirname "$0")/.." || exit 1
CACHE="${FLOWRIVO_CACHE:-$HOME/.cache/flowrivo-build}"; mkdir -p "$CACHE/tmp"
export TMPDIR="$CACHE/tmp" JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$CACHE/tmp" ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
[ -d /usr/lib/jvm/java-21-openjdk ] && export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
LOG="$CACHE/$(basename "$PWD").log"
# A build cut off halfway has to start over and makes everyone behind it wait twice, so both limits are generous. LIMIT and WAIT change them, in seconds.
exec 9>"$CACHE/lock"; flock -w "${WAIT:-10800}" 9 || { echo "Another build held the lock for ${WAIT:-10800} seconds"; exit 1; }
timeout "${LIMIT:-3600}" nice ./gradlew "$@" --no-configuration-cache > "$LOG" 2>&1 9>&-; r=$?
grep -E '^e: |error:|BUILD|What went wrong|^> [^T]|FAILED' "$LOG" | sed "s#file://$PWD/##" | cut -c1-260 | head -"${N:-60}"
echo "errors: $(grep -c '^e: ' "$LOG"), exit $r, full log: $LOG"; exit $r
