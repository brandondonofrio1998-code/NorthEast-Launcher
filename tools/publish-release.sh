#!/usr/bin/env bash
# Publishes a NorthEast release that TVs with NorthEast Updater install automatically (docs/UPDATES.md).
#
#   tools/publish-release.sh <launcher.apk> <launcher-versionCode> <launcher-versionName> \
#                            <updater.apk>  <updater-versionCode>  <updater-versionName>
#
# Both APKs must already be SIGNED with your release key (tools/sign-release.sh); the key never comes
# near this script. Run it from a clone of the repo that can push to GitHub.
#
# It replaces the contents of the `updates` branch with:
#   apk/NorthEast-<version>.apk, apk/NorthEast-Updater-<version>.apk, northeast-updates.txt
# and pushes it. TVs read northeast-updates.txt from that branch once a day.
set -euo pipefail

REPO="brandondonofrio1998-code/NorthEast-Launcher"
BRANCH="updates"
[ $# -eq 6 ] || { sed -n '2,13p' "$0"; exit 1; }
L_APK="$1"; L_CODE="$2"; L_NAME="$3"; U_APK="$4"; U_CODE="$5"; U_NAME="$6"
for f in "$L_APK" "$U_APK"; do [ -s "$f" ] || { echo "missing $f" >&2; exit 1; }; done
[[ "$L_CODE" =~ ^[0-9]+$ && "$U_CODE" =~ ^[0-9]+$ ]] || { echo "version codes must be numbers" >&2; exit 1; }
[[ "$L_NAME" =~ ^[0-9A-Za-z.+_-]+$ && "$U_NAME" =~ ^[0-9A-Za-z.+_-]+$ ]] || { echo "bad version name" >&2; exit 1; }

ROOT=$(git rev-parse --show-toplevel)
WORK=$(mktemp -d)
cleanup() { git -C "$ROOT" worktree remove --force "$WORK/tree" > /dev/null 2>&1 || true; rm -rf "${WORK:?}"; }
trap cleanup EXIT

# A worktree of the updates branch (created on first use, with no history from main).
git -C "$ROOT" fetch -q origin "+refs/heads/$BRANCH:refs/remotes/origin/$BRANCH" 2>/dev/null || true
if git -C "$ROOT" rev-parse -q --verify "refs/remotes/origin/$BRANCH" > /dev/null; then
  git -C "$ROOT" worktree add -q -B "$BRANCH" "$WORK/tree" "refs/remotes/origin/$BRANCH"
else
  git -C "$ROOT" worktree add -q --detach "$WORK/tree"
  git -C "$WORK/tree" checkout -q --orphan "$BRANCH-new"
  git -C "$WORK/tree" rm -rq --cached . > /dev/null 2>&1 || true
fi
cd "$WORK/tree"
find . -mindepth 1 -maxdepth 1 ! -name .git -exec rm -rf {} +

mkdir apk
L_FILE="apk/NorthEast-$L_NAME.apk"
U_FILE="apk/NorthEast-Updater-$U_NAME.apk"
cp "$L_APK" "$L_FILE"
cp "$U_APK" "$U_FILE"
BASE="https://raw.githubusercontent.com/$REPO/$BRANCH"
sha() { sha256sum "$1" | cut -d' ' -f1; }
{
  echo "northeast-updates-v1"
  echo "# package versionCode versionName sha256 url"
  echo "com.northeast.launcher $L_CODE $L_NAME $(sha "$L_FILE") $BASE/$L_FILE"
  echo "com.northeast.updater $U_CODE $U_NAME $(sha "$U_FILE") $BASE/$U_FILE"
} > northeast-updates.txt
cat > README.md <<EOF
# NorthEast updates

What TVs with NorthEast Updater download, once a day. Published by \`tools/publish-release.sh\`.
Each APK is signed with the NorthEast release key (certificate SHA-256 \`8c5101d3…719a25\`).

- NorthEast $L_NAME (version code $L_CODE)
- NorthEast Updater $U_NAME (version code $U_CODE)
EOF
cat northeast-updates.txt

git add -A -f .
git commit -q -m "Release NorthEast $L_NAME, Updater $U_NAME"
git push -q origin "HEAD:$BRANCH"
echo "==> Published to the '$BRANCH' branch. TVs pick it up at their next daily check (or: tools/device.sh updater-check)."
