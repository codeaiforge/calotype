<!-- SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary -->
# Night Mode Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Night mode that takes handheld (≤ 4 s) and tripod (≤ 16 s) night photos from 12 merged frames, removes hot pixels, and records everything.

**Architecture:** The core exposure rule gains a Night branch chosen by gyroscope motion; the app runs it through the existing after-press manual sequence (with a settle wait and a Stop that keeps delivered frames); a new core step fixes hot pixels found across frames in the merged mosaic; the viewfinder gains a Night mode and a countdown widget.

**Tech Stack:** Rust (calotype-pipeline, calotype-merge, calotype-ffi with UniFFI), Kotlin/Compose (FSD slices), Camera2, Robolectric + Roborazzi.

**Spec:** [docs/superpowers/specs/2026-12-14-night-mode-design.md](../specs/2026-12-14-night-mode-design.md)

## Global Constraints

- Tripod: mean motion over the last 1 s ≤ 0.25 deg/s; frames ≤ 1.33 s (16 s ÷ 12).
- Handheld: frames ≤ 333 ms (4 s ÷ 12); blur budget 6 px, OIS residual 0.4 (existing `blur_px`).
- 12 frames; exposure × ISO kept; no dim test in Night.
- Settle wait: rate ≤ 0.25 deg/s for 0.5 s, at most 2 s; else re-plan as handheld.
- Stop keeps delivered frames if ≥ `MIN_FRAMES`, else nothing; other interruptions save nothing.
- Hot pixels: > 8 × noise σ above the 4 same-colour neighbours' median in every frame; only when frame exposure ≥ 250 ms.
- Timeout = settle (≤ 2 s) + frames × exposure + 1.5 s.
- Photo mode's rule and motion window (0.5 s) unchanged. `generative` stays false.
- Versions only in `core/Cargo.toml` / `android/gradle/libs.versions.toml`; FSD imports only `…api.*`.
- Rust: `cd core && cargo fmt --all && cargo clippy --all-targets -- -D warnings && cargo test --workspace`. Android: `cd android && ./gradlew ktlintCheck detekt konsistTest testDebugUnitTest :app:assembleDebug`.

## Review Focus

1. Motion exactly at 0.25 deg/s, or swinging across it during the settle wait: tripod only when it stays ≤ 0.25 for the whole 0.5 s → Task 1 and Task 5 boundary tests.
2. Bright scene in Night (AE 10 ms, ISO 100): frames limited by the ISO floor, never brighter than the camera → Task 1 test `night_bright_scene_keeps_brightness`.
3. Stop pressed after 2 of 12 frames (below `MIN_FRAMES`) vs after 6: nothing saved vs a 6-frame photo → Task 5 test.
4. A star-like bright point that moves 3 px across frames is not a hot pixel; a fixed one is → Task 3 tests.
5. Lens with a 0.4 s longest exposure in tripod mode: frames capped at 0.4 s, 4.8 s total, still "tripod" → Task 1 test `night_tripod_capped_by_sensor`.

---

### Task 1: Night branch of the exposure rule (core)

**Files:**
- Modify: `core/crates/calotype-pipeline/src/burst_exposure.rs`
- Modify: `core/crates/calotype-cli/src/exposure.rs` (a `--night` flag passes `Mode::Night`)

**Interfaces:**
- Produces: `pub enum Mode { Photo, Night }`; `Scene` gains `pub mode: Mode`; `pub const NIGHT_TRIPOD_DEG_S: f32 = 0.25; pub const NIGHT_TRIPOD_BUDGET_NS: u64 = 16_000_000_000; pub const NIGHT_HANDHELD_BUDGET_NS: u64 = 4_000_000_000;`; `Plan` gains `pub tripod: bool`.

- [ ] **Step 1: Write failing tests** in the module's `tests`:
  - `night_tripod_uses_16_s_budget`: AE 60 ms / ISO 3000, motion 0.05, OIS on, iso_min 50, max 16 s → `AfterPress`, `frames == 12`, `exposure_ns == 1_333_333_333`, `tripod`, rule `"night, tripod: 12 frames in the 16 s budget"`.
  - `night_handheld_capped_at_333_ms`: motion 0.5 → `exposure_ns <= 333_333_333`, `!tripod`.
  - `night_handheld_motion_sets_length`: motion 1.5 → `exposure_ns` within 5 % of 207 ms, rule `"night, handheld: longest frames the motion allows"`.
  - `night_at_threshold_is_tripod`: motion 0.25 → `tripod`; motion 0.2501 → `!tripod`.
  - `night_bright_scene_keeps_brightness`: AE 10 ms / ISO 100, motion 0.05 → `exposure_ns * iso == 10_000_000 * 100` (±1 %), rule ends `"lowest ISO"`.
  - `night_tripod_capped_by_sensor`: max exposure 400 ms → `exposure_ns == 400_000_000`, `tripod`.
  - `night_no_gyroscope_uses_ring`: motion `None` → `Ring`, rule `"night, no gyroscope: the camera's exposure"`.
  - `photo_mode_unchanged`: the existing tests pass with `mode: Mode::Photo` added to every `Scene`.
