# ADR-0044: Night mode, from handheld to tripod
- Status: accepted
- Date: 2026-12-14
- Deciders: Dimitris Sofianos

## Context
Night (#76, M12) must take night photos both handheld and on a tripod. Photo mode's dim-light
rule (ADR-0035) stops at 12 frames × 167 ms = 2 s, too short for a phone resting on something.
Phones have no mechanical shutter, so Figma's "last black shot" (a dark frame for hot pixels)
cannot be taken without covering the lens. Design: docs/superpowers/specs/2026-12-14-night-mode-design.md.

## Decision
- **One rule, two regimes.** The core's exposure rule (`burst_exposure::plan`) takes a mode.
  Night always takes 12 frames after the press, the longest the 6 px blur rule allows, capped by
  the ISO floor (exposure × ISO kept), the sensor and a budget chosen by the motion over the last
  1 s: at most 0.25 deg/s is **tripod** (16 s in all, 1.33 s a frame), otherwise **handheld**
  (4 s in all, 333 ms a frame); never shorter than the camera's own frames (moving that much,
  Night takes the camera's exposure). Without a gyroscope, and on the front camera, Night is not
  offered. The app reads the limit from the core (`night_tripod_deg_s`), never its own copy.
- **Settle wait.** On a tripod the frames start once every gyroscope sample of the last 0.5 s is
  at or under 0.25 deg/s (a mean would hide a knock), counting only samples after the press, at
  most 2 s; otherwise the plan is redone
  handheld, the record keeping the measured motion and saying the settle wait ran out. The shot
  holds the camera from the press, so no other capture starts during the wait. The volume key
  is the shutter in Night too.
- **Stop keeps what arrived.** Stop exposure ends the sequence and develops the sequence's own
  frames already delivered when there are at least 3 (the merge's minimum), after waiting at most
  one frame's time for the frame being read out; the record's `burst_exposure` says
  `stopped_after`. Leaving the screen, a lens switch and timeouts stay all or nothing (ADR-0035).
- **Hot pixels found across frames.** A pixel more than 8σ above the median of its four nearest
  same-colour neighbours in every frame, with none of the four sites next to it (other colours)
  3σ above their own, is hot: stars move between frames and a lamp or lit window is wider than
  one site, so both are kept. For
  frames of 250 ms or more it is replaced by that median in the merged mosaic, after the merge,
  at every site where a frame's copy landed (each frame's alignment offset), so handheld copies
  go too. The `hot_pixels` step records count, sites fixed, threshold and the exposure gate.
- **One capture path.** Night develops through the viewfinder's `CapturePhoto` (same queue,
  memory gate, processing card); the record says `capture_mode: "night"` and the gallery filters it.

## Consequences
### Positive
- Capture, merge, record and re-develop are reused; memory and develop time are a 12-frame burst's.
- A bump spoils a frame, not the photo; nothing is invented and every step is recorded.
### Negative
- Slightly more read noise than one long frame in near-total darkness.
- Hot pixels are fixed after the merge, not in each frame: a handheld hot pixel is fixed at up to
  four sites per frame (where its copy landed), which can soften a little real detail there
  (copying 12 frames to fix them first would cost ~290 MB).
- Tripod detection relies on the gyroscope's floor at rest (0.05 deg/s measured) staying under 0.25.

## Alternatives considered
- **One frame up to 16 s** (Figma's design): least read noise, but nothing to merge, hot pixels
  stay, a bump ruins it, highlights clip, re-develop has one frame.
- **More than 12 tripod frames merged as they arrive**: lower noise, but the RAW frames could not
  all be kept for re-develop and the merge would change. Later, if Night is too noisy.
- **Hot pixels fixed in every frame before alignment**: cleaner on handheld, but needs a copy of
  every frame.
