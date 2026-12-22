#!/bin/bash
# Usage: tools/build.sh <gradle tasks…>   Works from any checkout.
# Takes a machine-wide lock so parallel checkouts share one Gradle daemon instead of starting several.
cd "$(dirname "$0")/.." || exit 1
CACHE="${FLOWRIVO_CACHE:-$HOME/.cache/flowrivo-build}"; mkdir -p "$CACHE/tmp"
export TMPDIR="$CACHE/tmp" JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$CACHE/tmp" ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
[ -d /usr/lib/jvm/java-21-openjdk ] && export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
LOG="$CACHE/$(basename "$PWD").log"
exec 9>"$CACHE/lock"; flock -w 1500 9 || { echo "Another build held the lock for 25 minutes"; exit 1; }
timeout 900 ./gradlew "$@" --no-configuration-cache > "$LOG" 2>&1 9>&-; r=$?
grep -E '^e: |error:|BUILD|What went wrong|^> [^T]|FAILED' "$LOG" | sed "s#file://$PWD/##" | cut -c1-260 | head -"${N:-60}"
echo "errors: $(grep -c '^e: ' "$LOG"), exit $r, full log: $LOG"; exit $r
