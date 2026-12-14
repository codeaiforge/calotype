#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Frames a phone screenshot for the Play listing (#105): 1080 × 1920 (9:16, within Play's 2:1
# limit), the brand's canvas, a caption in Space Grotesk above the screen with rounded corners.
# Usage: tools/scripts/store-screenshot.sh <screen.png> "<caption>" <out.png>
# Screenshots from the phone: adb exec-out screencap -p > screen.png
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
[ $# -eq 3 ] || { echo "usage: $0 <screen.png> \"<caption>\" <out.png>"; exit 1; }
font=android/shared/ui/src/main/res/font/space_grotesk_bold.ttf
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
# The screen at 1500 px tall, corners rounded like the phone's.
convert "$1" -resize x1500 "$tmp/s.png"
read -r w h < <(identify -format '%w %h\n' "$tmp/s.png")
convert "$tmp/s.png" \( -size "${w}x${h}" xc:none -fill white -draw "roundrectangle 0,0 $((w-1)),$((h-1)) 48,48" \) \
  -compose DstIn -composite "$tmp/r.png"
convert -size 1080x1920 radial-gradient:'#26262B'-'#0B0B0C' \
  \( -size 960x300 -background none -fill '#F2F2F2' -font "$font" -pointsize 64 -gravity center caption:"$2" \) \
  -gravity north -geometry +0+50 -composite \
  "$tmp/r.png" -gravity south -geometry +0+60 -composite \
  -alpha off -depth 8 PNG24:"$3"
