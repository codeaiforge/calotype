# ADR-0027: Model accelerator choice NPU → GPU → CPU, GPU by default until measured
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
The four on-device models (models/README.md) ran through LiteRT on the GPU (OpenCL) with a CPU
fallback. The reference phone's Dimensity 7025 (MT6855) also has a MediaTek APU with NeuroPilot
(Neuron runtime 5 in `/vendor/lib64`). Running the models there could free the GPU for the merge
(#108, #93), but only if it is faster and gives the same output.

What LiteRT offers, checked on 2026-12-12 (LiteRT docs and Google Maven):
- The `CompiledModel` API takes `Accelerator.NPU`. On MediaTek it compiles `.tflite` models on the
  device (JIT) or runs ahead-of-time compiled ones.
- The MediaTek dispatch and compiler plugin ship as `com.google.ai.edge.litert:litert-npu-runtime-mediatek`
  on Google Maven, versioned with LiteRT (2.4.1). They are Apache-2.0, about 0.5 MB, and do not
  embed the NeuroPilot SDK: at run time they `dlopen` the phone's own `libneuronusdk_adapter.mtk.so`
  (or `libneuron_adapter_mgvi.so`), which the AAR's manifest asks for with `uses-native-library`.
  Nothing proprietary is redistributed.
- LiteRT finds the dispatch by listing the folder given as the `DispatchLibraryDir` environment
  option (the app's native library folder), so native libraries must be extracted on install.
  See "How the NPU registers" below for what the phone check of #108 showed.
- **MT6855 is not on LiteRT's list of supported MediaTek SoCs** (Dimensity 7300 MT6878, 8300 MT6897,
  9000 MT6983, 9200 MT6985, 9300 MT6989, 9400 MT6991, 9500 MT6990;
  https://developers.google.com/edge/litert/next/mediatek). LiteRT's own device check only asks
  whether the SoC maker is MediaTek, so the path can be tried, but whether the phone's NeuroPilot
  exposes the adapter library to apps and compiles these models is only known by running it.
- LiteRT's Kotlin API does not say how many ops an accelerator took: ops it rejects run on the CPU.

### How the NPU registers (LiteRT 2.4.1 source and AARs, checked 2026-12-12)
The first phone check logged `npu_registry.cc:34 NPU accelerator could not be loaded and registered:
kLiteRtStatusErrorNotFound`. What LiteRT 2.4.1 does (same in 2.4.2, the newest on Google Maven; no
version change is needed):
- There is no separate NPU accelerator artifact or library. The NPU accelerator (`NpuAccelerator`,
  `dispatch_accelerator.cc`) is built into `libLiteRt.so`. Every `Environment` creation tries to
  register it, and `LiteRtRegisterNpuAccelerator` returns `kLiteRtStatusErrorNotFound` for exactly
  one reason: the environment has no `DispatchLibraryDir` option. The dispatch library itself is only
  looked for later, when a model is compiled for the NPU (`libLiteRtDispatch*.so` in that folder).
- So the line is logged by every environment made without that option. Ours has two: the plain one
  for the GPU and CPU (always created, always logs it, harmless) and the NPU one (created only when a
  model tries the NPU: the debug bench, or `PREFERRED_ACCELERATOR = NPU`).
- The NPU environment got the option from `BuiltinNpuAcceleratorProvider`, which adds it only when
  `Build.SOC_MANUFACTURER` is exactly "Mediatek" or "MTK" (ignoring case) and otherwise drops it
  without a word. The app now sets `DispatchLibraryDir` and `CompilerPluginLibraryDir` itself
  whenever the dispatch library is in the native library folder, and turns on LiteRT's compile cache
  (app cache folder), so the on-device compile is paid once per model.
- On-device (JIT) compilation passes no SoC model to the MediaTek compiler plugin; the phone's
  NeuroPilot adapter (`libneuronusdk_adapter*.mtk.so` or `libneuron_adapter_mgvi.so`) compiles for its
  own hardware. The plugin's SoC table (mt6853, 6877, 6878, 6879, 6886, 6893, 6895, 6897, 6983, 6985,
  6989, 6991, 6993) is only used for ahead-of-time compiles, and has no mt6855. Nothing in LiteRT
  blocks JIT on MT6855; whether the phone's NeuroPilot accepts these models is only known by running it.
- AI Packs and Play Feature Delivery are optional delivery routes, not requirements: the Maven
  runtime bundled in the APK is enough.

- Models are compiled through one helper (`ModelRuntime`, android/shared/ml) that tries the
  accelerators in the order NPU → GPU → CPU, starting from `PREFERRED_ACCELERATOR`. A model counts as
  running on an accelerator once it compiled there and finished a first run; any failure moves on to
  the next one. Ops the accelerator cannot take run on the CPU, as before with the GPU.
- `PREFERRED_ACCELERATOR` stays **GPU** until the phone measurement in docs/tests/model-accelerators.md
  shows the NPU faster with parity. Then it is the only line to change.
- The accelerator each model ran on goes into the processing record, in the model entry's `purpose`
  ("faces on gpu"), because the record has no field of its own for it. A separate `accelerator`
  field in `ModelUse` / `ModelInfo` needs a change in the Rust core; until then the purpose carries it.
- Debug builds with a marker file run every model on every accelerator once on a real preview and log
  cold and warm latency and parity against the GPU (mask IoU, face box IoU, landmark error,
  blendshape difference). Release builds never do this.
- The app extracts native libraries on install (`useLegacyPackaging`), so the dispatch can be found.
- The NPU environment is created with `DispatchLibraryDir` and `CompilerPluginLibraryDir` set to the
  native library folder whenever the MediaTek dispatch is there, and with the compile cache on; not
  through `BuiltinNpuAcceleratorProvider`, whose SoC-maker check can silently drop the options. If
  LiteRT still does not list the NPU among the environment's accelerators, the NPU is skipped.

## Consequences
### Positive
- Switching to the NPU later is one constant, with a clean fallback on phones without one.
- The record says where the models ran.
- No vendor SDK in the repository; all added code and binaries are Apache-2.0.

### Negative
- Extracted native libraries take about 26 MB more install space on the phone (they are stored
  compressed in the APK, about 12 MB, and unpacked on install).
- The NPU runtime (about 0.5 MB) ships even while the GPU is the default.
- With the GPU default nothing changes at run time; the NPU is only used by the debug benchmark.
- `purpose` now mixes two facts until the core gets its own field.
- Amended 2026-12-16 (#78): the GPU runs the models at FP32, not LiteRT's FP16 default. FP16
  left the person mask a noise floor (never below about 0.07) and faint ghosts of background
  objects; one merged with the head's outline and kept a tree star sharp in Portrait. At FP32 the
  phone's mask matches the desktop CPU's. Develop time on the phone did not change (the models
  run while the frames are aligned).

## Alternatives considered
- NNAPI: deprecated, not used (docs/VERSIONS.md).
- MediaTek's NeuroPilot SDK or the vendor `libneuron_graph_delegate.mtk.so` directly: not
  redistributable / not a public API for apps; LiteRT's dispatch covers the same hardware.
- Play for On-device AI delivery of the NPU runtime: needs Play services, which this no-network app excludes.
- Ahead-of-time compiled models per SoC: LiteRT has no AOT target for MT6855.
- Letting LiteRT pick from NPU, GPU and CPU in one compile: it would split a model across processors
  and the record could not say where it ran.
