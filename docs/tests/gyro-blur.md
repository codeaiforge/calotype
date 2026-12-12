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
| — | to measure | to measure | to measure | to measure |
