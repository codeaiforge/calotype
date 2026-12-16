<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0048: On skin, sharpening is gated by contrast
- Status: accepted
- Date: 2026-12-16
- Deciders: Dimitris Sofianos

## Context
Sharpening was one unsharp mask everywhere (amount 2, σ 1.5 px, coring at about 1.5 of 255
levels; #34). On a face it raises pores and fine lines as much as lashes and brows. #128 asked for
less on skin and more on the eyes.

The first attempt weighted the amount by the segmenter's skin mask. It failed: the mask is 256
px across the whole frame, an eye is about 10 of its pixels, and the segmenter labels eyes, brows
and glasses as face skin (0.88 mean around the eyes against 0.93 on the cheeks). Every part of
the face got softer, the eyes included (−23 % detail).

## Decision
- Where the skin mask is high, the sharpening is gated by local contrast (|luma − blurred luma|):
  none below `SKIN_TEXTURE` (770 of 65535, about 3 of 255 levels; pores, fine lines), full above
  `SKIN_DETAIL` (1540, about 6 levels; lashes, brows, the iris, glasses rims), with a smoothstep
  between. Off skin, nothing changes. The gate is the skin probability, so it fades out at the
  mask's edge.
- The gate runs only when a face box is confirmed by the skin mask (the same rule as the skin
  tone lift), so skin-coloured walls and wood are never gated.
- No boost on detail. On a lamp-lit 12-frame selfie, ×1.3 and ×1.5 on detail raised the
  isolated dark specks by 60 % and 140 %: in dim light, noise passes the contrast test as detail.
- The record's `sharpen` step gives `skin_gate` and both thresholds.

Measured with the desktop A/B (the same burst, skin mask and face box, only the gate toggled):
fine-detail energy −34 % on the cheek, −30 % on the forehead, −7 % on the eyes, −13 % on the brows;
isolated dark specks around the eyes 113 against 112.

## Consequences
### Positive
- Pores and fine lines are no longer raised, with no smoothing: skin texture stays exactly as the
  merge left it (the finishing rule of #34 holds).
- No new model, no new pass: one more value per pixel in the existing sharpening loop.

### Negative
- Eyes are not crisper (−7 %). Crisper eyes need the eye regions themselves (face landmarks)
  and a cleaner signal than a dim selfie gives. That is follow-up work.

## Alternatives considered
- **Weighting the amount by the skin mask** (the first attempt): softens the eyes with the skin.
- **A boost on high-contrast detail**: amplifies noise spikes in dim light (above).
