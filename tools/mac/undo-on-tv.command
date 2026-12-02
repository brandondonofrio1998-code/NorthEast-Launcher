#!/bin/bash
# Puts the living room TV back exactly as it was: stock home screen, service off, NorthEast removed.
# Run from Terminal:  bash ~/Documents/"NorthEast Launcher"/undo-on-tv.command
set -u
cd "$(dirname "$0")" || exit 1
TV="${TV:-10.0.0.78:5555}"
if [ -x ./platform-tools/adb ]; then export PATH="$(pwd)/platform-tools:$PATH"; fi
command -v adb > /dev/null || { echo "adb not found; run install-on-tv.command first."; exit 1; }
adb connect "$TV"
bash ./device.sh -s "$TV" --package com.northeast.launcher.debug restore --uninstall 2>&1 | tee tv-undo-log.txt
