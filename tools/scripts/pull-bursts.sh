#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Pulls the RAW bursts the app keeps for re-developing (ADR-0011) into a local, git-ignored folder
# and decompresses them to plain DNGs for `calotype develop`. Needs a debug build (run-as) and zstd.
# Usage: tools/scripts/pull-bursts.sh [dest-dir]   (default: core/testdata/bursts/local)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
dest=${1:-core/testdata/bursts/local}
pkg=com.codeaiforge.calotype

command -v adb >/dev/null || { echo "adb not found"; exit 1; }
command -v zstd >/dev/null || { echo "zstd not found"; exit 1; }
[ "$(adb get-state 2>/dev/null)" = device ] || { echo "no authorised device (adb devices)"; exit 1; }

mkdir -p "$dest"
# App-private storage: only a debuggable build lets run-as read it.
adb exec-out run-as "$pkg" tar -c -C files kept | tar -x -C "$dest"
find "$dest/kept" -name '*.dng.zst' -exec zstd -q -d --rm {} \;
echo "Bursts in $dest/kept/<photo>/ (git-ignored). Copy a scene to core/testdata/bursts/real/ only if it is cleared for publication."
