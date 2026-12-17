<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0051: Front camera meters the face it detects, 4/3 EV below grey
- Status: accepted
- Date: 2026-12-17
- Deciders: Dimitris Sofianos

## Context
#126: the camera metered a face only when the user tapped it, so a backlit selfie came out with a
dark face. Preferred face brightness depends on skin tone: about 0.2–0.5 for light skin and
0.125–0.3 for dark skin on a 0–1 output scale (Intel, EI 2019). Metering a face to grey ignores
that and pushes dark skin bright. A face weighted fully must also not clip a bright background
badly. The Redmi's front camera offers Camera2 SIMPLE face detection and one AE region.

## Decision
- On a front camera with SIMPLE face detection and an AE region, every streaming request asks for
  face detection. With no tap, the largest detected face is the AE region (AE only; the lens is
  fixed-focus).
- The region moves only when the face moves or resizes by a quarter of its width, and is let go
  after 15 results (about 0.5 s) without a face. It never changes while a capture holds the frame
  ring, so a burst keeps one exposure. A tap always wins.
- The face is metered with −4/3 EV of exposure compensation on top of the photographer's own. AE
  brings its region to middle grey (about 0.18 linear, 0.46 encoded) whatever the skin; 4/3 EV
  below lands near 0.07 linear, 0.3 encoded. That is inside the light-skin range and at the top of
  the dark-skin range, so one rule serves both without guessing a skin tone, and the background
  keeps 4/3 EV more headroom than grey metering would leave it.
- Develop is unchanged: `tone_skin` still lifts skin below linear 0.12 by at most 1 stop.
- The record says so: `face_metering_ev` holds the bias, `metering_point` is the face, and
  `exposure_compensation_ev` is the total the camera applied.

## Consequences
### Positive
- Backlit selfies expose for the face without a tap, from the camera's own detector at no CPU cost.
- No skin-tone classification: the same rule for everyone.
### Negative
- The −4/3 EV is set against a typical AE grey target; a camera aiming elsewhere shifts it.
- One AE region: there is no way to weight a whole-frame region against the face, so a very
  bright background can still clip. The merge and `tone_local` recover the face, not clipped sky.
- The camera's AE stays in charge of what "grey" means.

## Alternatives considered
- **Estimate skin tone and pick a per-tone target.** This needs the face's reflectance, which
  can't be told apart from its lighting in a single frame, and it would label people.
- **Meter the face to grey.** This pushes dark skin bright and clips more background.
- **Measure the face in the RAW ring and run our own exposure loop.** It is more control, but it
  duplicates AE. Add it if the phone shows the fixed bias failing.
- **Also on the back camera.** Out of scope for #126 (selfies). The same code works there if
  wanted.
