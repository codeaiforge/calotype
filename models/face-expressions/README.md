# Model card: face expressions (MediaPipe Blendshape V2)

| Section | Content |
|---|---|
| Purpose | From 146 of the face's landmarks, scores 52 expressions; Assist uses only smiling (`mouthSmileLeft/Right`) and closed eyes (`eyeBlinkLeft/Right`) to describe a photo (`features/describe-scene`, M9 #38). Not used in developing photos (ADR-0008). |
| Source and licence | Google MediaPipe, model card PDF "Model Card Blendshape V2" (November 11, 2022), `https://storage.googleapis.com/mediapipe-assets/Model%20Card%20Blendshape%20V2.pdf`. File `face_blendshapes.tflite` from the same Face Landmarker bundle as [face-landmarks](../face-landmarks/README.md). **Apache License, Version 2.0** (stated in Google's model card). Trained on samples generated from Google's own lab captures (multi-view images with 3D meshes). Not modified. |
| Format | LiteRT `.tflite`, float16 weights. Input `[1, 146, 2]` float32: x, y in image pixels of MediaPipe's 146-landmark subset (`kLandmarksSubsetIdxs` in `face_blendshapes_graph.cc`). Output `[52]` scores in [0, 1] in MediaPipe's order (`_neutral`, `browDownLeft`, …). |
| Size | 955,312 bytes. SHA-256 `4f36dded049db18d76048567439b2a7f58f1daabc00d78bfe8f3ad396a2d2082`. |
| Evaluation | From Google's model card (not re-run by us), 511 lab samples annotated with perceived gender and Monk skin tone 1–10: mean absolute deviation worst case 0.203 across gender and 0.207 across skin tone, both within one standard deviation (0.237) of the whole set. Our check: on MediaPipe's test portrait, smiling 0.955 / 0.926 against MediaPipe's 0.927 / 0.906; eye blink 0.261 / 0.264 against 0.263 / 0.297. |
| Limits | Inherits Face Mesh's limits; sensitive to landmark noise, so Assist reports an expression as sure only well above or below the threshold and as "may be" in between. Out of scope (per Google): life-critical decisions, identification. |
| Version | `mediapipe-blendshape-v2-2022-11-11` |
