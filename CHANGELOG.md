# Changelog

All notable changes to Calotype are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). Before 1.0, each minor version is one
milestone (M1 → 0.1.0 … M9 → 0.9.0).

## [Unreleased]

## [0.8.0] — 2026-12-10

On-device models and faces (milestone M8): two small vision models run on the phone before each
photo develops, skin and faces guide finishing, and selfies use the same RAW pipeline. Nothing
leaves the phone and nothing is generated.

### Added

- **On-device models** (#31, #32): Google MediaPipe's BlazeFace short-range face detector and
  multi-class selfie segmenter (Apache-2.0, unmodified, with model cards in `models/`), run through
  LiteRT on the GPU (OpenCL) with a CPU fallback: about 0.3 s per photo, compiled once in the
  background when the camera opens. The processing record lists both models by name and version.
- **Skin-aware exposure** (#33): skin left in shadow is lifted by at most one stop, only when a face
  is confirmed by the skin mask and the mask is confident; otherwise exposure stays global. Skin is
  never smoothed.
- **Front camera** (#59, screen 24): a camera switch next to the shutter; the front preview is
  mirrored, the saved photo is not. Offered only when both cameras give RAW.
- **Face test** (#34): `tools/scripts/face-test.py` and docs/tests/face-test.md measure face detail
  and grain against the stock camera on a public-domain portrait.
- Debug builds save each RAW burst as DNGs for desktop tuning (`tools/scripts/pull-bursts.sh`).

### Changed

- **Demosaic**: Malvar-He-Cutler instead of bilinear, and a wider unsharp mask (σ 1.5 px, strength 2,
  with coring so grain is not amplified): +9 % face detail in dim light (#34). Develop stays within
  4.5 s (4.1 s on the Redmi Note 14 5G).
- **White balance**: the camera's as-shot estimate refined by shades-of-grey, skin left out, moving
  at most halfway and 25 % per channel (ADR-0018). FFCC was dropped: it needs a training set, and
  the public ones are for research use only.
- Goldens regenerated for the new finishing.

### Known limits

- The stock camera still looks crisper on indoor faces (more saturation, local contrast and a darker
  exposure); tracked in #60 for M9.
- No sky-aware processing: no sky segmentation model with commercially usable weights and training
  data exists yet (ADR-0018).

## [0.7.0] — 2026-12-10

The pages around the camera (milestone M7): review each photo against a single frame, browse your
photos, read what was done to them, and see what leaves the phone. Only what works today is shown;
controls for later features arrive with them.

### Added

- **Review** (screens 2, 14): compare the merged photo with its single frame by dragging across it;
  a record card and a full record sheet list every processing step from the ProcessingRecord. The
  single-frame image is developed in the background after each photo is saved (#27).
- **Delete with Undo** (screen 19): deleting a photo moves it to the phone's trash; "Undo" brings
  it back for about 6 seconds. Confirmation dialogs are kept for what cannot be undone.
- **Photos** (screen 8): a grid of your photos, newest first, opened from the thumbnail next to the
  shutter (#28).
- **Settings** (screen 9): "Show what was done to each photo", and a way to Privacy & legal; the
  viewfinder's overlay choices are now remembered (#28).
- **Privacy & legal** (screen 16): what leaves the phone (nothing; the app does not even request
  internet access), the open-source licences of the Android and Rust code, and "Delete all app data"
  (screen 20) (#29).
- **First launch and camera access off** (screens 6, 11): why Calotype needs the camera, and a way
  back when access was refused (#30).
- The processing record includes the JPEG encoding, so its step times add up to the whole develop.

### Fixed

- Bold and semibold text drew as regular on the Redmi Note 14 5G: the app now ships one font file
  per weight instead of variable fonts.

### Changed

- The online opt-in (screen 17) moved to M9 with the online description (#57); the location
  explanation (screen 18) waits for location capture (#58).

## [0.6.1] — 2026-12-10

Faster developing (milestone M6.1): a 12 × 12 MP photo develops in 4.2 s on the Redmi Note 14 5G
(was 7.2 s), with peak memory down to 524 MB.

### Fixed

- **The GPU self-test failed on the PowerVR BXM-8-256**, so merge had fallen back to the CPU. The
  phone's Vulkan driver miscompiles a dynamically indexed constant array; the alignment pyramid now
  spells out its blur weights (#52).

### Changed

- **Merge from RAW16** (#53): frames go to the GPU as 16-bit samples, written straight into
  GPU-visible memory on phones whose CPU and GPU share memory, and normalised in the shader. Merge
  takes 1.2–1.3 s (was 2.6 s), the same result as the CPU within 1.6e-6.
- **Alignment** builds the reference pyramid once per burst and the alignment luma straight from
  RAW16: 1.4–1.7 s (was 2.2 s), unchanged results (#52, #54).
- **Finishing**: white balance, colour matrix, tone curve and sRGB encoding run as one pass, and the
  tone statistics and rotation run on all cores; the output is unchanged (#55).
- The develop budget is **4.5 s** on the Redmi (was 2.0 s). The 2.0 s plan assumed alignment on the
  GPU; on this phone's GPU the alignment kernels are about 4× slower than the CPU, so alignment stays
  on the CPU (docs/performance-budgets.md, M6.1).

### Added

- GPU alignment kernels in `calotype-gpu` (pyramid, candidate search, Lucas–Kanade refinement),
  matching the CPU within 3e-6 px and covered by the property test on both backends. The pipeline
  does not use them yet (#52).
- The app logs the GPU report after each develop, so a fall back to the CPU says why.

## [0.6.0] — 2026-12-09

Taking photos (milestone M6): the shutter takes the newest RAW burst, the Rust core merges and
develops it on the phone, and the photo lands in the gallery with its processing record.

### Added

- **Native core on Android** (`calotype-ffi`, `shared/native`): UniFFI bindings for the Rust core;
  RAW16 frames are copied out of the camera's HardwareBuffers once, so the camera gets them back at
  once, then developed to JPEG with the ProcessingRecord (#23).
- `tools/scripts/build-native.sh` builds the core for arm64 and generates the Kotlin bindings; CI
  builds them in a new `native-android` job and the Android job uses them (#24).
- **Capture** (`features/capture-photo`, `widgets/shutter-bar`): the shutter on the viewfinder is
  ready for the next shot in 0.2–0.3 ms (budget 150 ms); copying, developing and saving run in the
  background. Photos go to Pictures/Calotype; the record stays in app-private storage (#25).
- New `orient` step: the photo is turned upright by the sensor angle, losslessly.

### Changed

- Develop on the Redmi Note 14 5G: 12 × 12 MP in 7.2 s (was 15.0 s on the first run) with merge on
  the GPU; peak native heap 595 MB (was 1.46 GB, budget 700 MB). Faster demosaic, encoding and
  alignment, frames normalised one at a time, and finishing steps that free their input (#26).
- The 2.0 s develop budget is not met yet; the plan is milestone M6.1 (#52–#55).

## [0.5.0] — 2026-12-09

The live viewfinder (milestone M5): the main camera streams into a GPU viewfinder with four overlays,
and keeps its newest RAW frames ready for capture.

### Added

- **Camera session** (`shared/camera`): the RAW-capable back camera streams a 1920×1440 preview and
  4000×3000 RAW frames; the newest 12 RAW frames are kept for zero-shutter-lag capture. If the phone
  refuses RAW alongside the preview, the preview still runs (#20).
- **Viewfinder on the GPU** (`shared/gl`): one shader pass draws the preview with a rule-of-thirds
  grid, a level that turns amber within 1°, zebra stripes on near-clipped areas and focus peaking;
  all four together cost at most 1.52 ms per frame on the Redmi (budget 2 ms) (#21).
- **Viewfinder page** (Figma screen 1): live preview with Grid, Level, Zebra and Peaking toggles,
  and a prompt when camera access is off; accessibility test and screenshot (#22).
- The camera opens when the app starts, in parallel with the UI: first live frame at 1,012 ms,
  UI first drawn at 571 ms (medians on the Redmi).
- `benchmark` build type (R8, not debuggable) for measuring budgets on a phone.
- `tools/scripts/install-debug.sh`, and notes on installing debug builds on HyperOS.

### Changed

- The cold-start budget is split in two: UI first drawn ≤ 600 ms, first live camera frame ≤ 1.1 s on
  the Redmi Note 14 5G (ADR-0016). The camera driver alone needs ~830 ms from the open request to its
  first frame, so the original 600 ms to a live viewfinder could not be met.
- The Rust crates and the command-line tool are named `calotype-*` and `calotype`.

## [0.4.0] — 2026-12-09

The Android app's foundations (milestone M4): the build, one module per Feature-Sliced Design
slice with its rules enforced, and the design system from Figma. The app opens to a placeholder;
the viewfinder comes in 0.5.0.

### Added

- **Android build**: Gradle 9.9.3, AGP 9.5.3 with built-in Kotlin, Kotlin 2.5.0, Compose BOM
  2026.12.00; every version in `android/gradle/libs.versions.toml`. Convention plugins in
  `build-logic`; the Gradle daemon runs on JDK 21, which Gradle downloads itself (#13).
- **One module per FSD slice**: 44 modules plus the app. A module that depends on a higher layer or
  on a sibling slice fails the build at configuration (#14).
- **FSD rules checked on source**: `./gradlew konsistTest` checks downward-only imports, no
  imports between sibling slices, imports through `api` packages only, no business words in
  `shared`, no frame buffers outside `shared/gl`, `shared/native` and `shared/camera`, and an
  accessibility test for every page with a screen (#15).
- **Design system** in `shared/ui`: colour, radius and text-style tokens under their Figma
  variable names; Inter and Space Grotesk bundled (SIL OFL 1.1); Back button, Badge, Switch and
  Tool chip, each labelled for TalkBack with a touch target of at least 48 dp (#16).
- **Screenshot tests** with Roborazzi (ADR-0015) and an Android job in CI (#17, #18).
- The UI's single source of truth is the Figma file "Calotype — App UI" (ADR-0014,
  `docs/ui-design.md`).
- Release workflow: pushing a tag checks the version, this changelog and the release notes,
  builds and tests the tagged code, and publishes the release.

### Changed

- compileSdk is 37.1, because the Compose BOM needs it; targetSdk stays 36, so the app's behaviour
  on the phone is unchanged (ADR-0013 #10).
- The Back button is 48 × 48 dp; Figma draws it at 44 (ADR-0013 #13).
- Version 0.4.0 in `core/Cargo.toml` and, new, `android/gradle.properties` (the app's
  versionName and versionCode).

## [0.3.0] — 2026-12-09

The merge on the GPU (milestone M3), with the CPU as the reference it must match.

### Added

- **GPU merge** (`calotype-gpu`): one `Backend` trait with a CPU implementation and a wgpu one (Vulkan,
  then GLES). The GPU is used only after a start-up self-test matches the CPU within a relative
  error of 1e-3; measured 3.75e-7 on a GTX 1060 and 6.09e-7 on Intel UHD 630 and lavapipe (#11).
- `develop()` takes a backend choice (auto, cpu, gpu) and records which backend ran (#11).
- **`calotype bench`**: align + merge timing per backend; 12 × 12 MP on an i9-10900K took 1792 ms on the
  CPU and 1522 ms with the merge on a GTX 1060. Criterion benches for CI trends (#12).

## [0.2.0] — 2026-12-09

Multi-frame merge (milestone M2): a burst of RAW frames becomes one cleaner photo.

### Added

- **Alignment** (`calotype-align`): tile pyramid on half-resolution luma with Lucas–Kanade sub-pixel
  refinement; known synthetic shifts are recovered within ±0.25 px (#8).
- **Merge** (`calotype-merge`): frames averaged with weights from the noise model, so moving objects
  leave no ghost; 8 frames lower the noise 3.79× (#9).
- The sharpest frame is chosen as the reference; the processing record lists reference
  selection, alignment and merge (#9).
- Noise comes from the DNG `NoiseProfile`, or an estimate when it is missing (#9).
- **`calotype compare`** with PSNR and SSIM, and golden tests on two synthetic scenes (#10).

## [0.1.0] — 2026-12-09

The first working pipeline (milestone M1): one DNG in, one JPEG and its processing record out.

### Added

- **`calotype develop`**: reads a DNG from Android's `DngCreator`, demosaics it, applies white balance
  and the colour matrix, tones it and writes a JPEG or PNG (#7).
- **Processing record**: every stage appends a step with its parameters and duration;
  `generative` is always false and a test enforces it (ADR-0008) (#7).
- DNG reader and writer for uncompressed 16-bit CFA data (#6).
- Repository skeleton: documentation, ADRs 0001–0013, CI for the Rust workspace and licence
  headers, CamProbe device tests (#1–#5).
