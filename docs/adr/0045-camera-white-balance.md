<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0045: White balance is the camera's own; local contrast eases off in dim scenes
- Status: accepted
- Date: 2026-12-15
- Deciders: Dimitris Sofianos

## Context
ADR-0018 kept the camera's as-shot neutral but moved it halfway (log space, at most 25 % per
channel) towards a shades-of-grey estimate. No measurement backed the nudge. On four lamp-lit
bursts from the Redmi Note 14 5G (two front-camera selfies, a back-camera indoor shot and a Night
tripod shot, #122) it moved every one the same way: shades-of-grey reads a room of warm colours
(a brown sweater, cream walls) as a redder light than it is, removes too much red, and the photo
turns yellow-green. The camera's own neutral gave white walls, a grey desk and natural skin on all
four.

The same selfies had the lines of the face dug in: local contrast at 1.5, tuned on the indoor face
test (#60), is strong for a room under one lamp brightened ~6×.

## Decision
- White balance is the as-shot neutral (or a model's illuminant, when one is given). The
  shades-of-grey refinement is removed. The record says `illuminant_source: "as_shot_neutral"`.
- Local contrast follows the scene brightness, as the tone target does (its dim and bright
  scene thresholds, #60): 1.5 in bright scenes, 0.75 at or below the dim one, log-interpolated
  between; 1.5 when the brightness is unknown. The record gives the amount used and both ends.

## Consequences
### Positive
- Lamp-lit photos keep the lamp's warmth without the green; faces in dim rooms look as they did.
- One less pass over the image (the estimate read every 7th pixel), and the photo no longer
  depends on a float reduce whose split varied with the thread count.
### Negative
- Where the camera's white balance is wrong, nothing corrects it. A learned estimate needs
  commercially usable training data (ADR-0018), still not available.
- Dim photos have less "pop" than before.

## Alternatives considered
- **A smaller nudge** (a quarter of the way): still green on the selfies, only less.
- **Nudge only when the two estimates agree**: then it moves a few per cent at most, which is not
  worth a pass over the image.
- **Less sharpening**: halving it changed little at viewing size; the lines came from local contrast.
