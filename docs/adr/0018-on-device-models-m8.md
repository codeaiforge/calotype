# ADR-0018: On-device models for M8: MediaPipe face and skin models, no sky model yet
- Status: accepted
- Date: 2026-12-10
- Deciders: Dimitris Sofianos

## Context
Milestone M8 adds segmentation-aware tone mapping and face-aware noise reduction. The models must run
on device (ADR-0007), stay under ~10 M parameters, produce masks and boxes only (ADR-0008), and carry a
licence that allows shipping them in a commercial app, including the terms of their training data.

Candidates checked on 2026-12-10:
- **Faces:** MediaPipe BlazeFace (short range). Google's model card: "Licensed under Apache License,
  Version 2.0"; trained and evaluated on consented images; fairness results across 17 regions, perceived
  gender and 5 skin-tone groups.
- **Skin, hair, clothes:** MediaPipe multi-class selfie segmentation (256×256). Google's model card:
  "Licensed under Apache License, Version 2.0"; mean IoU per Monk skin tone.
- **Sky:** no candidate passes. DeepLabV3 on ADE20K has no official LiteRT file, 32 % mIoU, and ADE20K
  is offered for non-commercial research use; torchvision's segmentation weights are BSD-3 code with
  dataset-derived terms, and their 20 Pascal VOC classes have no sky.
- **White balance:** no learned illuminant model with a commercially usable training set (the public
  colour-constancy sets are for research use).

## Decision
- Ship the two MediaPipe models as Google publishes them: BlazeFace short range (float16 weights,
  0.10 M parameters) and the multi-class selfie segmenter (float32, 4.07 M parameters).
- Tone mapping becomes skin-aware; sky-aware tone mapping waits for a model whose weights and training
  data allow commercial use.
- (Superseded by ADR-0045: white balance is now the camera's as-shot estimate alone.)
  White balance keeps the camera's as-shot estimate, refined by shades-of-grey (Finlayson & Trezzi,
  Minkowski p = 6) in the Rust core: not learned, so it needs no training data. Skin pixels are left
  out of the estimate, and the result moves at most halfway (in log space) and 25 % per channel from
  the camera's estimate. FFCC was considered and rejected: its filters must be trained on a labelled
  colour-constancy set, and the public ones are for research use only (see Context).
- **Precision:** ADR-0007's "int8" is relaxed to "as published, at most float32, and ≤ ~10 M parameters".
  The LiteRT GPU delegate computes in float16 either way; post-training quantisation of these files would
  need Google's training graphs and calibration data we do not have, and would change results that the
  model cards' evaluations describe.

## Consequences
### Positive
- Both models have published licences, fairness evaluations and known limits; nothing was trained by us.
- No dataset-licence risk in the shipped weights.

### Negative
- No sky protection in tone mapping yet; the record and UI must not claim it.
- The segmenter is 16.4 MB in the APK (float32).
- The segmenter is weakest on the darkest skin tones (Monk 9–10: mean IoU 68.3 % vs 77.2 % overall), so
  skin-dependent processing must degrade gently when the mask is uncertain.

## Alternatives considered
- DeepLabV3-ADE20K converted from the official checkpoint: dataset terms unclear for commercial use.
- A colour/position sky heuristic: cheap, but misfires on blue walls and water.
- Training our own models: needs commercially licensed data and a training setup; out of scope for M8.
