# Gyro-predicted blur per frame (#100)

Each burst frame gets a motion blur predicted from the gyroscope (ADR-0030); the core drops clearly
blurred frames and takes the reference among the least blurred, and gradient energy now ignores
gradients weaker than noise. This page holds the measurements; the threshold part is open.

## The noise floor in gradient energy (desktop, measured)

Gradient energy counts a gradient only above 4.6 × what the noise model predicts for it (99 % of
noise-only gradients fall below). Unit test `noise_does_not_count_as_detail` (calotype-align): on
pure noise the score falls to under 6 % of the unfloored one, and a noisy blurred plane no longer
outranks a noisy sharp one.

On the 24 real Redmi bursts of [sharp-tile-merge.md](sharp-tile-merge.md) (no gyro data in kept
DNGs, so only the floor differs), developed with `calotype develop` before (#101 binary) and after:

| | Bursts |
|---|---|
| Same reference, same merged frames | 22 (outputs differ by GPU rounding only: PSNR 73–81 dB) |
| Reference changed | 2: OIS 193156 (1 → 4) and 193207 (8 → 9) |

Both changed bursts are the ISO 12 800, 70 ms, no-detail bursts left out of the #101 tables: every
frame is within 1 % of the others on any measure (unfloored energy 0.997–1.000, energy of a 4 × 4
binned luma, where noise is 4 × lower, 0.983–1.000), so the choice there is a coin toss either way;
shadow noise moves 43.14 → 43.09 and 42.97 → 43.06 levels. Where frames carry detail, the floor
does not change the choice in this set. It matters for dim bursts whose frames differ in noise.

## Threshold for dropping frames (to measure on the phone)

Until measured, a frame is dropped only when its predicted blur exceeds **both 8 px** (full
resolution, about 4 px of the half-size luma alignment sees) **and 3 × the burst's median**, and
never below 3 frames: only clearly blurred frames go. With OIS on the gyroscope sees the shake the
lens corrected, so predictions overstate the blur; the ratio rule protects OIS bursts.

Debug builds log one line per burst:

```
adb logcat -s CalotypeBlur
burst <photo> iso=<ISO> exposure_ms=<ms> ois_frames=<n> reference=<i> frames i:<ms before shutter>:<predicted px>:<sharpness>:<R|M|D|->
```

`sharpness` is the floored gradient energy relative to the burst's sharpest frame; `R` reference,
`M` merged, `D` dropped, `-` not used.

To do on the Redmi (coordinator): 20+ handheld bursts in dim light (1/14–1/25 s, OIS on), some with
a deliberate shake at the press; collect the lines; per burst, rank correlation of predicted blur
against sharpness; across bursts, the predicted blur at which sharpness falls below 0.8 of the
burst's best (the "blurred frame" level of sharp-tile-merge.md). That value replaces `BLUR_DROP_PX`
(calotype-pipeline) and goes in a table here, with the share of frames dropped and the reference
sharpness and result detail before and after, and whether the frames just before the tap are the
shakiest (the `ms before shutter` column).

| Bursts | Spearman ρ (blur vs sharpness), median | Blur where sharpness < 0.8 | Frames dropped | Shakiest frames near the tap? |
|---|---|---|---|---|
| 8 handheld-still, indoor lamp, 70 ms, ISO 5200–7400, OIS on (2026-12-12) | −0.38 (7 of 8 negative; −0.83 and −0.89 in two) | 6–8 px: 68 % of frames below 0.8; 10–13 px: 82 %; 13–25 px median 0.58 | 0 with the provisional rule (8 px and 3× median) | No: median blur 7.4 px within 0.5 s of the press, 8.5 px 1–1.6 s before (shutter pressed over adb, so no finger shake) |

| Predicted blur | Frames | Median sharpness | Below 0.8 |
|---|---|---|---|
| 0–4 px | 12 | 0.86 | 25 % |
| 4–6 px | 17 | 0.84 | 29 % |
| 6–8 px | 22 | 0.76 | 68 % |
| 8–10 px | 12 | 0.70 | 75 % |
| 10–13 px | 17 | 0.70 | 82 % |
| 13–25 px | 10 | 0.58 | 80 % |

Rule set from this: drop above **12 px and 2× the burst's median** (`BLUR_DROP_PX`,
`BLUR_DROP_RATIO`). The reference already prefers the least blurred frame, and the merge weights
soft tiles down (#101), so dropping is kept for frames that are clearly soft rather than at the
0.8 line (6–8 px), where dropping would cost more noise than it saves detail at ISO 6000.
Changed (#122, 2026-12-15): **12 px and 2× the least blurred frame's** prediction, not the median.
A dim handheld selfie (front camera, no OIS, 80 ms) shook through half its burst: median 12.5 px,
so frames at 18 and 24 px were merged beside a 5.8 px reference and the face came out smeared.
Merging only the six frames at 12 px or less was visibly sharper (eyelashes, eyebrows, glasses)
for a little more grain. A burst that shakes evenly still keeps its frames.
Still to do: bursts with a real shake at the press (finger on the shutter), to confirm the 12 px
line and the near-the-tap question.

The same bursts showed frames 7.2–7.5 s older than the shutter merged into two photos (left in
the ring across a pause); a burst now only takes frames within 2 s of its newest
(`MAX_BURST_SPAN_NS`, shared/camera).
