# Which accelerator runs the models (#108)

The four on-device models (models/README.md) run through LiteRT on the GPU by default. The
Dimensity 7025 (MT6855) also has a MediaTek NPU. The models move there only if it is faster with
the same output ([ADR-0027](../adr/0027-model-accelerator-npu-gpu-cpu.md)). This page holds the
measurement that decides it.

## Method

Debug build, Redmi Note 14 5G, one photo with a face, back camera:

```
./gradlew :app:installDebug
adb shell run-as com.codeaiforge.calotype touch files/ml-bench
adb shell am force-stop com.codeaiforge.calotype
adb logcat -c
# open the camera, take one photo of a face, then leave the phone alone for about 30 s
adb logcat -d -s CalotypeModelBench CalotypeModels LiteRT tflite
adb shell run-as com.codeaiforge.calotype rm files/ml-bench
```

After the first photo of the process, `ModelBench` takes the same 512 px preview the models saw and,
for each model and each accelerator (NPU, GPU, CPU):
- compiles the model and runs it once on zeros (cold: compile, plus the first real run);
- runs it 20 more times (warm: median and minimum wall time, and LiteRT's own inference time);
- compares the output with the GPU's: mask IoU above 0.5 for the segmenter, mean best box IoU for
  the face detector, mean 2-D landmark distance in pixels of the 256 px crop for Face Mesh, and the
  largest score difference for the blendshapes (fed the GPU's landmarks, so only that model differs).

Reading the LiteRT lines (ADR-0027, "How the NPU registers"):
- `NPU accelerator could not be loaded and registered: kLiteRtStatusErrorNotFound` comes from every
  environment made without a dispatch folder; the plain GPU/CPU environment always logs it. It says
  nothing about the NPU environment.
- When the bench first tries the NPU, `CalotypeModels` logs `NPU environment on <SoC>: accelerators
  [...]`, and LiteRT logs `NPU accelerator registered.` The list must hold NPU.
- Then, per model: `NPU JIT compilation caching enabled`, `Loading shared library: …/libLiteRtDispatch_MediaTek.so`,
  `Loading MediaTek NeuronAdapter .so from: …` and `Neuron api version: …`. A failure after the
  registration (NeuronAdapter not loadable, compile rejected) is the phone's NeuroPilot, not the app.
- No `NPU environment` line but `no NPU dispatch library in the app's native library folder`: the
  APK was built without extracted native libraries.

"unavailable" with LiteRT's error means the accelerator could not compile or run that model. LiteRT
does not report how many ops the NPU took; its log lines (`Replacing N out of M node(s)`) show it.
The warm runs start a few seconds after the photo, while develop may still use the GPU: keep the
phone idle until the last bench line.

## Results

To be measured on the phone.

| Model | Accelerator | Cold (ms) | Warm median (ms) | Parity vs GPU |
|---|---|---|---|---|
| Selfie segmenter 256 | GPU | | | — |
| | NPU | | | mask IoU |
| | CPU | | | mask IoU |
| BlazeFace short range | GPU | | | — |
| | NPU | | | box IoU |
| | CPU | | | box IoU |
| Face Mesh V2 | GPU | | | — |
| | NPU | | | landmark error (px) |
| | CPU | | | landmark error (px) |
| Blendshape V2 | GPU | | | — |
| | NPU | | | max score diff |
| | CPU | | | max score diff |

## Rule

The NPU becomes the default (`PREFERRED_ACCELERATOR` in
android/shared/ml/…/Accelerators.kt) when, for the segmenter and the face detector, its warm median is
lower than the GPU's, mask IoU is at least 0.98 and box IoU at least 0.95, and cold start does not
push the camera-open compile past its budget (docs/performance-budgets.md). Assist's two models follow
the same rule with landmark error under 1 px and score difference under 0.02.
