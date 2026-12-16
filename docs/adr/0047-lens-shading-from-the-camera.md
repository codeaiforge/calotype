<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# ADR-0047: Lens shading correction from the camera's own map
- Status: accepted
- Date: 2026-12-16
- Deciders: Dimitris Sofianos

## Context
Camera2 never corrects RAW_SENSOR images for lens shading. That correction is applied only to
processed outputs (YUV and JPEG). The camera does report its map with each frame
(`STATISTICS_LENS_SHADING_CORRECTION_MAP`) when the request asks for it. Calotype develops RAW,
so until now its photos kept the lens's vignetting and colour shading. The corners came out
darker, and on a small front lens slightly tinted. This shows most in selfies: a wide lens (about
91° diagonal on the Redmi Note 14 5G's front camera), with the face often near a darkened edge
(#125, milestone M16 — Selfie quality).

Both cameras of the Redmi offer the map (17 × 17 points on the front camera, map mode ON
available). Lens calibration in the app (ADR-0019) covers distortion only.

## Decision
- Every RAW request sets `STATISTICS_LENS_SHADING_MAP_MODE = ON`. Each frame's metadata
  (`FrameMeta.shading`) carries the map as Camera2 gives it: four gains per point (R, G on even
  rows, G on odd rows, B), row-major, covering the whole active array. The FFI refuses a map of
  the wrong size or with gains that are not finite and positive.
- A new pipeline step, `lens_shading`, runs on the merged (or single) mosaic just before
  demosaic. It uses the reference frame's map, interpolated bilinearly at each Bayer site. The
  record gives `applied`, the map size and the range of its gains; `applied: false` when the
  camera gave none.
- The on-device models' preview applies the same map, so they see what the photo will look like.
- Kept DNGs store the map as four DNG GainMap opcodes in OpcodeList2 (one per Bayer site, pitch
  2, the whole image), the same layout Android's DngCreator writes. The desktop reads it back,
  so a re-develop matches the phone.

## Consequences
### Positive
- Even brightness and colour to the corners, on every camera that reports a map, with no
  per-device calibration.
- Applying the map before demosaic means interpolation never mixes shaded and unshaded colours.

### Negative
- Applying the gains raises the noise in the corners along with the signal. On the Redmi's front
  camera the map runs from 1.01 at the centre to 4.6× at the extreme corner. On a lamp-lit
  11-frame selfie, the corners at 100 % showed fine grain and no colour blotches: the merge has
  already averaged most of the noise. The step took 43 ms of a 2.29 s develop (5 MP).
- Samples clipped at white are scaled past 1.0, by a different gain per channel. The highlight
  step's threshold (it starts at 0.90) still counts them as clipped. A bright but unclipped
  corner that the gains lift over that threshold is blended towards neutral as if it were clipped.
- DNGs kept before this change have no map and develop as before.

## Alternatives considered
- **A per-device flat-field calibration in the app** (like ADR-0019): more work for the user,
  and it duplicates what the camera already measures per frame.
- **Correcting after demosaic in RGB**: simpler, but the CFA's four sites have different
  shading, and the map is defined per site.
