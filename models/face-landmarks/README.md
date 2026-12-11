# Model card: face landmarks (MediaPipe Face Mesh V2)

| Section | Content |
|---|---|
| Purpose | Finds 478 points on each face BlazeFace found, so the expression model can tell smiling and closed eyes for Assist's descriptions (`features/describe-scene`, M9 #38). Points only; no identification (ADR-0008). Not used in developing photos. |
| Source and licence | Google MediaPipe, model card PDF "Model Card MediaPipe Face Mesh V2" (September 15, 2022), `https://storage.googleapis.com/mediapipe-assets/Model%20Card%20MediaPipe%20Face%20Mesh%20V2.pdf`. File `face_landmarks_detector.tflite` from the Face Landmarker bundle `https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task`. **Apache License, Version 2.0** (stated in Google's model card). Trained on images Google captured on phones' front and back cameras in real-world light. Not modified. |
| Format | LiteRT `.tflite`, float16 weights. Input `[1, 256, 256, 3]` float32 RGB in [0, 1]: the face box, turned so the eyes are level, square, 1.5 × its long side (as MediaPipe's face landmarker graph). Outputs `[1, 1, 1, 1434]` (478 × x, y, z in input pixels), `[1, 1, 1, 1]` face presence logit (sigmoid > 0.5), `[1, 1]` unused. |
| Size | 2,553,590 bytes. SHA-256 `c7d54204ce0448474c7f3fa9af494787c0965cbdd6f20fc72867e43046bd43d5`. |
| Evaluation | From Google's model card (not re-run by us), 1,700 images, 100 per world subregion; mean absolute error as % of inter-ocular distance, tracking mode: perceived male 2.61, female 2.62; Fitzpatrick 1: 2.90, 2: 2.64, 3: 2.68, 4: 2.55, 5: 2.49, 6: 2.77 (within Google's fairness goal). Our check: on MediaPipe's test portrait, our crop gives landmarks 0.9 px (mean) from MediaPipe's expected output. |
| Limits | Faces looking away more than about 80°, less than half visible, or far from the camera; degrades in poor light, noise and motion. Out of scope (per Google): life-critical decisions, identification. |
| Version | `mediapipe-face-mesh-v2-2022-09-15` |
