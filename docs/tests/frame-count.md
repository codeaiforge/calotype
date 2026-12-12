# How many frames to merge (#96)

Calotype captured and merged 12 frames for every photo. Align and merge take most of develop
(about 2.5 s of ~4.5 s for 12 × 12 MP on the Redmi Note 14 5G) and scale with the frame count, but
in good light a few frames already leave no visible noise. This test measures how much noise each
frame count leaves, and the rule that follows.

## Method

Five real bursts from the Redmi (back camera, 12 MP, no people), developed on the desktop from
their first 1, 2, 3, 4, 6, 8 and 12 frames. Noise is measured in the finished JPEG, where the user
sees it: the luma is cut into 16 × 16 tiles, the 30 % flattest tiles of each tone band are kept,
and their noise is estimated with Immerkær's method (robust to smooth gradients). Shadows are
8-bit luma 20–80, the band that local tone mapping lifts (ADR-0021).

## Shadow noise (8-bit levels, standard deviation)

| Burst | Light | 1 | 2 | 3 | 4 | 6 | 8 | 12 |
|---|---|---|---|---|---|---|---|---|
| Balcony | sun, 1/180 s, ISO 50 | 1.34 | 0.51 | 0.39 | 0.35 | 0.32 | 0.31 | 0.30 |
| Balcony 2 | sun, 1/100 s, ISO 50 | 1.13 | 0.44 | 0.36 | 0.34 | 0.29 | 0.28 | 0.25 |
| Kitchen | window, 1/25 s, ISO 597 | 3.22 | 1.22 | 0.70 | 0.52 | 0.40 | 0.36 | 0.32 |
| Kitchen 2 | window, 1/25 s, ISO 946 | 5.32 | 2.79 | 1.68 | 1.15 | 0.72 | 0.55 | 0.42 |
| Chart | dim room, 1/50 s, ISO 296 | 4.32 | 2.10 | 1.22 | 0.93 | 0.70 | 0.57 | 0.45 |

About 0.3 levels is the floor of an 8-bit JPEG; no frame count goes below it. In sun, 3–4 frames are
within 0.1 level of 12 (not visible); indoors at ISO 600 six frames are; in dimmer scenes every frame
still helps.

## Rule

ISO alone does not decide it (the chart at ISO 296 needs more frames than the kitchen at ISO 597):
what matters is the noise in the shadows after the gains lift them. Before align, the pipeline
predicts it from the reference frame's half-size luma and its noise model (variance = S·x + O,
from the DNG noise profile): the 25th-percentile level, through the global gain and the
tone-mapping lift (the same rules as tone mapping) and the sRGB curve.

| Burst | Predicted, 1 frame | Measured, 1 frame | Frames merged by the rule | Needed (measured) |
|---|---|---|---|---|
| Balcony | 2.09 | 1.34 | 4 | 3 |
| Balcony 2 | 2.09 | 1.13 | 4 | 3 |
| Kitchen | 4.21 | 3.22 | 12 | 6 |
| Kitchen 2 | 6.27 | 5.32 | 12 | 12 |
| Chart | 11.6 | 4.32 | 12 | 12 |

The prediction is always higher than the noise actually measured (the fusion lifts shadows less
than the full ratio it assumes), so the rule errs towards more frames: frames = ⌈(predicted ÷
1.2)²⌉, between 3 and 12. It never merged fewer frames than a burst needed; it gives up the saving
in the brighter kitchen (12 where 6 would do). The frames are the run around the sharpest one.

With the rule, the sunny bursts merge 4 frames (shadow noise 0.35 and 0.34 against 0.30 and 0.25
with 12) and align + merge on the desktop drop from 333–369 ms to 131–166 ms; the other bursts are
unchanged. Every photo's record states the prediction, the frames used and the rule.

## On the phone, daylight (2026-12-12)

One outdoor daylight shot on the Redmi Note 14 5G (debug build, first shot, not sustained): the
rule picked **3 of 12 frames**. Develop took **3.75 s** in total. Align plus merge took 0.97 s (305 ms align
on the CPU, 662 ms merge on the GPU), against about 2.7 s for 12 frames. That is 64 % less.
The steps that don't depend on frame count took about 1.9 s: normalize 182 ms, demosaic 118 ms,
local tone 155 ms, encode 406 ms, look 321 ms, sharpen 140 ms, orient 180 ms, jpeg 231 ms and
smaller steps. Another ~0.9 s outside the timed steps was assumed to be the models; since #93 it is timed in the record (`backend`, `models`) and the capture log.

The issue's ~2 s target for good light cannot be met by merging fewer frames. Even with zero
frames to merge, the steps after the merge take longer than 2 s. That remaining cost belongs to the
develop budget work (#93), not to frame count.

## Limits

Five bursts from one phone and one afternoon. Repeat with more scenes (overcast, shade, night
street) before tightening the target or lowering the minimum.
