# On-device models

Every model Calotype ships lives here, one folder per model, each with a **model card** (`README.md`):

| Section | Content |
|---|---|
| Purpose | segmentation, white balance (illuminant), face detection or Assist's face expressions, and which stage or feature uses it |
| Source and licence | where the weights come from and under what licence; proprietary unless the model's own licence says otherwise (ADR-0009) |
| Format | LiteRT `.tflite` as published (≤ float32), input/output shapes |
| Size | parameters (≤ ~10 M, ADR-0007) and file size |
| Evaluation | dataset, metric and result, including results per skin tone for face models |
| Limits | known failure cases |
| Version | the string written into `ProcessingRecord.ml_models` |

Rules:
- Inference runs on device through LiteRT: on the GPU by default, with an NPU → GPU → CPU fallback
  ([ADR-0027](../docs/adr/0027-model-accelerator-npu-gpu-cpu.md)); the record's `purpose` names where
  each model ran ("faces on gpu"). NNAPI is deprecated and not used.
- No model may generate image content (ADR-0008). Models produce masks, illuminants, boxes, points and scores only.
- Weights are stored in Git LFS.

| Model | Folder | Licence | Used for |
|---|---|---|---|
| MediaPipe BlazeFace (short range) | [face-detector](face-detector/README.md) | Apache-2.0 | faces: gentle denoise and sharpening |
| MediaPipe multi-class selfie segmentation | [person-segmenter](person-segmenter/README.md) | Apache-2.0 | skin, hair, clothes: skin-aware tone and denoise; Portrait background blur |
| MediaPipe Face Mesh V2 | [face-landmarks](face-landmarks/README.md) | Apache-2.0 | Assist: points on faces, for expressions |
| MediaPipe Blendshape V2 | [face-expressions](face-expressions/README.md) | Apache-2.0 | Assist: smiling, eyes closed |

No sky or white-balance model ships: none has weights and training data licensed for commercial use
([ADR-0018](../docs/adr/0018-on-device-models-m8.md)). Weights are kept as published (float16 / float32),
not int8.
