# ADR-0020: Assist describes and guides on the phone: face landmarks, expressions and offline speech
- Status: accepted
- Date: 2026-12-11
- Deciders: Dimitris Sofianos

## Context
Assist (#38) speaks guidance toward a face, describes the live view and a saved photo, and can shoot
on its own. Descriptions must be honest about doubt (SURE / NOT SURE) and must not leave the phone
(ADR-0007); the online path (#57) stays a separate opt-in (not in v1, ADR-0022). BlazeFace (ADR-0018) gives boxes and six
keypoints, enough to centre a face but not to tell a smile or closed eyes.

## Decision
- Add two MediaPipe models as Google publishes them (Apache-2.0, cards in `models/`):
  Face Mesh V2 (478 landmarks from an eye-levelled crop of each BlazeFace face) and Blendshape V2
  (52 scores from 146 of those landmarks). Only `eyeBlinkLeft/Right` and `mouthSmileLeft/Right` are read.
- Everything else is measured, not learned: framing from the face box, brightness and the main colour
  from the preview, sharpness as mean |Laplacian| over luma contrast.
- Each statement is SURE or NOT SURE from fixed thresholds (smile ≥ 0.6 sure, 0.3–0.6 "may be";
  eyes closed ≥ 0.6 sure, 0.4–0.6 "may be").
- Speech uses Android's text-to-speech with offline voices only (`isNetworkConnectionRequired` false);
  if none is installed, Assist is silent and the card stays a TalkBack live region.
- Nothing Assist computes is stored. Saved photos follow the normal capture path (record + C2PA).
- JPEG decoding for "describe this photo" goes through the Rust core, so `shared/ml` never touches a
  Bitmap (Konsist rule 5).

## Consequences
### Positive
- Assist works offline, with no new permission and no data leaving the phone.
- Doubt is shown, not hidden; no generated text (`generative` stays false).

### Negative
- Descriptions are templated: faces, framing, light, colour, sharpness, expressions; no objects or text.
- About 3.5 MB more in the APK for the two models.
- The sharpness thresholds are set by eye on one phone and may need tuning.

## Alternatives considered
- An on-device captioning model: none found with weights and training data cleared for commercial use.
- Expressions from BlazeFace keypoints alone: too coarse to tell a smile.
- The engine's default voice: may be a network voice, which would send text off the phone.
