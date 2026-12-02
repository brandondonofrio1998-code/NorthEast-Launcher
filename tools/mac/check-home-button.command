#!/bin/bash
# NorthEast Launcher — Home button diagnostics + optimized-build timing on the living room TV.
# Run from Terminal:  bash ~/Documents/"NorthEast Launcher"/check-home-button.command
set -u
cd "$(dirname "$0")" || exit 1
TV="${TV:-10.0.0.78:5555}"
PKG=com.northeast.launcher.debug
PROFILE=com.northeast.launcher.profile
LOG="tv-home-check-log.txt"
export PATH="$(pwd)/platform-tools:$PATH"
command -v adb > /dev/null || { echo "adb missing: run install-on-tv.command first."; exit 1; }
exec > >(tee "$LOG") 2>&1
echo "NorthEast Home-button check — $(date)"

adb connect "$TV" > /dev/null 2>&1
for _ in $(seq 30); do [ "$(adb -s "$TV" get-state 2>/dev/null)" = device ] && break; sleep 2; adb connect "$TV" > /dev/null 2>&1; done
[ "$(adb -s "$TV" get-state 2>/dev/null)" = device ] || { echo "!! Can't reach the TV. Is it on? Accept 'Allow USB debugging?' if shown."; exit 1; }
echo "==> Connected."
A=(adb -s "$TV")

# 1. Replace the test build with the one that logs every button the service sees.
#    (Each CI build has its own debug key, so the old copy has to be removed first.)
echo "==> Updating NorthEast (test build)…"
"${A[@]}" uninstall "$PKG" > /dev/null 2>&1
"${A[@]}" install -r app-debug.apk || exit 1
bash ./device.sh -s "$TV" --package "$PKG" make-default
sleep 4
"${A[@]}" shell dumpsys accessibility | tr -d '\r' | grep -E "Bound services|Enabled services"

# 2. Record what the remote's Home button actually sends.
echo "==> The TV's input devices (remotes):"
"${A[@]}" shell dumpsys input | tr -d '\r' | grep -E "^ +[0-9]+: |Name: |KeyLayoutFile|Sources:" | head -60
"${A[@]}" logcat -c
"${A[@]}" shell getevent -lt > getevent-raw.txt 2>&1 &
GETEVENT=$!
echo
echo "=================================================================="
echo " WITH THE TV REMOTE:"
echo "  1. Open YouTube."
echo "  2. Press HOME once. Wait 3 seconds."
echo "  3. Open YouTube again and press HOME once more."
echo "  4. Come back here and press Enter."
echo "=================================================================="
read -r _
kill "$GETEVENT" 2>/dev/null
echo "==> Raw remote events (getevent):"
grep -E "EV_KEY" getevent-raw.txt | head -40
echo "==> Keys the Home-button service received:"
"${A[@]}" logcat -d -s NorthEastHome | tr -d '\r' | tail -40
echo "==> System's handling of the key:"
"${A[@]}" logcat -d | tr -d '\r' | grep -iE "interceptKey|GlobalKey|KEYCODE_HOME|HOMEPAGE|launcherx.*(intent|home)" | tail -25
echo "==> On screen now:"
"${A[@]}" shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "topResumedActivity|mResumedActivity"

# 3. Timing with the optimized build (installed separately as .profile, removed afterwards).
if [ -f app-profile.apk ]; then
  echo "==> Optimized build: cold start (ms):"
  "${A[@]}" install -r app-profile.apk > /dev/null || echo "!! optimized build didn't install"
  for _ in 1 2 3 4 5; do
    "${A[@]}" shell am force-stop "$PROFILE"; sleep 1
    "${A[@]}" shell am start -W -n "$PROFILE/com.northeast.launcher.MainActivity" | tr -d '\r' | grep TotalTime
    sleep 3
  done
  "${A[@]}" shell dumpsys gfxinfo "$PROFILE" reset > /dev/null
  for _ in 1 2 3 4 5 6; do "${A[@]}" shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.6; done
  for _ in 1 2 3 4 5 6; do "${A[@]}" shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.6; done
  echo "==> Optimized build: frame stats while moving along the row:"
  "${A[@]}" shell dumpsys gfxinfo "$PROFILE" | tr -d '\r' | sed -n '/Total frames rendered/,/Number Frame deadline missed/p'
  "${A[@]}" uninstall "$PROFILE" > /dev/null
  "${A[@]}" shell am start -n "$PKG/com.northeast.launcher.MainActivity" > /dev/null
fi

echo
echo "Done. Tell Claude it finished — results are in $LOG."
