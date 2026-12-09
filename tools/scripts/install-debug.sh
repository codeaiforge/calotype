#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Builds the debug app and installs it on the connected phone. Tries adb first (owner user
# only); if the phone refuses USB installs (HyperOS, see docs/device-notes), copies the APK
# to Download/ for a one-tap install from File Manager.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)/android"
command -v adb >/dev/null || PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools:$PATH"
[ "$(adb get-state 2>/dev/null)" = device ] || { echo "no authorised device (adb devices)"; exit 1; }

./gradlew -q :app:assembleDebug
apk=app/build/outputs/apk/debug/app-debug.apk
version=$(sed -n 's/^app.versionName=//p' gradle.properties)

if adb install --user 0 -r "$apk" 2>&1 | tee /dev/stderr | grep -q '^Success'; then
  adb shell am start --user 0 -n com.codeaiforge.calotype/.app.MainActivity >/dev/null
  echo "Installed and started."
else
  dest="/sdcard/Download/calotype-$version-debug.apk"
  adb push "$apk" "$dest" >/dev/null
  echo "The phone refused a USB install. Copied to $dest:"
  echo "open File Manager → Internal storage → Download → calotype-$version-debug.apk → Install."
fi
