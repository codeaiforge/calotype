# Optical stabilisation on and off (#99)

OIS is requested on every frame that can end up in a burst (cf16770). The first A/B, at night
with frames after the press, was inconclusive: OIS changes the exposure rule's choice
(`OIS_RESIDUAL`), so the two sets had different ISO and noise. This one keeps the exposure equal.

## Method (Redmi, 2026-12-14, dim lamp light, handheld)

- Debug switches: `files/after-press-off` (every burst from the ring at the camera's own
  exposure, which does not depend on OIS) and `files/ois-off` (OIS left off, read when the camera
  opens). Both arms: 60 ms frames at the same auto ISO.
- 20 shots alternating off / on, the app restarted between shots so the switch takes effect,
  shutter by `adb shell input keyevent 24`, the same framing held by hand. One shot was lost to a
  USB drop: 19 photos, 9 adjacent off/on pairs.
- Per shot: `ois_frames` and the gyro's `predicted_blur_px` from the processing record (the shake
  before OIS: the same measure in both arms), and edge sharpness of the result: in 32 × 32 tiles of
  the luma, Gaussian σ 1 against pixel noise, mean gradient / step height, median over the 10 %
  most contrasty tiles (higher is sharper; only comparable within one framing and light).

## Results

| | OIS off | OIS on |
|---|---|---|
| Shots | 9 | 10 |
| `ois_frames` | 0 of 12 | 11–12 of 12 |
| Gyro shake per frame, median of shots (px) | 4.0 | 3.3 |
| Frames merged | 9–12 | 11–12 |
| Edge sharpness, on − off, 9 adjacent pairs | | median +0.001 (range −0.010 to +0.014); on ahead in 5, behind in 2, level in 2 |

- **The record shows OIS on** for the burst frames on the Redmi (11–12 of 12; a frame before the
  lens settles reads off).
- **No regression.** With a steady hand (2–5 px of shake per 60 ms frame) the difference is within
  the measure's spread. The one shot with real shake (13.5 px, OIS off) was the softest of its
  group; its neighbour with OIS on was the sharpest (the +0.014 pair). The ISO drifted from 1750
  to 3090 during the run (lamp and AE); pairs are adjacent so both arms see the same drift.
- **Not shown:** how much OIS removes from RAW frames under real shake. That needs bursts taken
  while moving, which the steadiness arc (#102) now discourages; the residual 0.4 in the exposure
  rule stays an assumption.
