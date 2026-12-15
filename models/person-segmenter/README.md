# Model card: person segmenter (MediaPipe multi-class selfie segmentation, 256×256)

| Section | Content |
|---|---|
| Purpose | Masks skin, hair and clothes so tone mapping is skin-aware and noise reduction does not smooth skin texture (`calotype-finish`, M8 #33). Portrait background blur (#78, ADR-0046): person = 1 − background. Masks only (ADR-0008). |
| Source and licence | Google MediaPipe, model card PDF "Model Card Multiclass Segmentation" (May 10, 2023), published with the model at [litert-community/MediaPipe-ImageSegmenter-Selfie-Multiclass](https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Selfie-Multiclass), file from `https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite`. **Apache License, Version 2.0** (stated in Google's model card). Not modified. |
| Format | LiteRT `.tflite`, float32 (vision transformer with a custom decoder). Input `[1, 256, 256, 3]` float32 RGB in [-1, 1]. Output `[1, 256, 256, 6]` class probabilities: 0 background, 1 hair, 2 body skin, 3 face skin, 4 clothes, 5 others (accessories). |
| Size | 4.07 M parameters, 16,371,837 bytes. SHA-256 `c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0`. |
| Evaluation | From Google's model card (not re-run by us), 918 images, 1,902 people, mean IoU at 256×256: 77.2 % overall; per Monk skin tone 1+2: 77.2 %, 3: 77.6 %, 4: 78.8 %, 5: 78.2 %, 6: 79.2 %, 7: 76.0 %, 8: 73.5 %, **9+10: 68.3 %** (31 people, 1.6 % of the set); perceived male 77.1 %, female 77.3 %. |
| Limits | People only (no pets or objects: Portrait blurs nothing without a person). Weakest on the darkest skin tones (above), on backlit subjects, in low light and noise, with fast motion and large occluders; masks are not pixel-exact. Calotype therefore blends by mask probability and falls back to the global behaviour where the mask is uncertain. Out of scope (per Google): surveillance, identity recognition, decisions about people. |
| Version | `mediapipe-selfie-multiclass-256-2023-05-10` |
