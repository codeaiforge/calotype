# Each frame's exposure, chosen for the merge (#97)

The burst came from the preview's RAW stream at the camera's own auto-exposure. In a dim room the
Redmi Note 14 5G caps every frame at the preview's frame time, 70 ms (1/14 s), and raises ISO to
3700–7450: twelve frames collect 0.84 s of light. This page measures what longer (or shorter)
frames would give, and the rule that follows (ADR-0035).

## Method (desktop, real bursts)

`calotype exposure <burst DNGs> [--motion deg/s] [--no-ois]` (calotype-cli):

- **Noise model**: each DNG's noise profile (variance = S·x + O on normalised samples). Across the
  kept Redmi bursts S = 5.3 × 10⁻⁷ × ISO (ISO 296 to 12 800, within 2 %) and O = 4.79 × 10⁻⁷ +
  1.08 × 10⁻¹² × ISO: read noise is almost the same at every ISO, so in the shadows of a dim
  scene (ISO ≥ 600) shot noise is over 30 × the read noise. The tool checks the model on each
  burst: the median squared difference of two consecutive frames over what the model predicts
  (motion falls out as outliers) is **0.73–1.42** on the dim bursts below (1.0 = exact).
- **Shadow noise** for a frame of exposure t at the same brightness (ISO × t kept): the core's
  own prediction (`shadow_noise`, the frame-count rule's, #96) with S scaled by 70 ms ÷ t. It reads
  high in absolute terms (frame-count.md), so the tables give it relative to the ring.
- **Blur, measured**: a frame k × as long at 1/k the ISO collects the light of k consecutive
  70 ms frames (the frame time equals the exposure, so there is no gap). Their **unaligned** mean
  is that frame, with the motion the hand and OIS really left over k frame times. Detail is the
  mean gradient energy (central differences on the half-size luma) less the energy the noise
  model predicts, relative to one frame's.
- **Blur, predicted**: the gyroscope's motion × focal length × exposure, the share OIS leaves
  (below) applied. Focal length 2770 px (5.243 mm, 24 mm equivalent, on the 4000 × 3000 frame);
  the phone uses each camera's own. The typical handheld motion, 2.2 deg/s, is the gyro-blur
  bursts' median of 7.4 px per 70 ms frame (docs/tests/gyro-blur.md).

Bursts: the 8 handheld dim bursts kept on 2026-12-11 (ISO 3853–6506, 70 ms, OIS on, a lamp-lit
room: OIS 203032, 203043, 203055, 203105, 203304, 203316, 203327, 203338). Left out: the ISO 12 800
bursts with no detail (193156, 193207, 200013: noise is the whole signal, the measure is
meaningless there, as in sharp-tile-merge.md) and 203348 (no noise profile).

## Detail against exposure, measured (dim, handheld, OIS on)

| Frame | 70 ms | 140 ms | 210 ms | 280 ms | 350 ms | 420 ms |
|---|---|---|---|---|---|---|
| Detail, median of 8 bursts | 1.00 | **0.79** | 0.63 | 0.56 | 0.47 | 0.45 |
| Range | — | 0.69–0.95 | 0.53–0.88 | 0.45–0.85 | 0.37–0.81 | 0.34–0.83 |
| One-frame shadow noise ÷ 70 ms frame (model, same brightness) | 1.00 | 0.71 | 0.59 | 0.51 | 0.46 | 0.42 |

The noise column is 1/√k to within 1 %: shot noise. The steadiest burst (203316) keeps 0.85 of its
detail at 280 ms; the shakiest (203338) 0.72 at 140 ms. Motion differs this much from burst to
burst, which is why the rule asks the gyroscope rather than using one exposure.

## Dim scene: per-frame exposures at the same brightness

Camera's choice 70 ms at ISO 6000; typical motion 2.2 deg/s, OIS on. At most 12 frames, and at
most 2 s held still after the press (12 frames fill 2 s from 167 ms up). Detail interpolated
from the table above; shadow noise of the merge relative to the ring's 12 × 70 ms.

| Frame | ISO | Predicted blur (after OIS) | Detail (measured) | Frames | Held still | Shadow noise of the merge |
|---|---|---|---|---|---|---|
| 70 ms (the camera's, ring) | 6000 | 3.0 px | 1.00 | 12 | 0 s (before the press) | 1.00 |
| 100 ms | 4200 | 4.3 px | 0.91 | 12 | 1.2 s | 0.84 |
| **141 ms (the rule at 2.2 deg/s)** | **2980** | **6.0 px** | **0.79** | **12** | **1.7 s** | **0.70** |
| 150 ms | 2800 | 6.4 px | 0.77 | 12 | 1.8 s | 0.68 |
| 250 ms | 1680 | 10.6 px | 0.59 | 8 | 2.0 s | 0.65 |
| 400 ms | 1050 | 17.0 px | 0.46 | 5 | 2.0 s | 0.65 |

Beyond 167 ms the total light is capped by the time held, so noise stops falling while blur keeps
growing: no handheld frame should be longer than 2 s ÷ 12. At the **same capture time** the frame
length does not change shot noise (24 × 70 ms = 12 × 140 ms); the gain comes from holding still
after the press for longer than the ring's 0.84 s, with 12 frames, the most the merge takes.

## The rule (`calotype_pipeline::burst_exposure::plan`)

1. **Not dim** (the camera's exposure under 0.9 × the frame time, or ISO under 800): the ring, at
   the camera's exposure. Below ISO 800, 6 frames already leave invisible noise (frame-count.md)
   and read noise starts to matter (ISO 300: a 2× longer frame lowers one-frame noise by 7 %, not 29 %).
2. **Dim, no gyroscope**: the ring.
3. **Dim**: frame length t = 6 px ÷ (motion × focal length × OIS share), OIS share 0.4 with OIS
   on, 1 without; at most 2 s ÷ 12 = 167 ms, the sensor's longest exposure and what keeps ISO ≥ 50.
   ISO = the camera's ISO × its exposure ÷ t (same brightness, the user's EV included).
4. **t under 1.4 × the camera's exposure** (98 ms at 70 ms): not worth a "Hold still"; the ring.
5. Otherwise **12 frames after the press** (fewer above 167 ms, at least 3).

Where the constants come from: 6 px is where frames fall below 0.8 of a burst's sharpest
(gyro-blur.md, predicted blur 6–8 px); the OIS share is that 6 px over the gyroscope's prediction
for the exposure at which detail falls to 0.8 here: 0.8 at about 137 ms, where 2.2 deg/s predicts
14.6 px, 6 ÷ 14.6 ≈ 0.4. Without OIS there is no measurement (the Redmi always has it on, #99):
the gyroscope's prediction is used as the blur.

Best exposure against the hand's motion (mean over the 0.5 s before the press):

| Motion | OIS on: frame, ISO at 70 ms / 6000 | Merge noise | OIS off: frame | Merge noise |
|---|---|---|---|---|
| 0.5 deg/s (braced) | 167 ms, ISO 2520 | 0.65 | 167 ms | 0.65 |
| 1.0 deg/s | 167 ms, ISO 2520 | 0.65 | 124 ms | 0.75 |
| 1.5 deg/s | 167 ms, ISO 2520 | 0.65 | ring, 70 ms | 1.00 |
| 2.0 deg/s | 155 ms, ISO 2710 | 0.67 | ring | 1.00 |
| 2.5 deg/s | 124 ms, ISO 3390 | 0.75 | ring | 1.00 |
| 3.0 deg/s | 103 ms, ISO 4060 | 0.82 | ring | 1.00 |
| over 3.2 deg/s (over 1.3 without OIS) | ring, 70 ms | 1.00 | ring | 1.00 |

## Bright scenes

| Burst | Light | Raw clipped share (any channel ≥ 98 % of white) |
|---|---|---|
| LTM 145541 | sun, 3.6 ms, ISO 50 | 3.3 % |
| LTM 145550 | sun, 5.5 ms, ISO 50 | 3.3 % |
| LTM 153931 | 9.8 ms, ISO 50 | 0.9 % |
| Dim bursts above (lamps in frame) | 70 ms, ISO 3853–6506 | 2.0–2.4 % |

Daylight frames clip 1–3 % of the frame. Exposing for the highlights (HDR+) would take a shorter
exposure in the ring, i.e. in the repeating request, which darkens the viewfinder by the same
amount unless the preview is brightened to match; that is a shared/gl and viewfinder change, not
made here. **Bright scenes keep the camera's exposure**; the highlights step (#94) and the Ultra
HDR gain map (ADR-0034) handle what clips. The clipped share at the camera's exposure is the
baseline for that later change.

## On the phone

Capture (ADR-0035): when the rule picks frames after the press, `CameraController.takeManual`
pauses RAW in the repeating request and takes 12 manual frames (AE off, exposure and ISO set,
AWB locked, focus held, the same metering regions, OIS on); the status line under the shutter
says "Hold still · 1.7 s". `EXPOSURE_AFTER_PRESS` (features/capture-photo, config) is the A/B
switch, **off** until the OIS share is measured with gyro data (step 3 below). Each photo's record
has `burst_exposure` (source `ring` / `after_press`, the camera's exposure and ISO, motion, OIS,
predicted blur and noise ratio, rule) with the exposure, ISO and frame count the frames' own
capture results report; the rule notes "differs from the plan" when they are more than 2 % off
the plan or fewer frames arrived. A sequence that is aborted, times out (frames + 1.5 s) or sees
the camera change gives no photo ("Could not take the photo. Try again."), and its frames are
dropped. Debug builds log one line per burst, from the frames taken:

```
adb logcat -s CalotypeExposure CalotypeBlur
burst source=after_press motion=2.20deg/s ois=on ae=70.0ms/ISO6000 chosen=141.0ms/ISO2980 frames=12 blur_px=6.0 noise=0.70 rule=dim, steady: longest frames the motion allows
```

To do on the Redmi (coordinator):

1. Same dim scene (lamp-lit room, ISO ≥ 3000 in the camera's choice), handheld: 10 shots with
   `EXPOSURE_AFTER_PRESS = true`, 10 with `false`. Expect `source=after_press` and ~140 ms on most
   of the first; `source=ring` and "switched off" on the second.
2. Develop both sets' kept bursts with `calotype develop`; shadow noise and detail per contrast as
   in sharp-tile-merge.md. Done when shadow noise is lower with the switch on and detail is within
   the frame-count rule's 0.1 level of noise / 5 % of detail.
3. From the `CalotypeBlur` lines of the after-press bursts: the predicted blur against sharpness at
   ~140 ms, to confirm the OIS share (0.4) and whether the press shakes the first frames.
4. Daylight: 5 shots, expect `source=ring` and the camera's exposure.
