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
   - **Face luma** and **face chroma**: medians over the crop of luma and of max − min of R, G, B
     (8-bit): how bright and how saturated the face is rendered.

Calotype JPEGs developed on the desktop (`calotype develop`) are in the sensor's orientation: turn
them upright before measuring, or the cheek patch lands elsewhere.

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

## Results, 2026-12-11 (#60, M9: exposure, local contrast, vibrance)

Same five chart bursts as M8, developed on the desktop with M9 finishing:
- **Exposure:** the 99th-percentile target falls from 0.95 in bright scenes to 0.55 in dim ones,
  judged by scene brightness (99th-percentile luminance per exposure second × ISO / 100,
  log-interpolated between 8 and 128).
- **Local tone mapping** ([ADR-0021](../adr/0021-local-tone-mapping.md)): two synthetic exposures
  fused on the 1/8-size luma, applied as an edge-aware gain map; shadows lifted, highlights held.
- **Local contrast:** detail from the 1/8-size luma minus its self-guided filter (32 px at full
  size), × 1.0, weighted towards mid-tones; then a gentle S-curve.
- **Vibrance:** +45 % saturation for the dullest colours, none on skin (the M8 skin mask; the
  desktop runs have no mask, so their face chroma is higher than the phone's).

| | Shots | Median detail per contrast | Median cheek grain | Face luma | Face chroma |
|---|---|---|---|---|---|
| Chart (the painting itself) | 1 | 0.284 | 2.16 | 180 | 35 |
| Stock camera | 5 | 0.305 | 2.45 | 159 | 32 |
| Calotype M8 | 5 | 0.236 | 1.45 | 216 | 26 |
| Calotype M9 | 5 | **0.312** | **1.58** | **188** | 40 |

![Face crops: stock, Calotype M8, Calotype M9](face-test-m9-dim.png)

*Left to right: stock, Calotype M8, Calotype M9 (shot 1 of 5, 256 px crops).*

### A moving real face (metrics only)

Front camera, a dim room lit by one lamp in the frame, the subject moving slightly; five shots
with each app. The photos and RAW bursts were measured locally and deleted.

| | Shots | Median detail per contrast | Median cheek grain | Face luma | Face chroma |
|---|---|---|---|---|---|
| Stock camera | 5 | 0.265 | 4.00 | 117 | 34 |
| Calotype M9, first try (skin floor 0.08) | 5 | 0.293 | 7.47 | 77 | 23 |
| Calotype M9 (skin floor 0.12, coarse local contrast, before local tone mapping) | 5 | **0.276** | 5.16 | **97** | 30 |

## Findings (M9)

- On the chart Calotype now has more detail per contrast than stock (0.312 against 0.305; M8: 0.236)
  with less grain. The face is close to the painting's own brightness (188 against 180), brighter
  than stock (159): local tone mapping lifts the dark room around the chart.
- On a real face Calotype has more detail than stock. The first try was too dark: the lamp set the
  global exposure, and the skin lift stopped at linear 0.08 (8-bit ~79). The floor is now 0.12
  (~97). It stays below mid-grey on purpose, so the darkest skin tones are not brightened beyond
  their real tone; stock puts faces at ~117.
- Local contrast first took its detail from the full-size luma and added grain on the real face
  (5.0 → 7.0). Taken from the 1/8-size luma it adds none.
- Cheek "grain" on a real face is mostly skin texture: after the merge, pixel-level noise is about
  0.5 of 255 levels (Immerkær), and the remainder is texture that Calotype keeps and stock smooths
  away. Calotype will stay above stock on this number unless it smooths skin, which it does not.
