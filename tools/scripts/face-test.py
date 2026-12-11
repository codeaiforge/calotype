#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
"""Indoor face test (#34, docs/tests/face-test.md): Calotype against the stock camera.

  face-test.py chart <portrait.jpg> <chart.png>
      The test chart: the public-domain portrait scaled to an A4 page width (200 dpi), on white.
      Print it at 100 %, or show it full-screen.

  face-test.py measure <chart.png> <out-dir> <photo.jpg>...
      For each photo, BlazeFace (models/face-detector) finds the face and the crop is scaled to
      256 px wide, so every camera is judged at the same scale. Reports
        detail   mean Sobel gradient of the face's luma per unit of its contrast (luma SD), so a
                 brighter or flatter rendering does not count as more or less detail
        grain    SD of a 4-neighbour high-pass over a smooth cheek patch (8-bit levels)
        luma     median luma of the face crop (8-bit): how bright the face is rendered
        chroma   median of max(R,G,B) − min(R,G,B) over the face crop (8-bit): how saturated
      Photos are grouped by file-name prefix before the first "_" (stock_1.jpg, calotype_1.jpg);
      prints a table with medians per group, writes it to <out-dir>/metrics.md with each crop.

Needs numpy, pillow and ai-edge-litert (dev machine only). Photos of real people: measure them
locally and never commit them; commit only metrics and crops of the printed portrait.
"""
import pathlib
import statistics
import sys

import numpy as np
from PIL import Image, ImageOps

ROOT = pathlib.Path(__file__).resolve().parents[2]
MODEL = ROOT / "models/face-detector/blaze_face_short_range.tflite"
A4 = (1654, 2339)  # 200 dpi
CROP_W = 256
CHEEK = (0.55, 0.70, 0.15, 0.35)  # rows, cols of the crop: the subject's right cheek


def chart(portrait: str, out: str) -> None:
    page = Image.new("RGB", A4, "white")
    p = Image.open(portrait).convert("RGB")
    page.paste(p.resize((A4[0], round(p.height * A4[0] / p.width)), Image.LANCZOS), (0, 0))
    page.save(out)


def anchors() -> np.ndarray:
    out = []
    for stride, per_cell in ((8, 2), (16, 6)):
        n = 128 // stride
        for y in range(n):
            for x in range(n):
                out += [((x + 0.5) / n, (y + 0.5) / n)] * per_cell
    return np.array(out, np.float32)


def detect(img: Image.Image, interp) -> tuple[float, float, float, float]:
    """Highest-scoring face box in pixels (x0, y0, x1, y1); the image is letterboxed to square."""
    side = max(img.size)
    square = Image.new("RGB", (side, side))
    ox, oy = (side - img.width) // 2, (side - img.height) // 2
    square.paste(img, (ox, oy))
    x = np.asarray(square.resize((128, 128), Image.BILINEAR), np.float32) / 127.5 - 1
    interp.set_tensor(interp.get_input_details()[0]["index"], x[None])
    interp.invoke()
    outs = sorted(interp.get_output_details(), key=lambda d: d["shape"][-1])
    scores = interp.get_tensor(outs[0]["index"]).reshape(-1)
    reg = interp.get_tensor(outs[1]["index"]).reshape(-1, 16)
    i = int(np.argmax(scores))
    if 1 / (1 + np.exp(-scores[i])) < 0.5:
        raise ValueError("no face found")
    a = anchors()[i]
    cx, cy = a[0] + reg[i, 0] / 128, a[1] + reg[i, 1] / 128
    w, h = reg[i, 2] / 128, reg[i, 3] / 128
    return tuple(np.array([cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2]) * side - [ox, oy, ox, oy])


def luma(img: Image.Image) -> np.ndarray:
    return np.asarray(img.convert("RGB"), np.float32) @ np.array([0.2126, 0.7152, 0.0722], np.float32)


def detail(y: np.ndarray) -> float:
    gx = y[1:-1, 2:] - y[1:-1, :-2]
    gy = y[2:, 1:-1] - y[:-2, 1:-1]
    return float(np.mean(np.hypot(gx, gy)) / y.std())


def grain(y: np.ndarray) -> float:
    h, w = y.shape
    c = y[int(h * CHEEK[0]) : int(h * CHEEK[1]), int(w * CHEEK[2]) : int(w * CHEEK[3])]
    hp = c[1:-1, 1:-1] - (c[:-2, 1:-1] + c[2:, 1:-1] + c[1:-1, :-2] + c[1:-1, 2:]) / 4
    return float(hp.std())


def chroma(img: Image.Image) -> float:
    a = np.asarray(img.convert("RGB"), np.float32)
    return float(np.median(a.max(axis=2) - a.min(axis=2)))


def face_crop(img: Image.Image, interp) -> Image.Image:
    x0, y0, x1, y1 = detect(img, interp)
    face = img.crop((round(x0), round(y0), round(x1), round(y1)))
    return face.resize((CROP_W, round(face.height * CROP_W / face.width)), Image.LANCZOS)


def measure(chart_path: str, out_dir: str, photos: list[str]) -> None:
    from ai_edge_litert.interpreter import Interpreter

    interp = Interpreter(model_path=str(MODEL))
    interp.allocate_tensors()
    out = pathlib.Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    chart_face = face_crop(Image.open(chart_path).convert("RGB"), interp)
    ref = luma(chart_face)
    rows = [("chart", "chart (source)", detail(ref), grain(ref), float(np.median(ref)), chroma(chart_face))]
    for p in photos:
        face = face_crop(ImageOps.exif_transpose(Image.open(p)).convert("RGB"), interp)
        name = pathlib.Path(p).stem
        face.save(out / f"{name}_face.png")
        y = luma(face)
        rows.append((name.split("_")[0], name, detail(y), grain(y), float(np.median(y)), chroma(face)))
    lines = ["| Photo | Detail per contrast | Cheek grain (8-bit) | Face luma | Face chroma |", "|---|---|---|---|---|"]
    lines += [f"| {n} | {d:.3f} | {g:.2f} | {lu:.0f} | {c:.0f} |" for _, n, d, g, lu, c in rows]
    lines += ["", "| Camera | Shots | Median detail | Median grain | Median luma | Median chroma |", "|---|---|---|---|---|---|"]
    for grp in sorted({r[0] for r in rows} - {"chart"}):
        rs = [r for r in rows if r[0] == grp]
        lines.append(
            f"| {grp} | {len(rs)} | {statistics.median(r[2] for r in rs):.3f} | {statistics.median(r[3] for r in rs):.2f}"
            f" | {statistics.median(r[4] for r in rs):.0f} | {statistics.median(r[5] for r in rs):.0f} |"
        )
    (out / "metrics.md").write_text("\n".join(lines) + "\n")
    print("\n".join(lines))


if __name__ == "__main__":
    if len(sys.argv) >= 4 and sys.argv[1] == "chart":
        chart(sys.argv[2], sys.argv[3])
    elif len(sys.argv) >= 5 and sys.argv[1] == "measure":
        measure(sys.argv[2], sys.argv[3], sys.argv[4:])
    else:
        sys.exit(__doc__)
