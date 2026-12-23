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
 install) $A install -r -g "${APK:-app/build/outputs/apk/debug/app-debug.apk}" 2>&1 | tail -1;;
<<<<<<< HEAD
 setup) case $S in emulator-*) $A shell "input keyevent 224; wm dismiss-keyguard; svc power stayon true" >/dev/null 2>&1;; esac # With the screen off, starting the app waits for ever.
  $A uninstall $P >/dev/null 2>&1; $A install -g "${APK:-app/build/outputs/apk/debug/app-debug.apk}" 2>&1 | tail -1
  for o in SYSTEM_ALERT_WINDOW WRITE_SETTINGS GET_USAGE_STATS MANAGE_EXTERNAL_STORAGE; do $A shell appops set $P $o allow 2>/dev/null; done
  $A shell "cmd notification allow_dnd $P; cmd notification allow_listener $P/com.riyadm.flowrivo.system.NoteListener; dumpsys deviceidle whitelist +$P; pm grant $P android.permission.WRITE_SECURE_SETTINGS; settings put secure enabled_accessibility_services $P/com.riyadm.flowrivo.system.Access; settings put secure accessibility_enabled 1; logcat -b crash -c" >/dev/null 2>&1
  # A busy computer makes everything on the emulator look stuck. SLOW=1 lifts Android's time limits for Flowrivo, until "am clear-debug-app". Without it, slowness shows up as it would for a person.
  [ -n "$SLOW" ] && $A shell am set-debug-app --persistent $P || $A shell am clear-debug-app; $A shell settings delete global hide_error_dialogs >/dev/null; "$SELF" ${A##* } tap Wait | grep tapped
  # Compiled ahead of time, the app starts in a second or two instead of up to half a minute on a busy computer.
  $A shell cmd package compile -m speed -f $P >/dev/null 2>&1
=======
 setup) $A uninstall $P >/dev/null 2>&1; $A install -g "${APK:-app/build/outputs/apk/debug/app-debug.apk}" 2>&1 | tail -1
  [ -n "$SLOW" ] && $A shell am set-debug-app --persistent $P || $A shell am clear-debug-app
  for o in SYSTEM_ALERT_WINDOW WRITE_SETTINGS GET_USAGE_STATS MANAGE_EXTERNAL_STORAGE; do $A shell appops set $P $o allow 2>/dev/null; done
  $A shell "cmd notification allow_dnd $P; cmd notification allow_listener $P/com.riyadm.flowrivo.system.NoteListener; dumpsys deviceidle whitelist +$P; pm grant $P android.permission.WRITE_SECURE_SETTINGS; settings put secure enabled_accessibility_services $P/com.riyadm.flowrivo.system.Access; settings put secure accessibility_enabled 1; logcat -b crash -c" >/dev/null 2>&1
  # A busy computer makes everything on the emulator look stuck. SLOW=1 (above, since it stops the app) lifts Android's time limits for Flowrivo, until "am clear-debug-app". Without it, slowness shows up as it would for a person.
  $A shell settings delete global hide_error_dialogs >/dev/null; "$SELF" ${A##* } tap Wait | grep tapped
>>>>>>> t3/42366be0
  # The welcome page and the browser switch are settings, written before the first start. Tapping through them fails on a slow day.
  T=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n'); printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"onboarded\" value=\"true\" /><boolean name=\"webUi\" value=\"true\" /><string name=\"webUiToken\">$T</string></map>" | $A shell "run-as $P sh -c 'mkdir -p shared_prefs; cat > shared_prefs/settings.xml'"
  # Notification access may have started the app already, and it wouldn't look at the file again.
  $A shell "run-as $P sh -c 'kill -9 \$(pidof $P)'" >/dev/null 2>&1
  echo $T > $R/token-${A##* }; $A forward tcp:${2:-18765} tcp:8765 >/dev/null; "$SELF" ${A##* } start
  for i in $(seq 60); do curl -s -m 5 -H "Authorization: Bearer $T" localhost:${2:-18765}/api/status | grep -q '"engine":true' && echo "ready: port ${2:-18765}, token $R/token-${A##* }" && exit; sleep 2; done; echo "setup failed"; exit 1;;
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
