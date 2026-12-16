<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0046: Portrait: background blur from the person mask, in linear light, in the core
- Status: accepted
- Date: 2026-12-15
- Deciders: Dimitris Sofianos

## Context
Issue #78 asks for a Portrait mode that blurs the background. The issue's "depth model, with a
card and ADR" cannot be met as written: no depth model has both weights and training data
licensed for commercial use (local research report "Commercial depth and sky models",
2026-12-15; Depth Anything and MiDaS were rejected on their training data). Calotype already ships
a licensed segmenter (MediaPipe multi-class selfie segmentation, Apache-2.0, ADR-0018) whose
background class gives a person mask. It was made for selfies, so it fits the front camera too.

The blur is something the app adds, not something the camera saw, so the screen and the photo
record must say so (ADR-0008: `generative` stays false, nothing is invented).

## Decision
- Portrait blurs the background behind **people**, using person = 1 − background from the shipped
  segmenter. Its model card gains the purpose "Portrait background blur" and the limit "people
  only". The "others" class (glasses, earrings, hats) counts as the person only within
  r = 0.1 × √(face area) of the face skin, fading to nothing at 3r: on the phone the segmenter took
  a treetop behind the head for a hat and kept it sharp. Glasses and a hat's brim stay sharp; the
  top of a tall hat may soften.
- A new core step `portrait` runs on its own thread alongside `tone_global`, `tone_skin` and
  `tone_local`, before `encode`. It prepares the blur at a long edge of about 1000 px: the mask is
  refined with a fast guided filter (He & Sun, at half that size) on the photo's luma, then narrowed with a smoothstep over 0.3–0.6 so a shoulder keeps no pale fringe, and
  the background layer is white-balanced, colour-matrixed and highlight-blended, then blurred as a
  disc (lens-shaped) normalized convolution weighted by (1 - mask), so only background pixels feed
  the blur and no halo of person appears.
- `encode`'s single fused pass blends per pixel in linear light: `m * sharp + (1 - m) * blurred`.
  The local tone map's gain there is mixed the same way: the person keeps the per-pixel gain, the
  background takes the map's gain from the sharp picture at 1/8 size, blurred as far as the
  background. Evaluated on blurred pixels, the per-pixel fit drew thin lines along sharp outlines.
  Bright points become round discs. Where the mask is at least 0.98 the sharp pixel is used as is.
- Strength is the f-look chosen before the shot: f/1.4 to f/8, default f/2.8; radius =
  `long_edge * K * (2.8 / f_number)`, K starting at 0.012.
- Under 1 % person coverage there is no blur; the record says `"applied": false, "reason":
  "no person found"` and the app shows "No person found — saved without blur".
- The record entry names the blur, the mask's model version, the f-look, the radius and coverage.
  The screen says "Blur is added by the app · listed in the photo record".
- **What "the subject is never changed" means, measured.** Person pixels match a Photo develop of
  the same burst, except in a band along the outline. The band is wider than first guessed: up to
  about 100 px (about 1/6 of the frame) inside the outline at 640×480, by at most 15/65535, which
  is below 0.1 of an 8-bit level and so invisible. The cause is that look clarity and
  `chroma_denoise` work on downscaled planes after the blend, so blurred background reaches a
  little way into the person. The tone decisions (white balance, highlights, tone mapping) measure
  the sharp image and are identical to Photo.
- Stereo depth from the main and ultra-wide cameras is deferred to GitHub issue #123. It will
  build on this mask, not replace it.
- The gallery gets a Portrait filter chip from the record's capture mode.

## Consequences
### Positive
- Licence-clean, works today, on both cameras, with no new model or dependency.
- Disc-shaped highlights and no halo; the person is untouched to well below one 8-bit level.
- Built and checked on the desktop first, and the record keeps the honest labelling.
### Negative
- People only: pets and objects get no blur, and the blur is uniform, not graded by distance.
- The preview stays sharp: the segmenter takes about 190 ms a frame, so only the photo is blurred.
- The blur cannot be changed or removed after the shot except by re-developing from the kept
  frames.
- The mask is 256×256 and not pixel-exact; backlit subjects, hair against bright windows and
  darker skin tones (the model's weakest) can show soft edges.
- The background is smoother than the person's noise; no grain is added, as that would be
  invented texture.
- Develop time and heap rise; both are checked on the release build against 4.5 s and 700 MB
  (docs/tests/portrait.md).

## Alternatives considered
- **Stereo depth (main and ultra-wide)**: works on anything and grades blur by distance, but needs
  per-phone calibration and a stereo matcher, about a month of work with unproven quality. Filed
  as #123.
- **A depth model (Depth Anything, MiDaS)**: rejected, training data not licensed for commercial
  use.
- **Blur on Android after the JPEG**: rejected; blurring in gamma space gives grey, flat
  highlights, and it would bypass the record and the desktop-first rule.
- **Blur in the live preview**: rejected for now; the segmenter is too slow per frame.
