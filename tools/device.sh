#!/bin/bash
# Usage: tools/device.sh <serial> boot | setup PORT | install | start [page] | shot NAME [size] | tap TEXT | texts | crash
# setup installs the debug build with every permission a computer can give, gets past the welcome page, turns on browser access,
# forwards PORT to it and prints the token file for tools/device_test.py. Several checkouts can share a device: run a whole session
# inside  flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>
SELF="$(realpath "$0")"; A="adb -s $1"; cd "$(dirname "$0")/.."; R="${FLOWRIVO_CACHE:-$HOME/.cache/flowrivo-build}"; mkdir -p "$R/shots"; P=com.riyadm.Flowrivo; S=$1; shift
# Ports get reused. Another project's emulator may sit where ours was, and must be left alone.
case $S in emulator-*) n=$(adb -s "$S" emu avd name 2>/dev/null | head -1 | tr -d '\r'); case $n in flowrivo*|"") ;; *) echo "$S is $n, not one of ours"; exit 1;; esac;; esac
case $1 in
 boot) for i in $(seq 70); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && echo booted && exit; sleep 2; done; echo "not booted";;
 install) $A install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -1;;
 setup) $A uninstall $P >/dev/null 2>&1; $A install -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -1
  for o in SYSTEM_ALERT_WINDOW WRITE_SETTINGS GET_USAGE_STATS MANAGE_EXTERNAL_STORAGE; do $A shell appops set $P $o allow 2>/dev/null; done
  $A shell "cmd notification allow_dnd $P; cmd notification allow_listener $P/com.riyadm.flowrivo.system.NoteListener; dumpsys deviceidle whitelist +$P; pm grant $P android.permission.WRITE_SECURE_SETTINGS; settings put secure enabled_accessibility_services $P/com.riyadm.flowrivo.system.Access; settings put secure accessibility_enabled 1; logcat -b crash -c" >/dev/null 2>&1
  # Compiled ahead of time, the app starts in a second or two instead of up to half a minute on a busy computer. Then wait for each page rather than guess.
  $A shell cmd package compile -m speed -f $P >/dev/null 2>&1; rm -f $R/token-$S; "$SELF" $S start
  for i in $(seq 30); do "$SELF" $S tap "Get started" | grep tapped && break; "$SELF" $S texts | grep -q "More ways to start" && break; sleep 2; done; sleep 2; "$SELF" $S start remote
  for i in $(seq 30); do t=$("$SELF" $S texts); echo "$t" | grep -oE '#[0-9a-f]{48}' | tr -d '#' > $R/token-$S; [ -s $R/token-$S ] && break; case $t in *"Allow on my Wi-Fi"*) "$SELF" $S tap "Allow on my Wi-Fi" >/dev/null;; *) "$SELF" $S start remote >/dev/null;; esac; sleep 2; done
  $A forward tcp:${2:-18765} tcp:8765 >/dev/null; [ -s $R/token-$S ] && echo "ready: port ${2:-18765}, token $R/token-$S" || { echo "setup failed"; exit 1; };;
 start) $A shell am start -W -n $P/com.riyadm.flowrivo.ui.MainActivity ${2:+--es page $2} 2>&1 | grep -E 'Status|TotalTime|Error';;
 shot) $A exec-out screencap -p > $R/shots/$2.png; magick $R/shots/$2.png -resize ${3:-40%} $R/shots/$2.jpg;;
 crash) $A logcat -d -b crash | grep -vE '^-+' | tail -${2:-25} | cut -c1-220;;
 tap) $A shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; b=$($A shell cat /sdcard/u.xml | python3 -c "
import sys,re
s=sys.stdin.read();t=sys.argv[1]
for n in re.findall(r'<node [^>]*>',s):
    a=dict(re.findall(r'([\w-]+)=\"([^\"]*)\"',n))
    if a.get('text')==t or a.get('content-desc')==t:
        x=list(map(int,re.findall(r'\d+',a['bounds']))); print((x[0]+x[2])//2,(x[1]+x[3])//2); break" "$2"); [ -n "$b" ] && $A shell input tap $b && echo "tapped $2" || echo "no '$2'";;
 texts) $A shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; $A shell cat /sdcard/u.xml | python3 -c "
import sys,re
s=sys.stdin.read(); print(' | '.join(x for n in re.findall(r'<node [^>]*>',s) for x in [dict(re.findall(r'([\w-]+)=\"([^\"]*)\"',n))] for x in [x.get('text') or x.get('content-desc')] if x))";;
esac
