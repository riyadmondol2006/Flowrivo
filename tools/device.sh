#!/bin/bash
# emulator/device helper: e.sh <serial> install|shot NAME|start [page]|crash|tap TEXT
A="adb -s $1"; cd "$(dirname "$0")/.."; R="${FLOWRIVO_CACHE:-$HOME/.cache/flowrivo-build}"; mkdir -p "$R/shots"; P=com.riyadm.Flowrivo; shift
case $1 in
 boot) for i in $(seq 70); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && echo booted && exit; sleep 2; done; echo "not booted";;
 install) $A install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -1;;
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
