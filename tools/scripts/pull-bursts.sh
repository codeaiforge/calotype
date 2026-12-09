#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Pulls DNG bursts saved by the debug app into a local, git-ignored folder.
# Usage: tools/scripts/pull-bursts.sh [dest-dir]   (default: core/testdata/bursts/local)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
dest=${1:-core/testdata/bursts/local}
src=/sdcard/Android/data/com.codeaiforge.calotype/files/bursts

command -v adb >/dev/null || { echo "adb not found"; exit 1; }
[ "$(adb get-state 2>/dev/null)" = device ] || { echo "no authorised device (adb devices)"; exit 1; }

mkdir -p "$dest"
adb pull "$src/." "$dest/"
echo "Bursts in $dest (git-ignored). Copy a scene to core/testdata/bursts/real/ only if it is cleared for publication."
