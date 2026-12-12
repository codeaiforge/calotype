# When frames could not be combined (#83)

Screen 37 tells the user that a burst's frames could not be combined and that the sharpest single
frame was kept. This note records which cases that covers, measured on real bursts, and why the
merge's own weights are not used to declare a failed merge.

## Can the merge's weights tell a failed merge?

The merge step records `effective_frames`: the mean total weight per pixel, 1 for the reference
alone, N when all N frames count fully. A merge that rejected most frames (ghost rejection,
misalignment) would have a small share of the other frames, `(effective − 1) / (N − 1)`.

Real bursts from the Redmi Note 14 5G (24 distinct bursts kept by the app, daylight, indoor and
dim, developed on the desktop with `calotype develop`):

| Bursts | Frames merged | Other frames' share |
|---|---|---|
| All 24 | 4 to 12 | 0.38 to 0.95 (median about 0.90) |
| Lowest | 4 | 0.38 |
| Lowest with 12 frames | 12 | 0.57 |

Bursts deliberately made of frames from **different scenes** (the first frame of each of several
bursts, so nothing should combine):

| Mixed burst | Frames | Other frames' share |
|---|---|---|
| 8 scenes, handheld (ois/A) | 8 | 0.54 |
| 5 scenes, handheld (ois/B) | 5 | 0.81 |
| 5 dim scenes (face test) | 5 | 0.56 |
| 3 frames of one scene + 2 of another | 5 | 0.68 |

The robust weights still accept flat and dark areas of an unrelated frame (they differ from the
reference by no more than noise), so a burst that should not combine at all scores above some
ordinary bursts. No threshold on this share separates them: the merge's weights stay per pixel and
the share is not used to call a merge failed. Where a frame does not match, ghost rejection already
keeps the reference's pixels.

## What does fail

`develop` returns an error, or the core panics, when the burst cannot be developed together:

- the frames differ in size or CFA layout, as after a sensor mode change mid-burst (seen when the
  mixed burst above took frames from bursts of two sensor modes: "frames differ in size or CFA
  layout");
- a malformed mask from the on-device models;
- any other failure inside the core (a GPU fault surfaces as a Rust panic).

Then the app calls `develop_fallback` with the failure's class (`mismatched_frames`, `models`,
`internal`; the error's text stays in the log): the sharpest frame by the reference rule
(least gyro-predicted blur, then gradient energy, #100) is developed alone at full size, without the
models' findings, and saved. The record's first step, `merge_fallback`, holds `merged: false`, the
reason, the chosen frame and every frame's relative sharpness; `frames_captured` stays N and
`frames_merged` is 1. The review reads "1 of N (merge failed)" and shows the banner. Only if the
fallback fails too does the capture report "Could not save the photo".

Not a failed merge, and not shown as one:

- a GPU that fails its self-test: align and merge run on the CPU (ADR-0004), recorded in `backend`;
- frames dropped as blurred (#100): never fewer than 3 stay, so a burst of 3 or more always merges;
- a burst of one frame (nothing to combine): "1 RAW".

Reproduce with the CLI built in release: `calotype develop <frames…> -o out.png --record out.json`,
then read `effective_frames` from the `merge` step.
