# Merge weights that favour sharp tiles (#101)

The robust merge rejects tiles that do not match the reference (motion, misalignment), but an
aligned tile from a frame softened by hand shake matches well enough to be averaged in at full
weight, and it softens the result. This test measures a fix on real handheld bursts.

## What changed (option A)

Per frame and per alignment tile (16 × 16 half-resolution pixels), on the half-size lumas the
alignment already has, the merge compares the tile's gradient energy (central differences) in the
frame, at the tile's rounded offset, with the same tile in the reference. The energy that noise
alone explains (from the DNG noise model at the tile's level) is subtracted from both. With
`r` = frame ÷ reference (at most 1) and `c` = reference signal ÷ (signal + noise):

    weight = 1 − c · (1 − r²)

so a blurred tile counts less where there is detail to lose, and flat tiles (shadows, sky), where
blur costs nothing and the ratio is mostly noise, keep their weight and their noise reduction.
The weight is interpolated between tile centres like the motion field and multiplies the robust
weight per pixel, on the CPU (`calotype-merge`) and on the GPU (`merge.wgsl`, the weight rides in
the offsets buffer). The GPU-vs-CPU parity test now uses a burst with one blurred frame.

The processing record's merge step lists each frame's mean weight (`sharpness_weights`, the
reference is 1.0) and the exponent (`sharpness_power`).

Option B (a per-frequency Wiener merge as in HDR+, about 4× the tile work) was not built: option A
meets the goal at a small cost (below), so B is left for when the merge moves to tiles in the
frequency domain for other reasons.

## Method

24 real bursts kept by the Redmi Note 14 5G (back camera, 12 MP, handheld, 2026-12-10/11; the
face-chart bursts, the local-tone-mapping bursts and the OIS before/after bursts), developed on
the desktop with `calotype develop` before and after, the frame-count rule active. Measured in the
finished JPEG:

- **Shadow noise**: as in [frame-count.md](frame-count.md) (Immerkær σ of the 30 % flattest
  16 × 16 tiles with luma 20–80, 8-bit levels).
- **Detail per contrast**: mean |gradient| over the 10 % most textured 16 × 16 tiles divided by
  the image's luma SD (the same tiles before and after). In those tiles the edges are about ten
  times the noise, so a noise change of a few hundredths of a level moves this figure by less
  than 0.05 %: the change is detail, not grain.
- **Blur in the burst**: each frame's gradient energy over the sharpest frame's (RAW half-size
  luma, noise not removed, so 0.9 can be noise alone). A burst "has a blurred frame" when a merged
  frame is at 0.80 or below.

Two OIS bursts (ISO 12 800, 70 ms, every frame identical, shadow noise 43) are left out: they
carry no detail to measure. Their weights stay ≈ 0.91 and noise moves by 0.1 of 43 levels.

## Choosing the exponent

Medians over the 22 bursts (9 with a blurred frame, 13 without), from a first version that read
every row of each tile (the final one reads every other row; at exponent 2 its figures differ by at
most 0.1 % detail and 0.01 level):

| Exponent | Detail, blurred bursts | Detail, others | Shadow noise, worst burst | Effective frames lost (median) |
|---|---|---|---|---|
| 0 (before) | — | — | — | — |
| 1 | +1.2 % | +0.7 % | +0.05 | 0.44 |
| **2** | **+2.0 %** (max +5.1 %) | **+1.4 %** | **+0.06** | **0.62** |
| 4 | +2.8 % (max +7.5 %) | +2.6 % | +0.09 | 0.88 |

The frame-count rule (#96) aims at 1.2 levels of shadow noise and treats 0.1 level as not visible.
Exponent 4 spends almost all of that 0.1 on the worst burst; 2 keeps it at 0.06 and gets most of
the detail. Chosen: 2.

## Results, exponent 2

| Burst | Light | Frames merged | Weakest frame (blur) | Lowest mean weight | Shadow noise before → after | Detail per contrast before → after |
|---|---|---|---|---|---|---|
| LTM 145509 | ISO 597, 1/25 s | 12 | 0.67 | 0.66 | 0.32 → 0.32 | 0.450 → 0.454 (+0.9 %) |
| LTM 145519 | ISO 552, 1/25 s | 12 | 0.73 | 0.85 | 1.45 → 1.50 | 0.251 → 0.263 (**+5.0 %**) |
| OIS 193502 | ISO 1654, 1/20 s | 12 | 0.75 | 0.90 | 0.54 → 0.55 | 0.217 → 0.220 (+1.3 %) |
| OIS 200013 | ISO 12 800, 1/14 s | 12 | 0.73 | 0.98 | 5.45 → 5.48 | 0.942 → 0.942 (0.0 %) |
| OIS 203043 | ISO 6250, 1/14 s | 12 | 0.77 | 0.92 | 1.24 → 1.27 | 0.333 → 0.339 (+1.9 %) |
| OIS 203055 | ISO 6431, 1/14 s | 12 | 0.66 | 0.89 | 1.26 → 1.28 | 0.330 → 0.337 (+2.0 %) |
| OIS 203105 | ISO 6506, 1/14 s | 12 | 0.68 | 0.89 | 1.27 → 1.29 | 0.332 → 0.341 (+2.6 %) |
| OIS 203304 | ISO 4912, 1/14 s | 12 | **0.42** | 0.81 | 1.24 → 1.30 | 0.311 → 0.318 (+2.2 %) |
| OIS 203327 | ISO 4131, 1/14 s | 12 | 0.73 | 0.85 | 1.19 → 1.24 | 0.326 → 0.331 (+1.6 %) |
| Chart b1–b5 | dim room, ISO ~300, 1/50 s | 12 | 0.87–0.94 | 0.87–0.94 | 0.42–0.54 → 0.42–0.55 | +1.5 to +3.1 % |
| LTM 145541, 145550 | sun, ISO 50 | 12, 4 | 0.92, 0.98 | 0.93, 0.89 | 0.34, 0.35 → 0.34, 0.36 | +0.3 %, 0.0 % |
| LTM 153914, 153931 | ISO 946 / ISO 50 | 12, 4 | 0.92, 0.85 | 0.90, 0.77 | 0.42, 0.34 → unchanged | +0.8 %, +0.1 % |
| OIS 203032, 203316, 203338, 203348 | ISO 3693–6356, 1/14 s | 12, 12, 12, 11 | 0.81–0.92 | 0.86–0.94 | 1.12–1.30 → 1.16–1.32 | +0.9 to +1.7 % |

"Weakest frame" is among the frames merged; "lowest mean weight" is the lowest per-frame mean in
the record (over all tiles, flat ones included, so it stays well above the blurred tiles' own
weights).

- Detail rises on every burst with a blurred frame but the ISO 12 800 one, where noise dominates
  the tiles' energy and the weights stay ≈ 1 by design. The largest gain, +5.0 %, is on the burst
  whose frames vary most from one to the next (145519), not on the one with the single worst frame
  (203304, +2.2 %): one frame in twelve was only a twelfth of the softening.
- Shadow noise rises by at most 0.06 level (median +0.03): within the 0.1 level the frame-count
  rule treats as not visible. One burst crosses the 1.2-level target (203327, 1.19 → 1.24); the
  bursts above 1.2 were already there before (12-frame cap in dim light).
- Sunny bursts, which the frame-count rule already trims to the sharpest run of 4, barely change.

## Time

Desktop, i9-10900K + GTX 1060, `calotype bench` (12 × 12 MP synthetic burst). The machine was
shared with other agents' builds (load 55–120 on 20 threads), so single runs vary by 2× and only
figures from the same run compare well.

| `calotype bench`, 12 × 12 MP | Before | After |
|---|---|---|
| Align (GPU) + merge (GPU), median of 4 alternating runs | 1.11 s | 1.35 s |
| Merge step (weights included), median | 333 ms | 564 ms |
| Sharpness weights (CPU), median (range) | — | 237 ms (142–597) |
| Sharpness weights ÷ CPU align, same run | — | 7–11 % |

The weights read each luma once more and sum the gradient energy on every other row (no copy);
the GPU merge does one more interpolation per pixel. Earlier versions were slower: one that
wrote a per-pixel energy plane took 1.6–1.9 s, one that read every row 11–27 % of the CPU align.
Criterion (`align_merge --quick`, 12 × 2 MP) measured the every-row version at 8.3 ms.

## On the phone (2026-12-13)

Develop time of 12-frame dim bursts on the Redmi with the weights in: **3.80–4.25 s** over six
back-to-back shots, within the 4.5 s budget ([performance-budgets.md](../performance-budgets.md)).
That is with alignment overlapped with the merge (ADR-0042): the weights are now worked out per
frame while the GPU merges the frame before, inside the `merge` step's 0.49–0.59 s.

## Limits

Bursts from one phone over two days; none from a moving subject, where a frame can be sharp in one
part and blurred in another (the per-tile weight handles that case in principle; it is not
measured here). Detail per contrast is a proxy for sharpness, not a resolution chart.
