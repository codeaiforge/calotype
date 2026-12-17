<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0049: In selfies, the reference frame has open eyes and the sharpest face
- Status: accepted
- Date: 2026-12-16
- Deciders: Dimitris Sofianos

## Context
Every other frame is aligned and merged onto the reference, so the reference decides the face:
its eyes, its expression, its sharpness. It was the frame with the most gradient energy over the
whole picture (after the gyro drop, ADR-0030). In a selfie the background and clothes outweigh
the face, and a blink is invisible to that score. #129 asked for open eyes and a sharp face.

The models ran once, on a preview of frame 0, and develop waited for them only after merge
(#93): too late for the reference.

## Decision
- On the front camera, the app runs a face pass before the segmenter: the face detector on frame
  0's preview (512 px), then, for the largest face, the eye model (models/face-landmarks,
  models/face-expressions) on a 256 px crop of each frame, twice the face around its centre.
  `CopiedFrames.face_previews` cuts the crops from the copied RAW frames in parallel.
- Develop asks for these scores when it chooses the reference (`MlSource.frame_faces`). Among
  the frames the gyro keeps, the open-eyed ones win: eyes closed at most `EYES_OPEN_MAX` (0.5)
  and at most `EYES_OPEN_TIE` (0.15) above the most open frame. Then the sharpest of them by
  gradient energy over the face box alone. The tie rule came from the phone: with the limit
  alone, a half blink (0.49) beat frames at 0.12 and looked shut in the photo. Without a face or a score, the
  choice is the old one.
- The segmenter runs after the face pass, still during alignment, so the models finish at the
  same point of develop as before.
- The back camera skips the face pass (people are rarely close enough to matter, and its 12 MP
  develop is near the budget). Re-develop asks for it when the photo's record says the reference
  was chosen by the face, so it picks the same frame.
- The record's `reference_selection` step gives `eyes_closed` per frame, `eyes_open_max` and
  `eyes_open_tie` and `sharpness_region` (`face` or `frame`).
- The eye model is compiled at start with the other models; on its first use it cost seconds.

## Consequences
### Positive
- A blink in the sharpest frame no longer becomes the photo's eyes.
- The face, not the background, decides which frame is sharpest.

### Negative
- Develop waits for the face pass before alignment. On the Redmi Note 14 5G (front camera,
  5 MP, 11 frames, lamp light) it took 1.27–1.66 s: the face 0.2–0.4 s, the crops 0.3 s, the eye
  model 0.77–0.97 s (about 80 ms a frame). Develop went from 2.1–2.6 s to 3.3–4.0 s, inside the
  4.5 s budget but with less room. Scoring only the steadiest frames, or the eye model on the GPU,
  would take most of it back.
- Only the largest face counts; in a group selfie the others may still blink.

## Alternatives considered
- **Detecting faces in every frame**: one detection is enough, the frames are already
  steady enough to merge; the crop is twice the face, so small shifts stay inside it.
- **Choosing by eyes after merge**: the reference is fixed by then.

## Amendment (2026-12-17)
The eye models score only the 6 least blurred frames by the gyroscope (all frames without it);
the others are recorded as null. Scoring all 11 made the face pass vary between 1.3 and 2.1 s and
put develop over its budget; 6 frames take 0.75–1.1 s (docs/performance-budgets.md).
