#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
"""Writes the ultra-wide calibration checkerboard (#36): 10 × 7 squares (9 × 6 inner corners, as
calotype-calib expects) with a one-square white margin.

  board.py <out-dir>   →  checkerboard-a4.pdf (landscape A4, 25 mm squares, vector)
                          index.html (full-screen board for calotype.codeaiforge.com/board)

Standard library only; no fonts, no scripts, nothing fetched.
"""
import pathlib
import sys

COLS, ROWS = 10, 7  # squares
MM = 72 / 25.4  # PDF points per mm


def pdf() -> bytes:
    w, h, sq = 297 * MM, 210 * MM, 25 * MM
    x0, y0 = (w - COLS * sq) / 2, (h - ROWS * sq) / 2
    rects = "".join(
        f"{x0 + c * sq:.2f} {y0 + r * sq:.2f} {sq:.2f} {sq:.2f} re\n"
        for r in range(ROWS)
        for c in range(COLS)
        if (r + c) % 2 == 0
    )
    content = f"0 g\n{rects}f\n".encode()
    objs = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {w:.2f} {h:.2f}] /Contents 4 0 R >>".encode(),
        b"<< /Length %d >>\nstream\n" % len(content) + content + b"endstream",
    ]
    out, offsets = b"%PDF-1.4\n", []
    for i, o in enumerate(objs, 1):
        offsets.append(len(out))
        out += b"%d 0 obj\n" % i + o + b"\nendobj\n"
    xref = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objs) + 1)
    out += b"".join(b"%010d 00000 n \n" % o for o in offsets)
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objs) + 1, xref)
    return out


def html() -> str:
    squares = "".join(
        f'<rect x="{c + 1}" y="{r + 1}" width="1" height="1"/>' for r in range(ROWS) for c in range(COLS) if (r + c) % 2 == 0
    )
    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Calotype calibration board</title>
<style>
  html, body {{ margin: 0; height: 100%; background: #fff; }}
  svg {{ display: block; width: 100vw; height: 100vh; }}
  p {{ position: fixed; bottom: 4px; width: 100%; margin: 0; text-align: center;
       font: 12px system-ui, sans-serif; color: #888; }}
</style>
</head>
<body>
<svg viewBox="0 0 {COLS + 2} {ROWS + 2}" preserveAspectRatio="xMidYMid meet" shape-rendering="crispEdges">{squares}</svg>
<p>Full brightness, screen flat. Then follow Calotype → Settings → Calibrate ultra-wide.</p>
</body>
</html>
"""


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    out = pathlib.Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    (out / "checkerboard-a4.pdf").write_bytes(pdf())
    (out / "index.html").write_text(html())
