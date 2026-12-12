# ADR-0029: One hardware capability layer (`shared/hardware`)
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Issue #113. Slices were starting to probe the phone on their own: Camera2 characteristics in
shared/camera and shared/native, sensors in shared/lib, and the coming work on the NPU (#108), the
HDR display (#110), thermal control and stabilisation would each add more. Apps reach hardware only
through Android and vendor APIs, so a probe is cheap to write and easy to duplicate, and the answers
(which camera has RAW, is there Vulkan, can the display show HDR) then drift between slices. The
reference phone's facts are measured in docs/device-notes/redmi-note-14-5g.md (CamProbe) and in the
dumpsys comments on #108 and #110.

## Decision
- **A new shared slice, `:shared:hardware`**, holds an immutable `Hardware` snapshot (plain data
  classes) and `HardwareProbe.get(context)`, a suspend function that probes once per process on
  `Dispatchers.IO` and caches the result. One probe function per area, no interfaces:
  - cameras: `CameraFacts` (id, facing, hardware level, RAW, MANUAL_SENSOR, YUV reprocessing, logical,
    OIS, 35 mm equivalent) from shared/camera's `cameraFacts(context)`, which reuses the same id
    discovery as `CameraController` (listed, physical and hidden ids 0–9);
  - GPU: Vulkan hardware level and version from `PackageManager`; the core's wgpu backend and adapter
    from the existing `capabilities()` FFI (the GPU self-test, run once; no Rust change);
  - NPU: `npu: String?`, null until shared/ml (#108) knows whether LiteRT can use it; shared/ml fills it
    then. shared/hardware does not probe vendor libraries itself;
  - display: HDR types and desired max luminance (`Display.HdrCapabilities`, `Display.Mode` on API 34+),
    `isHdrSdrRatioAvailable`;
  - sensors: gyroscope presence and fastest rate (1 / `minDelay`);
  - thermal and performance: whether `PowerManager.getThermalHeadroom` answers, whether
    `PerformanceHintManager` reports a preferred rate;
  - memory and CPU: total RAM, memory class, low-RAM flag, core count.
- **Same-layer import.** shared segments may use each other (build-logic `Fsd.kt`; the Konsist
  same-layer rule covers only sliced layers). shared/hardware depends on shared/camera (`api`, since
  `Hardware` exposes `CameraFacts`) and shared/native. Camera2 probing stays in shared/camera, which
  needs it to open cameras; shared/hardware only collects it.
- **What it may do:** read-only queries of Android system services and the core's capability report.
  **What it may not do:** open cameras, register sensor listeners, hold wake locks, change thermal or
  performance settings, or make any network call. It has no business words (FSD rule 4).
- **Debug visibility.** Debug builds log the snapshot at app start (`CalotypeHardware` tag, off the
  main thread) and show Settings › Developer › Hardware (`:pages:hardware`). Release builds do neither;
  "debug" is `FLAG_DEBUGGABLE`.
- **Konsist rule 8**: outside shared/hardware and shared/camera, no file may call the probe APIs
  (`cameraIdList`, `getCameraCharacteristics`, `getDefaultSensor`, HDR capabilities, thermal headroom,
  `PerformanceHintManager`, `getMemoryInfo`, Vulkan features, `availableProcessors`). Code written
  before this ADR is listed in the rule (`probesNotYetMigrated`) and is removed from the list as its
  slice migrates; the list is to be tightened, not grown.

## Consequences
### Positive
- One answer to "can I use X?" per process, logged in debug builds, comparable with the device notes.
- Features stop repeating probes; new hardware paths (#97, #100, #108–#112) have one place to land.
### Negative
- The first `get` runs the core's GPU self-test if nothing has yet; in debug builds that happens at
  start, on a background thread, alongside the camera start. Release builds probe only when asked.
- The snapshot is fixed for the process: thermal *status* and headroom values are not in it (only
  support); live values stay with whoever reads them.
- shared/hardware depends on shared/native, so its unit tests need the native bindings built, like
  every module that uses the core.

## Alternatives considered
- **Probing in each slice:** what we had; answers drift and the konsist rule cannot be written.
- **An interface with a fake implementation for tests:** one implementation only; the mapping
  functions are tested directly with Robolectric shadows instead.
- **Camera facts duplicated in shared/hardware:** would fork the hidden-id discovery; reused instead.
- **A new FFI for the adapter name:** `capabilities()` already returns it.