- [ ] **Step 2:** `cd core && cargo test -p calotype-pipeline burst_exposure` → FAIL (no `Mode`).
- [ ] **Step 3:** Implement: in `plan`, `Mode::Night` skips the dim test; `tripod = motion <= NIGHT_TRIPOD_DEG_S`; per-frame cap = `NIGHT_TRIPOD_BUDGET_NS / 12` or `NIGHT_HANDHELD_BUDGET_NS / 12`; no `MIN_GAIN` fallback to ring in Night; rule strings exactly as in the spec ("night, handheld: …", "night, tripod: …", "night, <regime>: longest frames at the lowest ISO").
- [ ] **Step 4:** `cargo test -p calotype-pipeline` → PASS; `cargo run -p calotype-cli -- exposure --night …` prints the Night plan.
- [ ] **Step 5:** Commit `feat(pipeline): night branch of the exposure rule (#76)`.

### Task 2: Night through the FFI and the record

**Files:**
- Modify: `core/crates/calotype-ffi/src/lib.rs` (`ExposureScene`, `BurstExposurePlan`, `plan_burst_exposure`)
- Modify: `core/crates/calotype-pipeline/src/burst_exposure.rs` (`BurstExposure` gains `tripod: Option<bool>`, `stopped_after: Option<u8>`; `skip_serializing_if = "Option::is_none"`)

**Interfaces:**
- Consumes: Task 1 `Mode`, `Plan.tripod`.
- Produces: `ExposureScene.night: Boolean`, `BurstExposurePlan.tripod: Boolean`, `BurstExposurePlan.stoppedAfter: UByte?` (Kotlin names via UniFFI).

- [ ] **Step 1:** Test `night_plan_crosses_the_ffi` in calotype-ffi: `plan_burst_exposure(ExposureScene { night: true, motion 0.05, … })` → `after_press`, `tripod`, `frames == 12`; and the record JSON of a develop with that plan has `burst_exposure.tripod == true` and no `stopped_after` key.
- [ ] **Step 2:** `cargo test -p calotype-ffi night_plan` → FAIL.
- [ ] **Step 3:** Add the fields; `recorded()` copies them.
- [ ] **Step 4:** `cargo test --workspace` → PASS; `./tools/scripts/build-native.sh` regenerates the Kotlin bindings.
- [ ] **Step 5:** Commit `feat(ffi): night plan and its record fields (#76)`.

### Task 3: Hot pixels (core step `hot_pixels`)

**Files:**
- Create: `core/crates/calotype-merge/src/hot_pixels.rs` (+ `pub mod` in `lib.rs`)
- Modify: `core/crates/calotype-pipeline/src/lib.rs` (step between merge and demosaic)

**Interfaces:**
- Produces: `pub fn find_hot_pixels(burst: &[RawFrame], noise: [f32; 2]) -> Vec<(u32, u32)>` (sensor coordinates, sorted); `pub fn fix_hot_pixels(mosaic: &mut BayerPlane<f32>, cfa: Cfa, sites: &[(u32, u32)])`; `pub const HOT_SIGMA: f32 = 8.0; pub const HOT_MIN_EXPOSURE_NS: u64 = 250_000_000;`.

- [ ] **Step 1: Failing tests** in `hot_pixels.rs`, on 64 × 64 synthetic RGGB frames with flat signal and Gaussian noise from `[s, o]`:
  - `fixed_bright_site_in_every_frame_is_hot`: site (20, 30) at +20 σ in all 12 frames → `[(20, 30)]`.
  - `bright_in_one_frame_only_is_not_hot`: +20 σ in 1 of 12 → `[]`.
  - `moving_point_is_not_hot`: a +20 σ point shifted 1 px per 4 frames (3 px over 12) → `[]` (the star case).
  - `fix_replaces_with_same_colour_median`: after `fix_hot_pixels`, the site equals the median of its 4 same-colour neighbours (2 px away).
  - `edges_are_safe`: a hot site at (0, 0) and (63, 63) is found and fixed without panic.
