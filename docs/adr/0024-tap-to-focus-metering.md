# ADR-0024: Tap to focus, AE/AF lock and exposure compensation
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Screen 30 (Figma node 38:128, issue #70): tap focuses and meters there, hold locks AE/AF until the
next tap, sliding ☀ sets exposure compensation. The preview the user taps is not the sensor image:
the GL renderer centre-crops the upright camera image to fill a 390 × 500 dp box, the buffer is
turned by the sensor orientation, the front camera is mirrored, and zoom may crop the active array.
Every lens on offer behaves differently: the Redmi's main camera focuses, its ultra-wide and front
camera are fixed focus. The ZSL ring means the photo comes from frames already streaming, so the
controls must be on the repeating request, not only on a shutter request.

## Decision
- `shared/camera` owns the state (`MeteringState`: tapped point, lock, EV steps, the camera's EV
  range and step, whether the lens focuses) and applies it to every streaming request, including the
  preview-only request used while a capture holds the RAW ring, so the preview does not jump.
- The tap is mapped with pure functions (`viewToSensor`, `meteringRegion`, unit tested): undo the
  centre-crop, the front mirror and the rotation; then place a square 14 % of the shorter side of
  what the preview shows (Figma's 54 dp box over 390 dp) inside the current crop region, clamped to
  it. Regions use `CONTROL_AE_REGIONS` always (when `CONTROL_MAX_REGIONS_AE` > 0) and
  `CONTROL_AF_REGIONS` with `CONTROL_AF_MODE_AUTO` plus a cancel / start trigger only on a lens that
  focuses; a fixed-focus lens only meters.
- AF stays where the tap put it (AUTO mode) until the next tap or a camera change; there is no
  timed return to continuous AF. Hold adds `CONTROL_AE_LOCK`. A lens or side switch resets point,
  lock and EV (ranges differ per camera).
- Exposure compensation is `CONTROL_AE_EXPOSURE_COMPENSATION` in the camera's own steps, within
  `CONTROL_AE_COMPENSATION_RANGE`. The slide moves ☀ 23.5 dp per EV (±2 EV fills the 94 dp track).
- The record gets `exposure_compensation_ev` (result value × step) and `metering_point` (centre of
  the AF region, else AE region, that the *request* carried, as shares of the active array), so a
  camera's own default region is never mistaken for a tap.
- UI lives in `features/manual-exposure` (`FocusAndExposure`); TalkBack custom actions cover every
  gesture: focus on the centre, lock / unlock, brighter / darker (a third of a stop each).

## Consequences
### Positive
- Photos say whether the photographer pushed exposure or picked the focus point.
- The mapping is testable without a phone; zoom (crop region) is handled by the same code.
### Negative
- After a tap, AF does not follow a moving subject until the next tap.
- The front camera's mirror is assumed horizontal in the upright image (Android's default for
  SurfaceTexture outputs); a phone that differs maps taps mirrored.
## Alternatives considered
- Return to continuous AF after a few seconds (Pixel-style): hides the EV and point the user set,
  and the issue asks for the lock to survive until tapped again.
- Regions read back from the capture result for the record: HALs report their own defaults there.
