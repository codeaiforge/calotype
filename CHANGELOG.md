# Changelog

All notable changes to Calotype are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). Before 1.0, each minor version is one
milestone (M1 → 0.1.0 … M10 → 0.10.0).

## [Unreleased]

### Added

- **Selfies expose for the face** (#126, ADR-0051): with no tap, the front camera meters the face
  it detects, 4/3 stop below grey, so a backlit face is not left dark and dark skin is not pushed
  bright. The photo record shows when this happened.
- **Portrait** (#78, ADR-0046): a mode that blurs the background around people, with a Blur slider
  (f/1.4 to f/8, default f/2.8). The blur is added by the app and listed in the photo record; the
  person is not changed. Photos get a Portrait filter in the gallery.

## [0.11.0] — 2026-12-15

The viewfinder (milestone M11): focus and exposure by touch, zoom, a self-timer, photo options, a
steadiness ring and the volume keys as shutter; longer frames when the hand is steady, a Night
mode, Ultra HDR photos, and dim indoor photos and selfies that look natural.

### Added

- **Focus and exposure** (#70): tap to focus, hold for an AE/AF lock, slide beside the box for
  brighter or darker; TalkBack gets the same as actions.
- **Zoom** (#71): pinch or drag the ruler; past 1× the photo is an honest crop of the merge, and
  the record says so.
- **Self-timer and photo options** (#72, #73): 3 s or 10 s, cancelled by the shutter; aspect
  ratio cropped in develop; the resolution shown is the one you get.
- **Steadiness ring and volume-key shutter** (#102): the amber ring around the shutter fills while
  the phone is steady; either volume key takes the photo.
- **Longer frames when steady** (#97, ADR-0035): in dim light, a steady hand gets up to 167 ms
  frames taken after the press, for less noise; a moving one keeps the frames from before it.
- **Night mode** (#76): on a tripod or a steady surface, a longer burst after a short settle,
  with a countdown and a Stop that keeps the frames taken. Phone measurements are still under way.
- **Ultra HDR** (#110): bright highlights keep their glow on HDR screens; other screens show the
  same photo as before.
- **Processing card and next shot** (#74, #93): the photo develops on screen while the next one
  can already be taken when memory allows.
- **Heat and storage alerts, camera in use, no RAW** (#84, #81, #82): plain messages instead of a
  frozen camera.
- **How Calotype works**, from Settings; a new launcher icon.

### Changed

- **Sharper merges** (#100, #101): each frame's blur is predicted from the gyroscope, the least
  blurred is the reference, and sharp tiles count for more than soft ones.
- **Faster develop** (#108, #109, #111, #112): the models run on the fastest accelerator, the
  develop asks the phone for performance and watches its heat, and align runs beside the merge.
- **Dim indoor photos and selfies** (#122, ADR-0045): white balance is the camera's own, so
  lamp-lit rooms are no longer yellow-green; local contrast is halved in dim scenes, so faces are
  not carved; colour noise (purple and green blotches in skin) is cleaned in dim scenes, colour only;
  frames that shook far more than the steadiest one are left out, so a shaky hand no longer smears
  the face; dead sensor sites and sharpening no longer leave black specks in dim shadows.

- **Even corners** (#125, ADR-0047): the camera's lens shading map is applied to every photo,
  so corners are no longer darker or tinted. This matters most for selfies on the wide front
  lens. Kept DNGs keep the map.

- **Skin texture in selfies** (#128, ADR-0048): on a face's skin, sharpening leaves faint
  texture (pores, fine lines) alone and keeps lashes, brows and glasses as sharp as before.

- **Open eyes in selfies** (#129, ADR-0049): the frame the others are merged onto is one with
  open eyes and the sharpest face, not the sharpest background.

- **Natural skin colour** (#127, ADR-0050): skin in selfies is a little more colourful, its hue
  and lightness unchanged, by the same rule for every skin tone. White balance that would turn
  skin green or blue is pulled part way back.

### Fixed

- **Steadiness arc** (#102): the amber arc around the shutter now shows; it was drawn under the
  grey ring and blinked out between frames.
- **A dark, noisy photo from a stray frame** (#102): a frame taken with other settings than the
  rest of the burst is left out instead of becoming the reference.

## [0.10.0] — 2026-12-12

Your library (milestone M10): a full-screen viewer, selecting several photos, a Recently deleted
page, control over kept RAW frames, share options, editing in another app, and an optional place
in each photo.

### Added

- **Viewer** (#62, screen 25): swipe between photos, pinch or double-tap to 100 % (one photo
  pixel per screen pixel), with the record line and Before and after.
- **Select several photos** (#63, screen 26): long-press to select, then share, delete or free
  their RAW frames.
- **Recently deleted** (#64, screen 27): photos in the system trash with the days left. Restore
  with no confirmation; Delete for good asks once and also removes the kept frames.
- **Filters** (#68): All, RAW (frames still kept) and Assist. The record now says how a photo
  was taken (`capture_mode`). Night waits for night mode (M12).
- **Storage** (#65, screen 28): space used, keep period (1, 7 or 30 days, or until deleted), the
  largest bursts, and Free all. Replaces the fixed 7 days (ADR-0011).
- **Share options** (#66, screen 29): JPEG or HEIC, include the RAW frame as DNG, attach the photo
  record (Content Credentials). The copy is made in the app's cache; the original is only read.
- **Edit in another app** (#67, screen 39): hands the photo to an editor that saves its own
  copy, so the original and its record stay.
- **Location in photos** (#58, screen 18): off by default. When on, a fix at most 2 minutes old
  goes into the JPEG's EXIF only, never into the record, logs or app files. Shared copies leave
  the place out by default (ADR-0023).
- **Focus position in the record**: tells a photo that is out of focus from one that processing
  softened.
- **Optical stabilisation** (#99) is on for every burst frame where the lens offers it, and the
  record counts the frames that had it. Its gain is still being measured.

### Changed

- Viewfinder: the same 16 dp gap above and below the live view.
- CI: benchmarks run in their own workflow, so the CI result arrives in about 5 minutes.

### Known limits

- The app cannot read the place back from its own photos: Android grants that permission only
  with access to the whole photo library, which Calotype does not ask for. A re-developed version
  has no place, and shared copies never carry one (ADR-0023).
- Place names (for example a city) are not shown, because they would need a network lookup.
- Develop under sustained shooting can exceed the 4.5 s budget (#93, M11).

## [0.9.0] — 2026-12-12

Re-develop, the ultra-wide lens, Content Credentials and Assist (milestone M9): photos keep their
RAW frames so they can be developed again with a newer pipeline, every photo is signed with a key
held by the phone, and Assist describes the scene on the phone for people who cannot see it.

### Added

- **Re-develop** (#35, screens 12, 21, 23): each photo's burst is kept for 7 days as compressed DNGs
  (about 3× smaller, bit-exact) and can be developed again with a newer pipeline, replacing the
  photo or keeping both, with Undo.
- **Ultra-wide lens** (#61): a lens switcher offers the 0.6× ultra-wide with RAW capture through the
  same pipeline (8 MP in 3.7 s).
- **Lens calibration** (#36, screens 13, 22): calibrate the ultra-wide's distortion against a
  checkerboard shown on a flat screen or printed; a fit that does not halve the bend is refused
  (ADR-0019).
- **Content Credentials** (#37): every photo carries a C2PA manifest built from its processing
  record, signed by an Android Keystore key (StrongBox when present). Verified with c2patool
  (ADR-0010).
- **Assist** (#38, screens 5, 15, 25–44): on-device scene description (faces, framing, light,
  colour, sharpness, expressions) marked sure or not sure, with spoken and vibrated guidance and
  optional auto-shoot. Face Mesh V2 and Blendshape V2 (Apache-2.0). On the phone only (ADR-0020,
  ADR-0022).
- **Instant preview** (#95, screen 7): a preview fills the thumbnail within 0.5 s of the shutter
  (median 404 ms) while the photo develops, with a progress ring.

### Changed

- **Finishing for indoor faces** (#60): dim-scene exposure target, a local contrast step and
  vibrance; local tone mapping by exposure fusion on a 1/8-size gain map (ADR-0021). Against the
  stock camera on the same scene: clipped 0.8 % (stock 0.7 %), crushed shadows 0.6 % (stock 3.6 %).
- **Fewer frames in good light** (#96): the pipeline predicts shadow noise and merges 3–12 frames.
  In daylight it merged 3, cutting align and merge by 64 % (docs/tests/frame-count.md).
- **Faster JPEG**: the platform encoder (libjpeg-turbo) instead of the Rust one, and the models run
  while frames are aligned (#93, in progress).

### Fixed

- Clipped highlights render neutral instead of pink (#94).

### Known limits

- Develop takes about 3.7 s in daylight and up to ~5 s under sustained shooting. The 4.5 s budget
  under sustained shooting is tracked in #93 (M11).
- Optical stabilisation is not in this release. It ships in 0.10.0, and its benefit is still being
  measured (#99).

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
