# Image pipeline (Rust core)

The pipeline lives in the Cargo workspace under `core/`. It runs unchanged in two hosts:
`calotype-cli` on a desktop (DNG files in, JPEG + record out) and the Android app through `calotype-ffi`.
Every image-quality change is made and measured on desktop first ([ADR-0003](../adr/0003-rust-image-core.md)).

For the stage diagram see [overview §5.4](overview.md#54-processing-pipeline-rust).

## Crates

| Crate | Responsibility | Key public items |
|---|---|---|
| `calotype-image` | Image and metadata types shared by every stage | `RawFrame { data: BayerPlane<u16>, cfa: Cfa, black: [f32;4], white: f32, exposure_ns, iso, timestamp_ns, color_matrix, as_shot_neutral }`, `Plane<T>`, `Rgb16Image` |
| `calotype-dng` | Read DNGs on desktop; write them for tests | `read_dng(path) -> RawFrame`, `write_dng(...)` |
| `calotype-align` | Tile-based coarse-to-fine pyramid alignment | `align(reference, frame, &AlignParams) -> TileOffsets` |
| `calotype-merge` | Robust merge with per-tile weights and ghost rejection; super-resolution | `merge(burst, offsets, &MergeParams) -> MergedRaw`, `super_resolve(...)` |
| `calotype-finish` | Everything after the merge | `demosaic`, `apply_wb_ccm`, `tone_map_local(masks)`, `denoise_sharpen(face_mask)`, `lens_correct(profile)` |
| `calotype-gpu` | Compute backends behind one trait | `trait Backend { fn align(..); fn merge(..); ... }`, `WgpuBackend`, `CpuBackend` (Rayon + NEON) |
| `calotype-pipeline` | Orchestration; writes the `ProcessingRecord` | `develop(burst, aux: AuxInputs, settings) -> Developed { image, record }` |
| `calotype-ffi` | UniFFI interface for Android | `develop_from_hardware_buffers(...)`, `capabilities() -> GpuReport`, `version()` |
| `calotype-cli` | Desktop tool | `calotype develop`, `calotype bench`, `calotype compare a.jpg b.jpg --metrics psnr,ssim`, `calotype verify photo.jpg` (credentials, gain map) |

Dependency direction: `calotype-image` ← `calotype-dng`, `calotype-align`, `calotype-merge`, `calotype-finish` ← `calotype-gpu` ← `calotype-pipeline` ← `calotype-cli`, `calotype-ffi`.
No crate depends on a crate to its right.

## Stages

1. **Reference frame selection.** When the phone gives each frame a gyro-predicted blur (#100, [ADR-0030](../adr/0030-gyro-predicted-blur.md)), frames clearly blurred (over 8 px and 3× the burst's median, provisional) are dropped (never below 3 frames) and the reference is chosen among the least blurred; then, or without a gyroscope, the highest gradient energy wins, counting only gradients above the noise model's floor. On the front camera the app scores each frame's face first: among the frames with open eyes (eyes closed below 0.5), the one with the highest gradient energy over the face box wins ([ADR-0049](../adr/0049-reference-by-eyes-and-face.md)). The record lists each frame's predicted blur and sharpness, the dropped frames and the merged ones ([gyro-blur](../tests/gyro-blur.md)). All other frames align to it.
2. **Alignment.** Build a 4-level Gaussian pyramid of each frame's luma (2×2 Bayer quads averaged). At each level search tile offsets around the upsampled estimate from the coarser level; 16 px tiles at the finest level, 32 px above. Sub-pixel refinement fits a parabola to the error surface. With a GPU that passes its alignment self-test, the pyramid and tile search run in wgpu compute, one workgroup per tile reading each sample once ([ADR-0033](../adr/0033-align-on-the-gpu.md)); the CPU code is the reference and the fallback, and the record's `align` step names the backend that ran.
3. **Merge.** For each tile, accumulate aligned frames with weights that fall off with the per-tile difference to the reference relative to the expected noise (shot + read noise). Large differences (motion, occlusion) get weight ≈ 0: this is ghost rejection. Each weight is also multiplied by the frame's per-tile sharpness relative to the reference (noise-corrected gradient energy), so an aligned but blurred tile counts less where there is detail to lose (#101, [sharp-tile-merge](../tests/sharp-tile-merge.md)). The output is a merged Bayer mosaic with the reference's geometry.
4. **Super-resolution: not used.** Measured on the reference phone's binned 12 MP RAW, merging onto a finer grid adds no real detail (#98); zoom is a crop instead (stage 11).
5. **Lens shading, then demosaic.** The camera's own lens shading map (Camera2 never applies it to RAW) lifts the corners of the merged mosaic per Bayer site, bilinear between its points (`lens_shading` step, [ADR-0047](../adr/0047-lens-shading-from-the-camera.md)). Demosaic: bilinear first (reference implementation); better kernels replace it behind the same signature.
6. **White balance + colour matrix.** From DNG `AsShotNeutral` and `ColorMatrix`, or the on-device ML illuminant when present. With a confirmed face, skin is a constraint, never a target: only when the skin's median hue (CIELAB) is outside every skin tone's range (20–95°) does the white balance move, 40 % of the way to the range's edge ([ADR-0050](../adr/0050-skin-colour.md)).
7. **Local tone mapping.** Exposure fusion of synthetic exposures; segmentation masks bias it.
8. **Skin colour, then face-aware denoise + sharpen.** With a confirmed face, skin chroma is lifted towards the preferred C\* ≈ 31 by one factor of at most 1.15, hue and lightness kept (`skin_colour` step, ADR-0050). Never smooths skin texture.
9. **Lens corrections.** Distortion and shading from the lens profile (in-app calibration for the ultra-wide).
10. **Orient.** Lossless rotation to upright.
11. **Crop** (only when the viewfinder was zoomed, `Settings::crop_zoom` > 1). The centre 1/zoom of the upright photo, kept at its own pixel count: never upscaled ([ADR-0025](../adr/0025-zoom-is-a-recorded-crop.md)). The `crop` step records the zoom, the rectangle and the output size; re-develop crops by the recorded zoom. `calotype develop --zoom 2.6` does the same on desktop.
12. **Output.** sRGB 8-bit JPEG (desktop) or the app's HEIC/JPEG encoder, plus the record. When the tone curve rolled highlights off, the JPEG is an Ultra HDR JPEG: the same SDR bytes plus a 1/4-size gain map measured in the encode pass (luminance before the curve over after it, at most 8×), which HDR screens apply and others ignore (`hdr_gain_map` step, [ADR-0034](../adr/0034-ultra-hdr-gain-map.md)).

## ProcessingRecord: the single source of truth for honesty

```rust
pub struct ProcessingRecord {
    pub pipeline_version: String,      // e.g. "0.3.0+git.abc123"
    pub frames_captured: u8,
    pub frames_merged: u8,
    pub exposure_ns: u64, pub iso: u32,
    pub steps: Vec<Step>,              // ordered, each with name, params, duration_ms
    pub ml_models: Vec<ModelUse>,      // name, version, purpose + accelerator ("faces on gpu", ADR-0027)
    pub generative: bool,              // MUST be false; enforced by a test
    pub device: String,                // "Xiaomi 24094RAD4G"
}
```

- Every stage appends one `Step` with its parameters and duration. A stage that is skipped appends nothing; the UI shows only what the record contains.
- `generative` is always `false` ([ADR-0008](../adr/0008-no-generative-content.md)). A unit test in `calotype-pipeline` fails if any code path sets it.
- The C2PA manifest is built from the same record ([ADR-0010](../adr/0010-c2pa-from-processing-record.md)).
- Serialised as JSON (`calotype develop --record out.json`).

## Quality and tests

- **Golden tests.** `testdata/bursts/<scene>/` → `calotype develop` → compared with `golden/<scene>.png`; pass at SSIM ≥ 0.98. `tools/scripts/golden-update.sh` regenerates goldens deliberately; the diff is reviewed like code.
- **Property tests** (proptest): alignment recovers known synthetic shifts within ±0.25 px.
- **Noise test:** merging a synthetic burst lowers noise ≥ 2.5× against a single frame.
- **GPU parity:** `WgpuBackend` output matches `CpuBackend` within a maximum relative error of 1e-3.
- **Benchmarks** (criterion): align + merge 12 × 12 MP; results uploaded as CI artifacts.
- `#![forbid(unsafe_code)]` in every crate except `calotype-gpu` (NEON) and `calotype-ffi` (HardwareBuffer). There, every `unsafe` block carries a `// SAFETY:` comment.
