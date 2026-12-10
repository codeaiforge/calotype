# Model card: face detector (MediaPipe BlazeFace, short range)

| Section | Content |
|---|---|
| Purpose | Finds faces so noise reduction and sharpening treat them gently (`calotype-finish`, M8 #33). Boxes and 6 keypoints only; no identification (ADR-0008). |
| Source and licence | Google MediaPipe, model card PDF "MediaPipe BlazeFace Model Card (Short Range)" (June 9, 2021), published with the model at [litert-community/MediaPipe-FaceDetector-BlazeFace-Short-Range](https://huggingface.co/litert-community/MediaPipe-FaceDetector-BlazeFace-Short-Range), file from `https://storage.googleapis.com/mediapipe-models/face_detector/blaze_face_short_range/float16/latest/blaze_face_short_range.tflite`. **Apache License, Version 2.0** (stated in Google's model card). Not modified. |
| Format | LiteRT `.tflite`, float16 weights. Input `[1, 128, 128, 3]` float32 RGB in [-1, 1]. Outputs `regressors [1, 896, 16]` (box and keypoints per anchor) and `classificators [1, 896, 1]` (score logits), decoded with SSD anchors and non-maximum suppression. |
| Size | 0.10 M parameters, 229,746 bytes. SHA-256 `b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f`. |
| Evaluation | From Google's model card (not re-run by us): recall averages 98.1 % across 5 skin-tone groups roughly aligned with Fitzpatrick types (range 94.7 %–100 %, 75 images per group); precision 98.6 %–100 % across skin tones; recall 98.4 % across perceived genders; recall 92.5 %–100 % across 17 world regions. Our own check: the indoor face test (#34) on the Redmi Note 14 5G. |
| Limits | Faces must fill ≥ 20 % of the image side, roll and pitch within 45°, yaw within 90°, and be within ~2 m; degrades in poor light, noise and motion. Observed on device: it also fires on some animal faces (a dog), so finishing uses a face box only where the skin mask agrees (#33). Out of scope (per Google): counting crowds, surveillance, identity recognition. |
| Version | `mediapipe-blazeface-short-range-2021-06-09` |
