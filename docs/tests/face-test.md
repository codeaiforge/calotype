# Face test: Calotype against the stock camera, indoors

Issue #34 (M8). The stock app's known weakness on this phone is soft, smoothed faces indoors
(docs/device-notes/redmi-note-14-5g.md). This test measures face detail and grain for both apps
on the same subject, light and distance, and can be repeated after every change to finishing.

## Subject

A public-domain painting, so the crops can be published: the portrait of Mozart in gala dress
(attributed to Pietro Antonio Lorenzoni, 1763), from MediaPipe's public test assets
(`mozart_square.jpg`). `tools/scripts/face-test.py chart` scales it to an A4 page width.
Photos of real people are measured locally and never committed.

## Protocol

1. Show the chart full-screen on a monitor, brightness 20–30 %, room lights off except one lamp
   (or print it at 100 % and light it the same way).
2. Back camera, 1×, handheld, square-on, the chart filling the frame width.
3. Five shots with the stock camera (Photo mode, defaults), then five with Calotype.
4. `tools/scripts/face-test.py measure <chart.png> <out> stock_*.jpg calotype_*.jpg`:
   BlazeFace finds the face, the crop is scaled to 256 px wide, and two numbers are taken:
   - **Detail per contrast**: mean Sobel gradient of the face's luma divided by its luma SD,
     so a brighter or flatter rendering is not counted as more or less detail.
   - **Cheek grain**: SD of a 4-neighbour high-pass over a smooth cheek patch (8-bit levels).

The chart itself is measured the same way as the reference.

## Results, 2026-12-10 (Redmi Note 14 5G, dim room, chart on a monitor)

"Before" is Calotype 0.7.x finishing (bilinear demosaic, 3×3 sharpening, gentler on faces), as
saved on the phone. "After" is the same five RAW bursts (saved by the debug build) developed with
M8 finishing: Malvar-He-Cutler demosaic and a σ 1.5 px unsharp mask at strength 2 with coring,
the same on faces.

| | Shots | Median detail per contrast | Median cheek grain |
|---|---|---|---|
| Chart (the painting itself) | 1 | 0.284 | 2.16 |
| Stock camera | 5 | 0.305 | 2.45 |
| Calotype before | 5 | 0.219 | 1.26 |
| Calotype after | 5 | **0.238** | 1.50 |

![Face crops: stock, Calotype before, Calotype after](face-test-m8-dim.png)

*Left to right: stock, Calotype before, Calotype after (shot 1 of 5, 256 px crops).*

## Findings

- Calotype now keeps 84 % of the painting's detail per contrast (77 % before): +9 %, at about
  145 ms of sharpening on the phone and develop still within 4.5 s.
- The stock camera scores *above* the painting itself, on detail and on grain: it adds edge
  enhancement and grain-like texture that is not in the subject. That, plus stronger saturation
  and local contrast and a darker exposure, is why it looks crisper.
- Calotype is not yet "visibly sharper than stock". The remaining gap is the look (exposure,
  local contrast, vibrance), tracked in #60 (M9).
- Limits of this run: a static chart on a screen. The stock camera's main indoor weakness,
  motion blur from long exposures on moving faces, does not show here; #60 repeats the test with
  a moving real face (metrics only).
