#!/usr/bin/env bash
# camprobe-adb.sh — what the camera HAL really has (no root needed) vs what apps get.
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Usage: enable USB debugging on the phone, connect, run:  ./camprobe-adb.sh
set -uo pipefail

command -v adb >/dev/null || { echo "adb not found (sudo apt install android-tools-adb)"; exit 1; }
[ "$(adb get-state 2>/dev/null)" = "device" ] || { echo "No authorised device. Run 'adb devices' and accept the prompt on the phone."; exit 1; }

OUT="camprobe_adb_$(date +%Y%m%d_%H%M%S)"
mkdir -p "$OUT"
echo "Writing to $OUT/"

adb shell getprop                              > "$OUT/getprop.txt"
adb shell dumpsys media.camera                 > "$OUT/dumpsys_media_camera.txt" 2>&1
adb shell pm list packages                     > "$OUT/packages.txt"
adb shell cmd package list features            > "$OUT/features.txt" 2>&1

# Camera-related system properties (Xiaomi aux-camera allow-lists usually show up here)
grep -iE 'camera|aux|privapp|packagelist' "$OUT/getprop.txt" > "$OUT/props_camera.txt"

# Pull the in-app CamProbe report + sample images if the app has run
adb pull /sdcard/Android/data/com.codeaiforge.camprobe/files "$OUT/app_results" >/dev/null 2>&1 \
  && echo "Pulled CamProbe app results." || echo "(CamProbe app results not found yet — run the app first)"

echo
echo "================ DEVICE ================"
grep -E '\[ro.product.model\]|\[ro.product.device\]|\[ro.build.version.release\]|\[ro.build.display.id\]|\[ro.mi.os.version|\[ro.miui.ui.version' "$OUT/getprop.txt"

echo
echo "================ HAL CAMERA DEVICES (what the driver has) ================"
grep -iE 'Number of camera devices|Number of normal camera|Camera ID:|== Camera device|Device [0-9]+ (is|maps)|device@[0-9.]+/[a-z]+/[0-9]+' "$OUT/dumpsys_media_camera.txt" | sort -u | head -60

echo
echo "================ AUX / ALLOW-LIST PROPERTIES ================"
grep -iE 'aux|privapp|packagelist|whitelist' "$OUT/props_camera.txt" || echo "(none visible — allow-list may be in a vendor config file, needs root)"

echo
echo "================ CAMERA APPS INSTALLED ================"
grep -iE 'camera|gcam' "$OUT/packages.txt"

echo
echo "================ COMPARE ================"
if [ -f "$OUT/app_results"/camprobe_*.txt ] 2>/dev/null || ls "$OUT"/app_results/camprobe_*.txt >/dev/null 2>&1; then
  grep -E 'cameraIdList|hidden ids|physical-only' "$OUT"/app_results/camprobe_*.txt | head -5
  echo "-> Any camera in the HAL list above but missing here = hidden from third-party apps by Xiaomi."
fi
echo
echo "Done. Send me the folder $OUT/ (or the two key files: dumpsys_media_camera.txt and app_results/camprobe_*.txt)."
