#!/usr/bin/env bash
# Publishes a NorthEast release that TVs with NorthEast Updater install automatically (docs/UPDATES.md).
#
#   tools/publish-release.sh <tag> <launcher.apk> <launcher-versionCode> <launcher-versionName> \
#                                  <updater.apk>  <updater-versionCode>  <updater-versionName> [notes]
#
# Both APKs must already be SIGNED with your release key (tools/sign-release.sh). The key itself never
# goes anywhere near this script. Needs the GitHub CLI (`gh`), signed in with access to the repo.
#
# Creates GitHub release <tag> with three files:
#   NorthEast-<version>.apk, NorthEast-Updater-<version>.apk, northeast-updates.txt (the list TVs read).
set -euo pipefail

REPO="brandondonofrio1998-code/NorthEast-Launcher"
[ $# -ge 7 ] || { sed -n '2,12p' "$0"; exit 1; }
TAG="$1"; L_APK="$2"; L_CODE="$3"; L_NAME="$4"; U_APK="$5"; U_CODE="$6"; U_NAME="$7"; NOTES="${8:-NorthEast $L_NAME}"

for f in "$L_APK" "$U_APK"; do [ -s "$f" ] || { echo "missing $f" >&2; exit 1; }; done
[[ "$L_CODE" =~ ^[0-9]+$ && "$U_CODE" =~ ^[0-9]+$ ]] || { echo "version codes must be numbers" >&2; exit 1; }

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
L_FILE="NorthEast-$L_NAME.apk"
U_FILE="NorthEast-Updater-$U_NAME.apk"
cp "$L_APK" "$WORK/$L_FILE"
cp "$U_APK" "$WORK/$U_FILE"
BASE="https://github.com/$REPO/releases/download/$TAG"
sha() { sha256sum "$1" | cut -d' ' -f1; }
{
  echo "northeast-updates-v1"
  echo "# package versionCode versionName sha256 url"
  echo "com.northeast.launcher $L_CODE $L_NAME $(sha "$WORK/$L_FILE") $BASE/$L_FILE"
  echo "com.northeast.updater $U_CODE $U_NAME $(sha "$WORK/$U_FILE") $BASE/$U_FILE"
} > "$WORK/northeast-updates.txt"
cat "$WORK/northeast-updates.txt"

gh release create "$TAG" --repo "$REPO" --title "NorthEast $L_NAME" --notes "$NOTES" \
  "$WORK/$L_FILE" "$WORK/$U_FILE" "$WORK/northeast-updates.txt"
echo "==> Published $TAG. TVs pick it up at their next daily check (or: tools/device.sh updater-check)."
