<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Portrait on the phone (#78, ADR-0046)

Redmi Note 14 5G, release build, back and front cameras. Portrait chosen in the mode strip, the
Blur slider at its default f/2.8 unless a row says otherwise. `files/records` gives each photo's
record; no images of people are committed, only numbers and verdicts.

## Method

1. **With a person:** 5 shots of a person at about 1 to 2 m against a busy background, on each
   camera. Check edges (hair, glasses, shoulders), halo, and that bright background points are
   round discs.
2. **Without a person:** 2 shots. The screen must say "No person found — saved without blur" and
   the record `"applied": false, "reason": "no person found"`; the photo is a normal Photo.
3. **Hair against a bright sky or window:** 2 shots. Check that the background does not show
   through hair as a hard cutout.
4. **Budgets:** read develop time and the native heap peak (`capture:` log) for every shot.
   Develop ≤ 4.5 s and heap ≤ 700 MB (docs/performance-budgets.md).
5. **The subject is never changed:** re-develop each burst without Portrait and compare it to the
   Portrait photo. Person pixels (mask at least 0.98) must match except in an edge band. On the
   desktop the band was measured at up to about 100 px (about 1/6 of the frame) inside the
   outline at 640×480, by at most 15/65535, below 0.1 of an 8-bit level. The cause is that look
   clarity and `chroma_denoise` work on downscaled planes after the blend. On the phone, the
   difference outside that band must be zero and inside it below 1 of an 8-bit level.
6. **Record and labels:** the record lists the `portrait` step with the f-look, radius and
   coverage, and `generative` is false; the banner reads "Blur is added by the app · listed in the
   photo record"; the gallery's Portrait filter shows these photos.

## Results

Owner session, 2026-12-16, on the Redmi Note 14 5G (debug build for the looks, benchmark build for
the times). Blank cells were not tested.

| Check | Back | Front | Pass |
|---|---|---|---|
| Person: edges (hair, glasses, shoulders) | glasses and short hair clean; a jacket on the chair is kept sharp as clothing | clean | yes |
| Person: halo | none after the edge ramp | a pale sweater fringe at f/1.4, fixed by the edge ramp (0.3–0.6) | yes |
| Person: bright points are discs | | desktop develop of a kept burst: tree lights are round discs | yes |
| No person: message and record | no blur, `portrait` step 28–38 ms | message shown, record says "no person found" | yes |
| Hair against bright window | | crisp, no cutout or see-through | yes |
| Develop time (≤ 4.5 s) | median 4.12 s (4.04–4.25), 12 MP | median 2.15 s, 5 MP | yes |
| Native heap peak (≤ 700 MB) | 578 MB | 310 MB | yes |
| Subject unchanged outside the edge band | | | desktop only |
| Edge band: width and largest difference | | | desktop only |
| Record and labels | f-look 1.4, 2.8 and 8 recorded; radius 48 px at f/2.8 | radius 31, 62 and 11 px at f/2.8, 1.4 and 8 | yes |

Times per step are in docs/performance-budgets.md, "Portrait (#78)".

Found in this session: a thin dark line along the tree's outline against a bright window. The
local tone map's per-pixel fit, made on the sharp picture, was evaluated on blurred pixels, and a
smooth slope crossing the fit's clamp drew a line. The background now takes the tone map's own
gain, from the sharp picture at 1/8 size, blurred as far as the background
(`blurred_background_slope_has_no_tone_line`). Re-developed on the desktop from the kept burst:
the line is gone, and a new front-camera shot on the phone confirms it.

Then: the treetop right above the head stayed sharp. The segmenter classed it "others" (its
accessory class, as for glasses), and person was 1 − background. "Others" now counts only close
around the face (`accessories_count_as_the_person_only_close_around_the_face`); checked by running
the segmenter on that photo on the desktop. Re-shot on the phone: glasses sharp, the tree blurred.

Then: a tree star touching the top of the head stayed sharp. The phone's own mask (dumped from a
debug build) had a noise floor of about 0.07 and faint ghosts of background objects, from the GPU
running the segmenter at FP16; the star's ghost merged with the head's edge. The desktop CPU mask
of the same preview had none. The GPU now runs at FP32 (ADR-0027,
`gpu_runs_the_models_at_full_precision`); re-shot on the phone, the mask matches the CPU's and the
star is blurred. Develop time: 2.50 s (debug build), as before.

Known limit: an ornament right against the ear can stay sharp. The segmenter itself labels it face
skin, on the CPU too, so no mask refinement removes it.
