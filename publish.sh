#!/usr/bin/env bash
# Puts tv-remote.apk on GitHub as a new release, where the family's phones find it: ./publish.sh [other.apk]
# The signing key stays on this computer.
set -euo pipefail
cd "$(dirname "$0")"
APK="$(realpath "${1:-tv-remote.apk}")"; ACCOUNT=rockomax911; REPO=$ACCOUNT/tv-remote-app
TOOLS="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/34.0.0"

# Phones refuse an update signed with another key, so don't offer one.
KEY=89445f14612c3779fda668f276a95d16997360552e9681e1f739c25feff6df4f
"$TOOLS/apksigner" verify --print-certs "$APK" | grep -q "$KEY" || { echo "This APK isn't signed with the TV Remote key."; exit 1; }
INFO="$("$TOOLS/aapt2" dump badging "$APK" | sed -n 1p)"
[[ "$INFO" == *"name='in.home.tvremote' "* ]] || { echo "This isn't the TV Remote app."; exit 1; }
CODE="$(sed -E "s/.*versionCode='([0-9]+)'.*/\1/" <<<"$INFO")"; NAME="$(sed -E "s/.*versionName='([^']+)'.*/\1/" <<<"$INFO")"

# The release points at the code it was built from.
[ -z "$(git status --porcelain)" ] || { echo "Commit the changes first."; exit 1; }
git fetch -q origin
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "Push the code first."; exit 1; }

GH_TOKEN="$(gh auth token -h github.com -u $ACCOUNT)"; export GH_TOKEN # whichever account gh is using otherwise
OLD="$(gh release list -R $REPO --exclude-drafts --limit 100 --json tagName --jq '[.[].tagName | ltrimstr("v") | tonumber] | max // 0')"
[ "$CODE" -gt "$OLD" ] || { echo "Version $CODE isn't newer than $OLD, which is already published."; exit 1; }

FILES="$(mktemp -d)"; trap 'rm -rf "$FILES"' EXIT
cp "$APK" "$FILES/tv-remote.apk"
printf '{"versionCode": %s, "sha256": "%s", "size": %s}\n' "$CODE" "$(sha256sum "$APK" | cut -d' ' -f1)" "$(stat -c %s "$APK")" > "$FILES/latest.json"
gh release create "v$CODE" -R $REPO --target "$(git rev-parse HEAD)" --latest --title "TV Remote $NAME ($CODE)" --notes "Download tv-remote.apk and open it on your phone. If you already have the app, it offers this version by itself." "$FILES/tv-remote.apk" "$FILES/latest.json"
echo "Published version $CODE. Phones see it within a few hours of opening the app."
