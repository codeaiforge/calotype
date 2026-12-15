<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Portrait (#78, M12): design

Status: approved, 2026-12-15. Approach chosen by the owner: person-mask blur now, stereo depth later (#123).

## Intent

A Portrait mode in the mode strip that blurs the background behind **people**, using the person
outline from the segmenter Calotype already ships (MediaPipe multi-class selfie segmenter,
Apache-2.0, `models/person-segmenter`). The blur is something the app adds, so the screen says so
and the photo record lists it. The person's pixels are never changed, and nothing is invented
(`generative` stays false).

Why a person mask and not depth: no depth model has both weights and training data licensed for
commercial use (local research report "Commercial depth and sky models", 2026-12-15). Stereo
from the main and ultra-wide cameras works on this phone but is a project of its own (#123); it
will build on this mask, not replace it.

Done when (issue #78), as amended by this design:
- The blur comes from a licensed model (the shipped segmenter; its model card gains the new purpose
  and ADR-0046 records the decision) — the issue's "depth model … card, ADR" is met by the shipped
  segmenter's card plus ADR-0046, because no depth model qualifies.
- The record lists the blur step; `generative` stays false; the subject's pixels are untouched.
- The blur strength (f/ look) is chosen **before** the shot.

## Goals

- Portrait on both cameras, back and front (the segmenter was made for selfies).
- Background blur that reads like a wide-aperture lens: bright points become round discs, because
  the blur runs in linear light.
- Clean edges at hair and shoulders: the 256×256 mask is refined against the full photo.
- No halo: the background is blurred only from background pixels.
- A Blur slider in the viewfinder, f/1.4 … f/8, default f/2.8, remembered between uses.
- Honest labelling on screen and in the record.

## Non-goals

- Changing or removing the blur after the shot (needs the sharp copy and the mask kept; revisit
  with #123 when real depth makes refocusing worth it).
- Blur in the live preview (the segmenter takes about 190 ms per frame on this phone; the preview
  would stutter). The viewfinder stays sharp; only the photo is blurred.
- Blur that grows with distance (needs depth: #123).
- Blurring around pets or objects (the segmenter only finds people).
- Adding grain to the blurred background to match the person's noise: that would be invented
  texture. The background is simply smoother.

## Anti-goals (a failure even if it works)

- Any change to a pixel the mask is sure is the person.
- Blur with no person in the shot ("guessing" a subject).
- A halo of blurred person around the person, or background showing through hair as a hard cutout.
- Text that claims depth ("depth estimate") when there is none.

## Constraints

- Segmenter output: 6 classes per pixel (background, hair, body skin, face skin, clothes,
  others/accessories), 256×256, stretched over the upright preview, not letterboxed
  (`shared/ml/OnDeviceModels.kt`). Today only skin is used (`AuxInputs.skin`). Person =
  1 − background.
- Masks describe the upright preview and are turned back to the sensor's orientation in the
  `models` step (`Guides`); the person mask follows the same path.
- Develop time ≤ 4.5 s and native heap ≤ 700 MB (docs/performance-budgets.md); Portrait must fit
  within both on the Redmi, back and front.
- Every stage appends to `ProcessingRecord` (CLAUDE.md rule 4). The stage-order test
  (`record_lists_every_stage_in_order`) gains the new step only when Portrait is on.
- Desktop first (CLAUDE.md rule 1): the step is built and checked with `calotype-cli develop` on
  `testdata/` before Android.
- FSD: the slider and banner are UI in the viewfinder's slices; the blur itself lives in `core/`.

## Approaches

1. **Person-mask blur in the core, linear light (chosen).** One new step in the Rust pipeline,
   mask from the shipped segmenter. Licence-clean, works today, people only, uniform blur.
2. **Stereo depth (main + ultra-wide)** — filed as #123: works on anything and grades blur by
   distance, but needs per-phone calibration and a stereo matcher; about a month; quality unproven.
3. **A depth model (Depth Anything / MiDaS)** — rejected: training data not licensed for
   commercial use.
4. **Blur on Android after the JPEG** — rejected: gamma-space blur gives grey, flat highlights;
   it would bypass the record and the desktop-first rule.

## Design

### Core: model input

- `AuxInputs` gains `person: Option<Plane<f32>>`: probability that each pixel belongs to a person
  (1 − background), upright, same size as `skin`.
- `Settings` gains `portrait: Option<PortraitLook>` with `f_number: f32` (1.4 ..= 8.0). `None` is
  Photo mode; nothing changes for it.
- The `models` step turns the person mask to the sensor's orientation like the skin mask, but does
  **not** blur it with `GUIDE_BLUR` (edges matter here).

### Core: new step `portrait`

The person must come out exactly as in a Photo develop of the same burst. So the step only
*prepares* the blur; the blend happens inside `encode`'s single fused pass, after every tone
decision has been made from the sharp image (builder check, 2026-12-15):

- `white_balance_ccm`, `highlights`, `tone_global` and `tone_local` only measure; they keep
  measuring the **sharp** image, so the person's exposure and local tone are identical to Photo.
- The new step `portrait` runs after `tone_local` and before `encode`. It works at **reduced
  resolution** (long edge ~1000 px), so no second full-size image is kept (heap budget):
  1. **Person found?** Coverage = share of mask pixels ≥ 0.5. Under 1 %: no blur; the step records
     `"applied": false, "reason": "no person found"` and the photo is otherwise a normal Photo.
  2. **Refine the mask** at working resolution with a guided filter on the photo's luma
     (classical, He et al.), so the edge follows hair and shoulders.
  3. **Prepare the background layer**: downsample the demosaiced image, apply white balance, the
     colour matrix and the *highlight blend* to it (so clipped lights become neutral discs, not
     coloured ones), then a disc (lens-shaped) blur as a *normalized convolution weighted by
     (1 − mask)*: each blurred pixel averages only background pixels, so the person does not smear
     into the background.
- In `encode`, per pixel: `linear = m·sharp + (1 − m)·blurred`, with `m` and `blurred` sampled
  bilinearly from the reduced-resolution buffers, then tone and the rest of the fused pass as
  today. Where `m ≥ 0.98` the sharp pixel is used as is.
- **Strength**: disc radius = `long_edge × K × (2.8 / f_number)` with K chosen so f/2.8 looks like
  a 24 mm-equivalent f/2.8 portrait at about 1.5 m (builder tunes K; start at 0.012).

Later steps: `sharpen` skips where `1 − m` is high (no point sharpening the blur, and it would
lift noise in it); `look` clarity and `chroma_denoise` work on downscaled planes after the blend,
so person pixels up to about 100 px (about 1/6 of the frame at 640×480) inside the outline may
differ slightly from Photo, by at most 15/65535 (below 0.1 of an 8-bit level; measured in
Task 5, invisible). **"The subject is never changed" therefore means:** person pixels are identical
to a Photo develop of the same burst, except for that invisible difference in a band along the
outline (my call; the measuring section checks it).
The HDR gain map is measured in the same fused pass, after the blend, so it matches.

Budget: the time and heap budgets are checked on the **release** build, as for #103 (my call).
CPU first; move the blur to `calotype-gpu` only if the release build misses 4.5 s.

Record entry for `portrait`:
`{"what": "background blur around people, added by the app", "mask": "person = 1 − background
from <model version>", "f_look": 2.8, "radius_px": …, "coverage": 0.31, "refine": "guided filter
on luma", "subject_unchanged_above": 0.98, "applied": true}`. `generative` stays false.

### Desktop CLI and tests

`calotype-cli develop --portrait 2.8 --person-mask mask.png` (8-bit PNG, white = person, any size,
upright).

Test data (owner's decision, 2026-12-15):
- **In the repo: synthetic only.** Generated test scenes (a "person" shape over a textured
  background with bright points) for automatic checks: blur strength follows the f-look, bright
  points become neutral discs, no halo, the no-person case leaves the photo unchanged, and person
  pixels match the Photo develop outside the edge band.
- **Local only, never committed:** bursts with a real person that the owner takes for this (back
  and front, one with hair against a bright window, one without a person), kept with their masks
  in the git-ignored `core/testdata/bursts/local/`. They are used to tune K and the guided filter
  and to check edges by eye; results go in `docs/tests/portrait.md` (numbers and verdicts, no
  images of people).

### Android

- **Segmenter output**: `Analysis` gains the person probability plane (1 − background) next to
  skin; the FFI passes it into `AuxInputs.person`.
- **Mode strip**: Portrait between Photo and Assist (Figma screen 34 order: Night, Photo,
  Portrait, Pro, Assist; Pro arrives with #77). Available on back and front cameras.
- **Viewfinder in Portrait** (Figma screen 34, node 38:575):
  - Banner at the top: "Blur is added by the app · listed in the photo record".
  - Blur slider above the mode strip: "Blur", f/8 … f/1.4, label "f/2.8 look"; stored in settings.
  - Footer under the shutter: "Blur around people · the subject is never changed"
    (Figma's "from a depth estimate" is not true here; update the Figma frame to match).
  - Figma's "Drop a portrait" frame is a placeholder in the design, not a feature: left out.
- **Capture**: the same burst as Photo; the models run as today; `Settings.portrait` carries the
  slider's f-number.
- **After the shot** with no person found: a short message, "No person found — saved without
  blur".
- **Gallery**: a "Portrait" filter from the record (like Night). Re-develop (ADR-0011) re-applies
  the same f-look from the record.
- **Accessibility**: the slider has a label and value text ("Blur, f/2.8 look") and accessibility
  actions (increase/decrease, like the EV slider); the banner is announced once when Portrait is
  chosen. An a11y test covers the slider and banner.

### Docs

- ADR-0046: Portrait from the person mask; why no depth model; stereo deferred to #123.
- `models/person-segmenter/README.md`: new purpose "Portrait background blur"; known limit:
  people only.
- CHANGELOG; docs/performance-budgets.md gains Portrait develop time (back and front).

## Measuring (docs/tests/portrait.md)

On the Redmi, back and front: 5 shots with a person at about 1–2 m against a busy background, 2
without a person, 2 with hair against a bright sky or window. Check edges (hair, glasses,
shoulders), halo, the no-person message, develop time and heap against the budgets, and that
person pixels match a Photo shot of the same burst (re-develop without Portrait and compare).

## Left to the builder

- K and the reduced resolution for the blur (speed vs. disc quality).
- Guided-filter radius and epsilon.
- Whether the blur runs on CPU or the existing GPU crate (`calotype-gpu`), within the budget.
- The exact coverage threshold, if 1 % misfires on the goldens.
