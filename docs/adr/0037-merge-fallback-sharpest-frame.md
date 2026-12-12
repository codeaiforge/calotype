# ADR-0037: A burst that cannot be combined keeps its sharpest frame
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Until now, when `develop` failed (frames of different size or CFA layout after a sensor mode
change, a malformed model mask, a panic in the core) the capture reported "Could not save the
photo" and the shot was lost, although every frame had been copied. Screen 37 (#83) asks for the
sharpest single frame instead, said so in the record and on the review.

We also considered calling a merge "failed" when ghost rejection kept little of the other frames.
Measured on 24 real bursts and on bursts mixed from different scenes (docs/tests/merge-fallback.md),
the other frames' weight share does not separate the two (ordinary bursts from 0.38, mixed scenes
0.54 to 0.81), so it is not a usable signal.

## Decision
- The core gets `develop_sharpest` (pipeline) and `CopiedFrames::develop_fallback` (FFI): the
  sharpest frame by the reference rule (least gyro-predicted blur, then gradient energy) developed
  alone, full size, Ultra HDR as usual, without the models' findings (they may be what failed).
- The record's first step is `merge_fallback` with `merged: false`, the error as `reason`, the chosen
  frame and the frames' relative sharpness; `frames_captured` keeps the burst's count and
  `frames_merged` is 1. `generative` stays false.
- capture-photo calls the fallback only when `develop` throws; the burst is kept for re-developing
  as for any photo.
- The review shows screen 37's banner and "Not merged" on the comparison, and the record card reads
  "1 of N (merge failed)"; the full record gives the reason. The banner shows even when the record
  card is turned off in Settings.
- The merge's per-pixel weights are left as they are; no threshold on `effective_frames`.

## Consequences
### Positive
- A shot is lost only when even one frame cannot be developed.
- The record says exactly what happened and why.
### Negative
- The fallback photo is noisier than a merge and has no model-guided white balance or skin tone.
- A develop failure now costs a second, single-frame develop before the photo is saved.
- Re-developing a burst that failed for a lasting reason (mismatched frames) fails again.

## Alternatives considered
- Declaring a failed merge from the ghost-rejection share: rejected, the data shows no threshold.
- Merging only the frames that match the reference's size: more code for a rare case; the sharpest
  frame is what the design asks for.
- Saving the reference frame's "before" preview: too small, and not the sharpest frame.
