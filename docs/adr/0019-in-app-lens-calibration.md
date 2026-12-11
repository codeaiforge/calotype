# ADR-0019: In-app ultra-wide calibration by plumb lines
- Status: accepted
- Date: 2026-12-11
- Deciders: Dimitris Sofianos

## Context
The Redmi Note 14 5G's ultra-wide (id 2) reports all-zero `android.lens.distortion`, so its RAW frames
keep the lens's bent edges. No public profile exists for this module, and other phones will be the same.

## Decision
- The user calibrates once per phone in Settings → Lenses (`pages/calibration`, `features/calibrate-lens`):
  a 10 × 7 checkerboard (9 × 6 inner corners, `docs/board`, shown on a flat screen or printed on A4)
  is sampled from the live RAW frames every 0.4 s until it has reached all 3 × 3 areas of the frame.
- `calotype-calib` finds the corners (ChESS response, Förstner refinement, grid growing) and fits a
  radial model (k1, k2, centre fixed) by plumb lines: the board's rows and columns must come out straight.
  No board pose or focal length is needed.
- A fit is used only if it at least halves the bend; otherwise the board was not flat (a curved monitor,
  bent paper) and the user is asked to try again.
- `lens_correct` runs after sharpening and before orienting, bilinear, zoomed just enough to leave no
  empty corners; its parameters go to the `ProcessingRecord`.
- The calibration is stored in app-private storage (`files/lens/<camera id>.json`).

## Consequences
### Positive
- Straight edges on the ultra-wide without a vendor profile; works for any camera with RAW.
- Plumb lines need only straightness, so a screen of any size works.
### Negative
- One more setup step for the user; skipped, photos stay uncorrected.
- No tangential terms or free centre; add them if a fitted profile leaves curved lines on one side.
- Straightening crops the edges a little (the zoom is recorded).

## Alternatives considered
- Full OpenCV-style calibration (pose per view, intrinsics): needs a native OpenCV dependency and more views.
- Hand-tuned profile per device: does not scale and has no measurement behind it.
- Vendor JPEG path: loses RAW merging, the reason Calotype exists.
