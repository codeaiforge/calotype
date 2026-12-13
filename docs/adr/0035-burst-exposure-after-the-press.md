# ADR-0035: Frames' exposure chosen for the merge; longer frames taken after the press
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #97. Every burst came from the zero-shutter-lag RAW ring, at the exposure the camera's
auto-exposure picks for a smooth viewfinder. In a dim room the Redmi Note 14 5G caps each frame at
the preview's frame time (70 ms, 1/14 s) and raises ISO to 3700–7450, so twelve frames collect
0.84 s of light. The DNG noise profiles show the shadow noise at those ISOs is shot noise (read
noise under 1/30 of it at ISO 1000 and above), so it falls only with more light in total. The
gyroscope (ADR-0030) measures the hand's motion; OIS is on for every frame (#99); the camera has
MANUAL_SENSOR (exposure 0.1 ms–16 s, ISO 50–16000). The measurements are in
docs/tests/burst-exposure.md.

## Decision
- **The rule lives in the core** (`calotype_pipeline::burst_exposure::plan`, exported as
  `plan_burst_exposure`), so the desktop model (`calotype exposure`) and the phone use one rule.
  Inputs: the camera's exposure, ISO and frame time of the newest frame, the phone's mean angular
  speed over the 0.5 s before the press (gyroscope, about the axes across the lens), OIS, the
  focal length in RAW px, and the sensor's limits.
- **When it acts: dim and steady.** Dim = the camera's exposure within 10 % of the frame time and
  ISO ≥ 800. Frame length = the longest whose blur stays at 6 px of motion left after OIS (OIS
  leaves 0.4 of the gyroscope's motion, measured), capped at 2 s ÷ 12 frames (167 ms), the
  sensor's longest exposure and ISO 50. Exposure × ISO is kept (the camera's brightness, EV
  included). If that is under 1.4 × the camera's exposure, the ring is used as before.
- **Longer frames are taken after the press**: `CameraController.takeManual` pauses RAW in the
  repeating request, empties the ring and submits a `captureBurst` of identical requests (AE off,
  `SENSOR_EXPOSURE_TIME`, `SENSOR_SENSITIVITY`, frame duration = exposure, AWB locked, focus held
  at the newest frame's distance, the same metering regions, OIS on) to the preview and RAW
  outputs, then hands the frames over like `takeFrames`. The status line under the shutter says
  "Hold still · 1.7 s" (the after-the-shutter line of Figma screen 7; no new screen).
- **Bright scenes stay as they are.** Exposing for the highlights would mean a shorter exposure
  in the ring's repeating request, which also darkens the viewfinder; matching the preview's
  brightness belongs to shared/gl and the viewfinder page, outside this change.
- **The record** (`burst_exposure`): source (`ring` / `after_press`), the chosen exposure and ISO,
  the camera's, the motion, OIS, the predicted blur and noise ratio, and the rule in words.
- **Switch** `EXPOSURE_AFTER_PRESS` (features/capture-photo config), on since the phone A/B
  (2026-12-13, docs/tests/burst-exposure.md: shadow noise −25 to −32 %, detail unchanged). Off,
  the ring is used and the record says "switched off" with the rule's wish; debug builds turn it
  off per shot while `files/after-press-off` exists, for alternating A/B runs.
- **A sequence is all or nothing**: it is tied to the session it started on; aborted, timed out
  (abortCaptures, the ring emptied) or with the session replaced (lens switch, screen left), it
  gives no frames. Only frames from its first start are kept, however long it runs; RAW frames of
  the repeating request still in flight are dropped. While it runs, `resumeRaw` from an earlier
  shot waits. The record takes the frames' own exposure, ISO and count from their capture results. Debug builds log one `CalotypeExposure`
  line per burst.

## Consequences
### Positive
- A steady dim shot collects about twice the light: shadow noise about 0.7 of the ring's at the
  same brightness (12 × 141 ms against 12 × 70 ms at 2.2 deg/s).
- One rule on the desktop and the phone; every decision is in the record.
### Negative
- The photo is of the moment after the press, not before it, and the phone must be held for up
  to 2 s; a shake at the press now lands in the frames (the blur drop of ADR-0030 still applies).
- The OIS residual and the blur budget come from bursts without gyro data and one hand; they need
  the device check in burst-exposure.md.

## Alternatives considered
- **Longer frames in the ring** (lower the preview's frame rate): the viewfinder would stutter at
  4–6 fps all the time, not just after the press.
- **More frames at 70 ms**: the ring and the merge hold 12; at shot-noise level 24 × 70 ms equals
  12 × 140 ms in noise but doubles align and merge time.
- **A fixed longer exposure (Night Sight's 333 ms)**: the measured detail at 280 ms and more is
  0.56 of a 70 ms frame or less for a typical handheld motion.
