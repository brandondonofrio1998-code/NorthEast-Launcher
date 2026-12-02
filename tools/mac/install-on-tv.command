#!/bin/bash
# NorthEast Launcher — one-step install on the living room TV.
# Run from Terminal:  bash ~/Documents/"NorthEast Launcher"/install-on-tv.command
# Everything it does can be undone with:  bash ~/Documents/"NorthEast Launcher"/undo-on-tv.command
set -u
cd "$(dirname "$0")" || exit 1
TV="${TV:-10.0.0.78:5555}"
PKG=com.northeast.launcher.debug
APK="app-debug.apk"
LOG="tv-install-log.txt"
exec > >(tee "$LOG") 2>&1

echo "NorthEast Launcher installer — $(date)"
echo "TV: $TV"

# 1. adb: use one already installed, else download Google's platform-tools into this folder.
if [ -x ./platform-tools/adb ]; then
  ADB=./platform-tools/adb
elif command -v adb > /dev/null 2>&1; then
  ADB=$(command -v adb)
else
  echo "==> Downloading Android platform-tools (adb) from Google…"
  curl -fsSL -o platform-tools.zip https://dl.google.com/android/repository/platform-tools-latest-darwin.zip || { echo "Download failed."; exit 1; }
  unzip -q -o platform-tools.zip && rm -f platform-tools.zip
  xattr -dr com.apple.quarantine platform-tools 2>/dev/null || true
  ADB=./platform-tools/adb
fi
echo "==> adb: $ADB ($("$ADB" version | head -1))"
export PATH="$(cd "$(dirname "$ADB")" && pwd):$PATH"

# 2. Connect to the TV and wait for it to allow debugging.
#    Start from a clean adb server so the TV shows a fresh "Allow USB debugging?" prompt.
adb disconnect "$TV" > /dev/null 2>&1
adb kill-server > /dev/null 2>&1
adb start-server > /dev/null 2>&1
echo "==> Connecting to the TV…"
echo "    >>> Look at the TV: if it asks 'Allow USB debugging?', tick 'Always allow' and press OK. <<<"
adb connect "$TV"
STATE=""
for i in $(seq 60); do
  STATE=$(adb -s "$TV" get-state 2>/dev/null || true)
  [ "$STATE" = "device" ] && break
  if [ $((i % 5)) -eq 0 ]; then
    echo "    …still waiting for the TV to allow debugging ($((i * 2))s, state: ${STATE:-not connected})"
  fi
  sleep 2
  adb connect "$TV" > /dev/null 2>&1
done
if [ "$STATE" != "device" ]; then
  echo
  echo "!! The TV didn't allow the connection (state: ${STATE:-none})."
  echo "   On the TV: Settings → System → Developer options →"
  echo "     1. 'Revoke USB debugging authorizations'"
  echo "     2. turn 'USB debugging' off and on again"
  echo "   Then run this installer again and watch the TV for the 'Allow USB debugging?' prompt."
  echo "   Also check the TV and this Mac are on the same Wi-Fi."
  exit 1
fi
echo "==> Connected."
D="bash ./device.sh -s $TV --package $PKG"

# 3. Install and set up.
$D status
$D install "$APK" || exit 1

# 4. Measure (before make-default): cold start (5 runs) and frame times while moving along the app row.
echo "==> Cold start (ms):"
for _ in 1 2 3 4 5; do
  adb -s "$TV" shell am force-stop "$PKG"; sleep 1
  adb -s "$TV" shell am start -W -n "$PKG/com.northeast.launcher.MainActivity" | tr -d '\r' | grep -E "TotalTime"
  sleep 3
done
adb -s "$TV" shell dumpsys gfxinfo "$PKG" reset > /dev/null
for _ in 1 2 3 4 5 6; do adb -s "$TV" shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.6; done
for _ in 1 2 3 4 5 6; do adb -s "$TV" shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.6; done
echo "==> Frame stats while moving along the row:"
adb -s "$TV" shell dumpsys gfxinfo "$PKG" | tr -d '\r' | sed -n '/Total frames rendered/,/Number Frame deadline missed/p'
adb -s "$TV" exec-out screencap -p > northeast-on-tv.png && echo "==> Screenshot saved: northeast-on-tv.png"

# 5. Make it the home screen. This comes after the timing runs on purpose: "am force-stop" (used for
#    cold-start timing) also switches off an app's accessibility service.
$D make-default
sleep 4
echo "==> Home-button service check:"
adb -s "$TV" shell dumpsys accessibility | grep -E "Bound services|Enabled services" | tr -d '\r'

echo "==> Device info:"
adb -s "$TV" shell getprop ro.product.manufacturer | tr -d '\r'
adb -s "$TV" shell getprop ro.product.model | tr -d '\r'
adb -s "$TV" shell getprop ro.product.device | tr -d '\r'
adb -s "$TV" shell 'cat /proc/meminfo | head -1; getprop ro.board.platform; getprop ro.hardware' | tr -d '\r'

# 6. The real test: the Home button on the remote.
echo
echo "=================================================================="
echo " NOW, WITH THE TV REMOTE:"
echo "  1. Open YouTube (or any app)."
echo "  2. Press HOME on the remote."
echo "  3. Come back here and press Enter."
echo "=================================================================="
read -r _
echo "==> What's on screen after Home:"
adb -s "$TV" shell dumpsys activity activities | tr -d '\r' | grep -m1 -E "topResumedActivity|mResumedActivity"
echo "==> Home-button service log:"
adb -s "$TV" logcat -d | tr -d '\r' | grep "NorthEastHome" | tail -5
adb -s "$TV" exec-out screencap -p > after-home-press.png && echo "==> Screenshot saved: after-home-press.png"
echo
echo "Done. Tell Claude it finished — the results are in $LOG."