- [ ] **Step 2:** `cargo test -p calotype-merge hot_pixels` → FAIL.
- [ ] **Step 3:** Implement with the threshold `median + HOT_SIGMA * sqrt(s * median + o)` on normalised samples, in every frame; one pass per frame over the plane (read only).
- [ ] **Step 4: Pipeline step test** `hot_pixels_step_recorded_for_long_frames` in calotype-pipeline: a 3-frame synthetic burst at 500 ms with one hot site → record has step `"hot_pixels"` with `params.count == 1`, `params.sigma == 8.0`, and at 100 ms frames → step present with `params.applied == false`. Implement: run after `merge`, before `demosaic`, only for bursts; `params: { applied, count, sigma, min_exposure_ms }`.
- [ ] **Step 5:** `cargo test --workspace` → PASS; `cargo run -p calotype-cli -- develop` on `testdata/` matches the goldens (short frames: `applied: false`, image unchanged).
- [ ] **Step 6:** Commit `feat(merge): hot pixels found across frames and fixed in the merge (#76)`.

### Task 4: CaptureMode.Night and the gallery filter

**Files:**
- Modify: `android/entities/processing-record/.../api/CaptureMode.kt` (add `Night("night")`)
- Modify: `android/pages/gallery/.../ui/GalleryFilters.kt` (`PhotoKind.Night("Night")` between Raw and Assist; `photoKinds` adds it for `CaptureMode.Night`)
- Test: existing `CaptureModeTest`, gallery filter tests; Roborazzi `gallery-filters.png` re-recorded only if the chip row changes with a Night photo present.

- [ ] **Step 1:** Tests: `CaptureMode.of("""{"capture_mode":"night"}""") == Night`; `photoKinds(Night, false) == setOf(PhotoKind.Night)`; re-develop keeps Night (`Redevelop` test with a night record).
- [ ] **Step 2:** `./gradlew :entities:processing-record:testDebugUnitTest :pages:gallery:testDebugUnitTest` → FAIL.
- [ ] **Step 3:** Add the enum entries; update the KDoc that says "Night joins with night mode".
- [ ] **Step 4:** Same command → PASS.
- [ ] **Step 5:** Commit `feat(gallery): night photos named in the record and filtered (#76)`.

### Task 5: Camera: motion window, settle wait, Stop

**Files:**
- Modify: `android/shared/camera/.../CameraController.kt` (`motionDegPerS(windowNs: Long = MOTION_WINDOW_NS)`, `awaitStill`, `takeManual` returns a handle with `stop()`)
- Modify: `android/shared/camera/.../ManualSequence.kt` (stop: end early, keep delivered frames)
- Test: `ManualSequenceTest`, new `StillnessTest`

**Interfaces:**
- Produces: `fun motionDegPerS(windowNs: Long = MOTION_WINDOW_NS): Float?`; `suspend fun awaitStill(maxDegPerS: Float, holdNs: Long, timeoutNs: Long): Boolean`; `class ManualStop { fun stop() }`; `suspend fun takeManual(exposureNs: Long, iso: Int, count: Int, timeoutMs: Long, stop: ManualStop? = null): TakenFrames`. Pure helper `internal fun stillFor(samples: GyroSamples, maxDegPerS: Float, holdNs: Long, nowNs: Long): Boolean`.

- [ ] **Step 1: Tests:**
  - `StillnessTest.still_when_under_threshold_for_hold`: samples at 0.1 deg/s for 0.6 s → true; a 0.3 deg/s spike 0.2 s ago → false; exactly 0.25 → true.
  - `ManualSequenceTest.stop_keeps_delivered_frames`: fake host delivers 6 of 12 then `stop()` → `TakenFrames.count == 6`.
  - `ManualSequenceTest.stop_below_minimum_keeps_nothing`: 2 delivered then `stop()` → `count == 0`.
  - `ManualSequenceTest.abort_still_keeps_nothing`: session replaced after 6 → `count == 0` (unchanged rule).
