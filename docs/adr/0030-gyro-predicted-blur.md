# ADR-0030: Gyro-predicted blur per frame, sampled in shared/camera
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #100. The merge reference was the frame with the most gradient energy, and every frame in
the chosen run was merged. Gradient energy cannot tell a blurred frame from a noisy one, and a
frame blurred by the finger's press still goes into the merge (the sharpness weights of #101 only
reduce its share tile by tile). The phone's gyroscope measures the shake directly. The Redmi's
camera timestamps are REALTIME, the same clock as sensor events, and its rolling-shutter skew is
25.76 ms (docs/device-notes). ADR-0029 put hardware probing in shared/hardware and forbade it from
registering sensor listeners.

## Decision
- **Where the samples live: shared/camera.** `Gyroscope` registers a listener on its own thread and
  keeps the newest 4096 samples (about 20 s) in a `GyroRing`, only while the camera streams
  (started when the repeating request starts, stopped when the camera closes). It sits with the
  frame ring because its only use is matching samples to frames, and Konsist rule 8 allows
  `getDefaultSensor` there. shared/hardware stays read-only (ADR-0029).
- **Who turns it on: the capture feature, from the Hardware snapshot.** `CapturePhoto` asks
  `HardwareProbe` and calls `CameraController.useGyroscope(maxHz)` only when it reports a
  gyroscope. Sampling is at most 200 Hz: the rate Android 12+ allows without
  `HIGH_SAMPLING_RATE_SENSORS`, and ten times the hand's tremor band, so no new permission.
- **Time base.** REALTIME cameras use gyro time as is. A camera that says UNKNOWN is matched to
  CLOCK_MONOTONIC (what such HALs use in practice), then to realtime, by checking that the newest
  frame started within the last 2 s on that clock; when neither fits, there is no prediction.
- **The prediction (Kotlin, `predictedBlurPx`).** On a 3 × 3 grid of points, each point's row is
  exposed from the frame's timestamp + skew × row share for the exposure time; over that window
  the path the image travels is the focal length (px) × ∫|ω_xy| dt plus the point's distance from
  the centre × ∫|ω_z| dt; the mean over the grid is the frame's predicted blur in RAW pixels. It is
  computed lazily at ingest, off the shutter's path. It goes to the core as `FrameMeta.predicted_blur_px`
  (`RawFrame::predicted_blur_px`).
- **Use in the core (`select_reference`).** Frames above both 8 px and 3 × the burst's median are
  dropped, never leaving fewer than 3 frames; the reference is the highest gradient energy among
  the kept frames within 1.25 × + 0.5 px of the least blurred. Frames without a prediction are kept
  but not preferred. The merged run is taken from the kept frames around the reference (it may now
  skip a dropped frame, so `Backend::merge` takes frame references).
- **The thresholds are provisional.** They only drop clearly blurred frames until handheld bursts
  measure predicted blur against frame sharpness: debug builds log one `CalotypeBlur` line per
  burst for that (docs/tests/gyro-blur.md).
- **Gradient energy ignores weak gradients**: below 4.6 × the noise model's gradient energy
  (99 % of noise-only gradients), so noise no longer reads as sharpness.
- **Record.** `reference_selection` lists `predicted_blur_px` and `sharpness` per frame,
  `dropped_frames`, `merged_frames` and the drop rule.

## Consequences
### Positive
- The reference and the merged frames avoid frames the hand visibly shook, even when their noise
  or texture scores high; the record shows why a frame was left out.
- Matching works on cameras with UNKNOWN timestamps when they use the monotonic clock.
### Negative
- With OIS on, the prediction is the shake the lens corrected, not what is left: it overstates
  blur. The ratio-to-median rule and the provisional 8 px keep that from dropping sharp frames,
  but the real threshold must come from device data.
- Kept bursts (DNG) do not carry the prediction: re-developing chooses by gradient energy only.
- The gyroscope runs at 200 Hz whenever a camera screen streams (a small, measured-later power cost).

## Alternatives considered
- **Samples in shared/hardware:** ADR-0029 keeps it to read-only probes; a live listener there
  would make it stateful and tie it to the camera's lifetime anyway.
- **Gyro samples through the FFI, integration in Rust:** more data across the boundary and the
  camera timing (skew, exposure, focal length) would have to follow; the per-frame number is all
  the core needs. The maths is unit-tested on the JVM instead.
- **Absolute threshold only:** would drop every frame of an OIS burst taken by a shaky hand.
- **`HIGH_SAMPLING_RATE_SENSORS` for more than 200 Hz:** no benefit below the tremor band's
  Nyquist many times over.
