#!/bin/bash
# Usage: tools/checks/helper/build.sh   Makes app/build/flowcheck.apk, a small stand-in for "another app", with nothing but the SDK.
cd "$(dirname "$0")" || exit 1; O="$(realpath ../../..)/app/build/helper"; rm -rf "$O"; mkdir -p "$O/c"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"; B="$SDK/build-tools/36.0.0"; J="$SDK/platforms/android-35/android.jar"; [ -d /usr/lib/jvm/java-21-openjdk ] && export JAVA_HOME=/usr/lib/jvm/java-21-openjdk PATH="/usr/lib/jvm/java-21-openjdk/bin:$PATH"
"$B/aapt2" link -o "$O/a.apk" -I "$J" --manifest AndroidManifest.xml && javac -nowarn -source 17 -target 17 -cp "$J" -d "$O/c" Helper.java 2>&1 | grep -v warning
"$B/d8" --min-api 27 --lib "$J" --output "$O" "$O"/c/com/riyadm/flowcheck/*.class && (cd "$O" && zip -q a.apk classes.dex) && "$B/zipalign" -f 4 "$O/a.apk" "$O/b.apk"
K="$HOME/.android/debug.keystore"; "$B/apksigner" sign --ks "$K" --ks-pass pass:android --key-pass pass:android --out ../../../app/build/flowcheck.apk "$O/b.apk" && ls -la ../../../app/build/flowcheck.apk
javac -nowarn -source 17 -target 17 -cp "$J" -d "$O/r" Resign.java Inject.java 2>&1 | grep -v warning; mkdir -p "$O/x"; "$B/d8" --min-api 27 --lib "$J" --output "$O/x" "$O"/r/*.class && mv "$O/x/classes.dex" ../../../app/build/resign.dex; rm -rf "$O"
