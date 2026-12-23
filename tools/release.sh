#!/bin/bash
# Usage: tools/release.sh <signed apk>   Checks it and publishes it on GitHub as the release its own version names.
# GitHub Actions runs this after every push to main (docs/RELEASING.md). DRY=1 only shows the text.
set -euo pipefail
APK=$(realpath "$1"); cd "$(dirname "$0")/.."; REPO="${GITHUB_REPOSITORY:-riyadmondol2006/Flowrivo}"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"; TOOLS="$SDK/build-tools/$(ls "$SDK/build-tools" | grep -E '^[0-9.]+$' | sort -V | tail -1)"
die() { echo "${GITHUB_ACTIONS:+::error title=Nothing was released::}$*" >&2; exit 1; }
signer() { "$TOOLS/apksigner" verify --print-certs "$1" 2>/dev/null | grep -m1 -oE 'SHA-256 digest: [0-9a-f]+' | cut -d' ' -f3; }

INFO=$("$TOOLS/aapt2" dump badging "$APK"); NAME=$(sed -nE "s/.*versionName='([^']+)'.*/\1/p" <<< "$INFO" | head -1); TAG="v$NAME"
grep -q "^package: name='com.riyadm.Flowrivo'" <<< "$INFO" || die "This isn't Flowrivo"
grep -q '^application-debuggable' <<< "$INFO" && die "This is a debug build"
CERT=$(signer "$APK"); [ -n "$CERT" ] || die "The app isn't signed"
"$TOOLS/apksigner" verify --print-certs "$APK" 2>/dev/null | grep -q 'CN=Android Debug' && die "The app is signed with a debug key"

if [ -z "${DRY:-}" ]; then
  # Phones only accept an update signed with the key of the version they have.
  OLD=$(mktemp -d); if gh release download -R "$REPO" -p Flowrivo.apk -D "$OLD" 2>/dev/null; then
    WAS=$(signer "$OLD/Flowrivo.apk"); [ "$WAS" = "$CERT" ] || die "This app is signed with another key ($CERT) than the last release ($WAS), so nobody could install it as an update. Put the first key into the secrets, or read docs/RELEASING.md about changing it."
  fi; rm -rf "$OLD"
  if gh release view "$TAG" -R "$REPO" > /dev/null 2>&1; then echo "$TAG is already published. The key works, and the next push gets the next number."; exit 0; fi
fi

OUT=$(mktemp -d); cp "$APK" "$OUT/Flowrivo.apk"; cp "$APK" "$OUT/Flowrivo-$NAME.apk"; (cd "$OUT"; sha256sum Flowrivo*.apk > SHA256SUMS.txt); SUM=$(cut -d' ' -f1 "$OUT/SHA256SUMS.txt" | head -1)
LAST=$(git describe --tags --abbrev=0 --match 'v*' HEAD 2>/dev/null || true); [ "$LAST" = "$TAG" ] && LAST=$(git describe --tags --abbrev=0 --match 'v*' HEAD^ 2>/dev/null || true)
NEWS=$([ -n "$LAST" ] && git log --no-merges --format='- %s' "$LAST..HEAD" | head -40 || true); [ -n "$NEWS" ] || NEWS="- The first public version"
cat > "$OUT/notes.md" <<N
**[Download Flowrivo.apk](https://github.com/$REPO/releases/download/$TAG/Flowrivo.apk)** ($(awk "BEGIN{printf \"%.1f\", $(stat -c %s "$APK")/1000000}") MB, for Android 8.1 and later)

Already have Flowrivo? Open **More, About** and tap **Check for updates**.

## What's new

$NEWS

## Check the download

SHA-256 of the file: \`$SUM\`
SHA-256 of the signing certificate: \`$CERT\`
N
# What the app reads to find out about this release, in the words of GitHub's own interface.
jq -n --arg tag "$TAG" --rawfile body "$OUT/notes.md" --arg url "https://github.com/$REPO/releases/download/$TAG/Flowrivo.apk" --argjson size "$(stat -c %s "$APK")" --arg sum "sha256:$SUM" \
  '{tag_name: $tag, body: $body, assets: [{name: "Flowrivo.apk", browser_download_url: $url, size: $size, digest: $sum}]}' > "$OUT/update.json"
cat "$OUT/notes.md"; [ -n "${DRY:-}" ] && exit 0
gh release create "$TAG" -R "$REPO" --target "$(git rev-parse HEAD)" --title "Flowrivo $NAME" --notes-file "$OUT/notes.md" --latest "$OUT/Flowrivo.apk" "$OUT/Flowrivo-$NAME.apk" "$OUT/SHA256SUMS.txt" "$OUT/update.json"
rm -rf "$OUT"