- [ ] **Step 2:** `./gradlew :shared:camera:testDebugUnitTest` → FAIL.
- [ ] **Step 3:** Implement: `stop()` aborts captures like an abort but completes the progress as "stopped"; `runManualSequence` returns the delivered images when stopped and count ≥ `MIN_FRAMES` (3, the core's).
- [ ] **Step 4:** Same command → PASS.
- [ ] **Step 5:** Commit `feat(camera): settle wait and a Stop that keeps the frames taken (#76)`.

### Task 6: Night capture flow (features/capture-photo)

**Files:**
- Modify: `android/features/capture-photo/.../lib/ExposurePlan.kt` (`planExposure(camera, afterPressOn, night: Boolean = false)`; Night uses `motionDegPerS(1_000_000_000L)`)
- Create: `android/features/capture-photo/.../api/NightCapture.kt`
- Test: `NightCaptureTest`

**Interfaces:**
- Consumes: Tasks 2 and 5.
- Produces: `sealed interface NightState { Idle(plan: BurstExposurePlan?); Settling; Exposing(elapsedMs: Long, totalMs: Long, frames: Int, plan: BurstExposurePlan); Done; Stopped(kept: Int); Failed(message: String) }`; `class NightCapture { val state: StateFlow<NightState>; fun shoot(): Boolean; fun stop() }`; `@Composable fun rememberNightCapture(camera: CameraController): NightCapture` (uses `CapturePhoto` with `CaptureMode.Night` for develop and saving).

- [ ] **Step 1: Tests** (fake camera): tripod plan → states `Settling` → `Exposing(…, totalMs = 16_000)` → `Done`, record has `capture_mode "night"`; settle times out after 2 s → re-planned handheld (`plan.tripod == false`) and exposes; `stop()` while `Settling` → `Stopped(0)` and no photo; screen leave mid-exposure → `Failed("Night photo stopped")`; timeout passed to `takeManual` == settle + 12 × exposure + 1500 ms; `Stopped(kept)` writes `burst_exposure.stopped_after == kept`.
- [ ] **Step 2:** `./gradlew :features:capture-photo:testDebugUnitTest` → FAIL.
- [ ] **Step 3:** Implement on top of `CapturePhoto`'s after-press path (no second develop path); `Idle(plan)` refreshes every 500 ms from the live motion for the chips.
- [ ] **Step 4:** Same command → PASS.
- [ ] **Step 5:** Commit `feat(capture): night capture with settle wait and stop (#76)`.

### Task 7: Night screen (widget + viewfinder mode)

**Files:**
- Create: `android/widgets/night-countdown/` (slice per FSD template: `api/NightCountdown.kt`, `ui/…`, tests, `screenshots/`)
- Modify: `android/pages/viewfinder/.../api/ViewfinderPage.kt` (mode strip `listOf(PHOTO, NIGHT, ASSIST)`, `NIGHT = "Night"`; Night hidden when `camera.steadiness() == null` at startup i.e. no gyroscope)
- Modify: `android/settings.gradle.kts`, `android/pages/viewfinder/build.gradle.kts`

**Interfaces:**
- Consumes: Task 6 `NightState`.
- Produces: `@Composable fun NightCountdown(state: NightState, onStop: () -> Unit, modifier: Modifier = Modifier)`.

- [ ] **Step 1: Tests:** Roborazzi `night-idle-tripod.png`, `night-exposing.png` (12 s of 16 s), `night-settling.png`; `NightA11yTest`: Stop button labelled "Stop exposure"; start announcement "Night photo, 16 seconds, keep still" once, none per second; with animations off the ring has no animation. Copy (exact): pill "Phone is steady · tripod mode" / "Hold steady · handheld" / "Settling…"; "of 16 s · keep still"; chips "Exposure", "ISO", "Frames"; explanation "Holding the phone by hand? Night takes shorter frames and combines them."
- [ ] **Step 2:** `./gradlew :widgets:night-countdown:testDebugUnitTest :pages:viewfinder:testDebugUnitTest` → FAIL (record screenshots with `recordRoborazziDebug` once the UI exists, then verify).
- [ ] **Step 3:** Implement per Figma node 4:149 with the copy above; total seconds from the plan (`frames × exposure`, rounded to whole s).
- [ ] **Step 4:** `./gradlew ktlintCheck detekt konsistTest testDebugUnitTest verifyRoborazziDebug :app:assembleDebug` → PASS.
- [ ] **Step 5:** Commit `feat(viewfinder): night mode and its countdown (#76)`.

### Task 8: ADR, Figma copy, phone measurements

**Files:**
- Create: `docs/adr/0044-night-mode.md` (from the spec's decisions), `docs/tests/night.md` (method of the spec's "Measuring", results table)
- Modify: `docs/privacy/data-inventory.md` (ProcessingRecord row mentions hot-pixel count and tripod flag), Figma screen 3 copy (16 s, 12 frames, explanation without "black shot")

- [ ] **Step 1:** Write the ADR and test doc; update the inventory row.
- [ ] **Step 2:** On the Redmi (owner present): the four measurements of the spec; fill `docs/tests/night.md`; confirm develop ≤ 4.5 s and native heap ≤ 700 MB for a 16 s tripod burst; gyroscope floor on a tripod ≤ 0.25 deg/s.
- [ ] **Step 3:** Commit `docs(night): ADR-0044 and phone measurements (#76)`; close #76 when the measurements pass.
