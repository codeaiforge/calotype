# On-device models

Every model Calotype ships lives here, one folder per model, each with a **model card** (`README.md`):

| Section | Content |
|---|---|
| Purpose | segmentation, white balance (illuminant), or face detection, and which pipeline stage uses it |
| Source and licence | where the weights come from and under what licence; proprietary unless the model's own licence says otherwise (ADR-0009) |
| Format | LiteRT `.tflite`, int8, input/output shapes |
| Size | parameters (≤ ~10 M, ADR-0007) and file size |
| Evaluation | dataset, metric and result, including results per skin tone for face models |
| Limits | known failure cases |
| Version | the string written into `ProcessingRecord.ml_models` |

Rules:
- Inference runs on device through the LiteRT GPU delegate. NNAPI is deprecated and not used.
- No model may generate image content (ADR-0008). Models produce masks, illuminants and boxes only.
- Weights are stored in Git LFS.

No models yet: they arrive with milestone M8.
