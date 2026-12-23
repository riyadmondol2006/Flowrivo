#!/bin/bash
# Usage: tools/export_check.sh [debug] [release]
# Exports a sample project from this checkout's APKs with the same code the phone runs, then checks the results with Android's own tools.
# SKIP_EXPORT=1 only repeats the checks on the last exports.
# Build the APKs first: tools/build.sh :app:assembleDebug :app:assembleRelease
cd "$(dirname "$0")/.." || exit 1
CACHE="${FLOWRIVO_CACHE:-$HOME/.cache/flowrivo-build}"; OUT="$CACHE/export-$(basename "$PWD")"; T="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/37.0.0"; mkdir -p "$OUT"
[ $# = 0 ] && set -- debug release; V=("$@")
LIST=""; for v in "${V[@]}"; do a="$PWD/app/build/outputs/apk/$v/app-$v.apk"; [ -f "$a" ] || { echo "Build $a first"; exit 1; }; LIST="$LIST:$a"; done
[ -n "$SKIP_EXPORT" ] || { rm -f "$OUT"/*.apk "$OUT"/*.log; EXPORT_TEMPLATES="${LIST#:}" EXPORT_OUT="$OUT" tools/build.sh :app:testDebugUnitTest --tests '*PackagingTest.fullApk' --rerun || exit 1; }

check() { # variant file version
  local f="$OUT/$1-$2.apk" r="$OUT/$1-$2.txt" bad=0; say() { echo "  $1"; }; no() { echo "  FAILED: $1"; bad=1; }
  echo "== $1, $2 ($(stat -c %s "$f") bytes)"
  "$T/apksigner" verify --verbose --print-certs --min-sdk-version 27 "$f" > "$r" 2>&1 || no "apksigner: $(grep -m2 -E '^(DOES NOT|ERROR|Exception)' "$r")"
  grep -E '^Verif|v[123] scheme|Number of signers|certificate SHA-256|WARNING: META' "$r" | sed 's/^/  /'
  "$T/zipalign" -c -P 16 4 "$f" > /dev/null && say "zipalign -c -P 16 4: ok" || no zipalign
  "$T/aapt2" dump badging "$f" > "$r" 2>&1 || no "aapt2 badging: $(tail -2 "$r")"
  grep -E '^(package|minSdk|targetSdk|application-label:|application:|launchable|testOnly|application-debuggable|uses-permission)' "$r" | sed 's/^/  /'
  grep -q "name='my.flows.lights' versionCode='$3' versionName='1.2'" "$r" || no "package line"; grep -qE '^(testOnly|application-debuggable)' "$r" && no "still a test build"
  "$T/aapt2" dump xmltree --file AndroidManifest.xml "$f" > "$r" 2>&1 || no "aapt2 xmltree"; grep -qE 'com\.riyadm\.Flowrivo|hizuku|"com\.riyadm\.flowrivo\.(prompt|screen)"' "$r" && no "old names in the manifest"
  grep -qE 'ShareActivity|android\.app\.shortcuts|"Flowrivo' "$r" && no "share entries or spare tiles in the manifest"; [ "$(grep -oE 'system\.Tile[0-9]+' "$r" | sort -u | tr '\n' ' ')" = "system.Tile7 " ] || no "tiles: $(grep -oE 'system\.Tile[0-9]+' "$r" | sort -u | tr '\n' ' ')"
  "$T/aapt2" dump resources "$f" > "$r" 2>&1 || no "aapt2 resources"; grep -qE 'com\.riyadm\.Flowrivo|"[^"]*Flowrivo[^"]*"' "$r" && no "old names in the resources"
  for x in $(unzip -Z1 "$f" 'res/app_*.xml'); do "$T/aapt2" dump xmltree --file "$x" "$f" > "$r" 2>&1 && grep -q pathData "$r" || no "$x"; done
  # Everything that isn't rewritten has to be the template's own bytes.
  python3 -I - "$PWD/app/build/outputs/apk/$1/app-$1.apk" "$f" <<'P' || bad=1
import sys,zipfile
a,b=map(zipfile.ZipFile,sys.argv[1:]); A={i.filename:i.CRC for i in a.infolist()}; B={i.filename:i.CRC for i in b.infolist()}
print("  changed:",*sorted(n for n in A if n in B and A[n]!=B[n])); print("  removed:",*sorted(n for n in A if n not in B)); print("  added:",*sorted(n for n in B if n not in A))
bad=b.testzip() or [n for n in A if n.endswith((".dex",".so")) and A[n]!=B.get(n)] or b.getinfo("resources.arsc").compress_type
if bad: print("  FAILED: contents",bad); sys.exit(1)
P
  return $bad
}
# Reading the manifest and writing it back unchanged must look the same to aapt2.
same() { local x; for x in original rewritten; do "$T/aapt2" dump xmltree --file AndroidManifest.xml "$OUT/$1-$x.zip" > "$OUT/$1-$x.tree" 2>&1 || return 1; done; [ "$(wc -l < "$OUT/$1-original.tree")" -gt 500 ] && cmp "$OUT/$1-original.tree" "$OUT/$1-rewritten.tree"; }
for v in "${V[@]}"; do for n in "one 3" "two 4" "picture 5"; do set -- $n; check "$v" "$1" "$2" > "$OUT/$v-$1.log" 2>&1 & done; done
fail=0; for j in $(jobs -p); do wait "$j" || fail=1; done; for v in "${V[@]}"; do cat "$OUT/$v"-*.log; done
[ "$(grep -h 'certificate SHA-256' "$OUT"/*.log | sort -u | wc -l)" = 1 ] || { echo "FAILED: the exports don't share one certificate"; fail=1; }
for v in "${V[@]}"; do same "$v" && echo "$v manifest round trip: aapt2 sees no difference in $(wc -l < "$OUT/$v-original.tree") lines" || { echo "FAILED: $v manifest round trip"; fail=1; }; done
[ $fail = 0 ] && echo "All checks passed" || echo "Some checks FAILED"; exit $fail
