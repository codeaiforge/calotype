<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0050: Skin colour: a constraint on white balance and a small chroma lift
- Status: accepted
- Date: 2026-12-16
- Deciders: Dimitris Sofianos

## Context
#127 asked for skin-aware white balance and a gentle skin colour lift, fair across skin tones.
Observers prefer skin a little more colourful than measured, at about the same hue: centre about
a\* 21, b\* 24 (C\* ≈ 32, hue 49°, Zeng & Luo 2011), with more disagreement on chroma than on
hue. Pulling skin towards one hue would erase real differences between people, and face-based
white balance is easily misled (skin can sit near the white-point locus; a face can be lit by
other light than the scene).

The phone gives one white-balance estimate (the camera's), so there is no second candidate to
choose between.

## Decision
- **White balance: a veto, not a target.** With a confirmed face (ADR-0048's rule) and at least
  64 sure-skin samples (mask ≥ 0.8), the skin's median colour after white balance is measured
  in CIELAB (D65) at a mid-grey brightness. Only if its hue is outside 20–95° (no skin tone is
  there: the Monk Skin Tone swatches span 49–89°, real skin about 40–70°) and its chroma is at
  least 5 does the white balance move: gains on the linear sRGB output that take the skin 40 %
  of the way (in log gain) to the nearer edge of the range, with luminance kept.
- **Chroma lift.** After `look`, on skin only: one factor per photo, target C\* 31 over the
  skin's median CIELAB chroma, between 1 and 1.15, weighted by the mask (below 1/64 left
  alone). It is applied by scaling each pixel away from its encoded luma, as Cb and Cr would be:
  on the encoded values this keeps L\* and hue within 0.6 and 1.5° for every Monk tone, and
  matched a per-pixel CIELAB round trip within 0.3 on the three selfies. The round trip itself
  took 248–317 ms on the phone (about 6× the desktop, against 1.2–3× for other steps). The same
  rule and the same cap for every skin tone.
- The record: `white_balance_ccm.skin_veto` (applied, hue, chroma, output gains, range, share)
  and a `skin_colour` step (median chroma, factor, target, cap).

Measured on the desktop with the three kept selfies (lamp light; the phone's skin mask and face
box): the veto stayed off (skin hue 39–46°); the lift was 1.15 on all three, skin C\* 20.5–22.4
→ 23.5–25.8, hue within 0.3°, L\* within 0.3. The `skin_colour` step took 39–132 ms.

Fairness: a unit test runs every Monk swatch through the veto (never fires) and the lift (the
same factor rule, hue within 1.5°, L\* within 0.6).

## Consequences
### Positive
- Skin is a little livelier in the indoor selfies, without a warm or orange shift.
- A white balance that would make skin green or blue is corrected part way.

### Negative
- One factor per photo: in a group photo every face gets the same lift, from their median.
- Patents: face- and skin-based white balance and skin colour correction is a crowded area (US
  9,565,410, US 8,045,014 among others, listed in the Mi 8 Lite selfie report). This design
  follows the published literature (a hue range as a constraint; Zeng's preferred chroma). A
  freedom-to-operate review by counsel is still needed before release (#107).

## Alternatives considered
- **Choosing between white-balance candidates by skin**: the phone has one estimate.
- **Pulling skin towards a preferred hue**: erases real differences between people.
- **A per-pixel chroma target**: would flatten the face's own colour variation.
