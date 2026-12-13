# ADR-0040: Steadiness arc from the gyroscope, volume keys as a shutter
- Status: accepted
- Date: 2026-12-13
- Deciders: Dimitris Sofianos

## Context
Issue #102. Figma shows a steadiness arc on the shutter ring ("Steady ring full = sharpest merge"),
and a tap on the screen shakes the phone just before the burst. The gyroscope samples (ADR-0030)
and the burst exposure rule's blur budget (ADR-0035) already exist.

## Decision
- **The measure is the burst rule's own.** `steadinessFill` (shared/camera) takes the mean x/y
  angular speed of the last 0.3 s (`meanRateDegPerS`, as the rule's `motion_deg_s`) and predicts the
  blur of one frame at the camera's current exposure: rate × focal length × OIS residual (0.4) ×
  exposure, the rule of `blur_px`. The fill is 1 up to the rule's 6 px budget and falls linearly to
  0 at three times it. The constants mirror `BLUR_BUDGET_PX` and `OIS_RESIDUAL` of calotype-pipeline
  (the rule lives in Rust; copying two numbers beats an FFI call every 100 ms).
- **Polled at 10 Hz** by `rememberSteadiness` (capture-photo) while the screen is resumed; null
  without a gyroscope, and then the ring has no arc.
- **UI in the shutter-bar widget**: amber arc clockwise from the top over the ring (node 2:97),
  eased over 150 ms, jumping when the system's animations are off. TalkBack gets the state
  "Steady" (fill ≥ 0.9) or "Hold still" as a state description, not a live region.
- **Volume keys.** `MainActivity.dispatchKeyEvent` hands volume up/down to `VolumeKeys`
  (shared/lib), which calls the handler the viewfinder registered via `VolumeShutter`; with none
  registered the keys keep their system meaning. Down and up are consumed, a held key fires once.
  The handler is the on-screen shutter's action (self-timer, haptic) and only acts when the shutter is ready.

## Consequences
### Positive
- The arc answers the same question as the exposure rule; no new threshold to tune.
- Nothing else in the app changes the volume keys' behaviour.
### Negative
- The two constants must be kept equal to the Rust ones by hand.
- With OIS on, the arc uses the rule's residual, which is provisional (docs/tests/steadiness.md).

## Alternatives considered
- **Key events in Compose (`onKeyEvent`)**: needs focus on a node; the activity sees the key always.
- **A MediaSession / volume-button listener**: broader than needed, and affects other screens.
- **Fill from the rule's FFI call**: exact, but a call across the boundary 10 times a second.
