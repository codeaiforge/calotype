# Performance budgets

Measured on the first target device, Redmi Note 14 5G. A change that breaks a budget is not done (see CLAUDE.md, Definition of done).

| Metric | Budget (Redmi Note 14 5G) | How it is measured |
|---|---|---|
| Cold start → UI first drawn | ≤ 600 ms | `am start -W` `TotalTime` on `:app:assembleBenchmark`, median of ≥ 5 runs (ADR-0016) |
| Cold start → first live camera frame | ≤ 1.1 s | log `startup: first camera frame drawn` on `:app:assembleBenchmark`, median of ≥ 5 runs (ADR-0016) |
| Shutter → "ready for next shot" | ≤ 150 ms | Trace section `capture.ready` in `features/capture-photo` |
| Develop 12 × 12 MP burst | ≤ 2.0 s (GPU), ≤ 6 s (CPU fallback) | `calotype bench` on device; criterion `align_merge` on desktop for trends |
| Viewfinder overlays cost | ≤ 2 ms per frame | GPU timer queries in `shared/gl` |
| Peak native memory during develop | ≤ 700 MB | `dumpsys meminfo` native heap peak during `develop` |

Desktop criterion results are uploaded as CI artifacts. They track trends; they do not replace on-device numbers.

## Recorded measurements

### Desktop, 2026-12-09 (M3)
`calotype bench` (release, 12 × 4000×3000 synthetic burst, `core/` at the M3 commit).
Machine: Intel Core i9-10900K (20 threads), NVIDIA GeForce GTX 1060 6 GB (Vulkan).

| Backend | Align | Merge | Total |
|---|---|---|---|
| cpu | 829 ms | 963 ms | 1792 ms |
| wgpu/Vulkan (GTX 1060) | 947 ms (CPU) | 576 ms | 1522 ms |

Alignment runs on the CPU in both backends (see `calotype-gpu` docs). Desktop numbers only show trends; the budget applies to the phone.

### Redmi Note 14 5G, 2026-12-09 (M5)
Build: `:app:assembleBenchmark` (R8, not debuggable, debug-signed). Cold start is timed from process
start to the first camera frame drawn (the app logs each step under `CalotypeCamera`; Android's
"Fully drawn" is reported just after). Five runs, medians:

| Step | Since process start |
|---|---|
| GL surface created | 305 ms |
| Camera open requested | 340 ms |
| Camera opened | 440 ms |
| Session configured (preview 1920×1440 + RAW 4000×3000) | 670 ms |
| **First camera frame drawn** | **1,150 ms** (range 1,141–1,247) |
| "Fully drawn" reported by Android | 1,330 ms |

The camera HAL takes ~240 ms to configure and ~470 ms more to deliver the first frame, with or
without the RAW stream (measured both ways). Opening the camera at process start, with a deferred
preview surface, then gave (seven runs):

| Step | Since process start (median) |
|---|---|
| Camera open requested | 161 ms |
| Camera opened | 247 ms |
| GL surface created | 392 ms |
| Session configured | 508 ms |
| **First camera frame drawn** | **1,012 ms** (range 966–1,084): budget ≤ 1.1 s |
| UI first drawn (`TotalTime`) | 571 ms (range 509–617): budget ≤ 600 ms |

ADR-0016 split the original 600 ms budget into these two.

Overlay cost (`setprop log.tag.CalotypeViewfinder DEBUG` turns the measurement on): each sample
times the pass without overlays and with them, back to back on the same texture, so changes in the
GPU's clock cancel out. The method's noise is about ±1 ms.

| Overlays | Cost per frame (12 samples) |
|---|---|
| Grid + Level | 0.5–0.8 ms |
| Peaking alone | mean 0.19 ms, worst 1.60 ms |
| All four | mean −0.12 ms (within noise), worst 1.52 ms |

Within the 2 ms budget. Peaking first cost 1.6–3.4 ms; reading one diagonal neighbour instead of
four neighbours brought it down.

### Redmi Note 14 5G, 2026-12-09 (M6)
Build: `:app:assembleBenchmark`. One photo of a 12-frame RAW burst (4000×3000, RAW16), developed in
the app through `calotype-ffi`. `features/capture-photo` logs every step's time from the
`ProcessingRecord` under `CalotypeCapture`, and samples the native heap while developing.
Merge runs on wgpu/Vulkan (PowerVR B-Series BXM-8-256; self-test max rel. error 1.64e-6).

| Step | First run | After #26 |
|---|---|---|
| normalize (+ half-resolution luma) | 738 ms | 562 ms |
| reference_selection | 43 ms | 49 ms |
| align (CPU) | 6,711 ms | 2,159 ms |
| merge (GPU) | 2,331 ms | 2,610 ms |
| demosaic | 1,769 ms | 100 ms |
| white_balance_ccm | 108 ms | 201 ms |
| tone_global | 357 ms | 139 ms |
| encode | 1,235 ms | 232 ms |
| orient | 422 ms | 321 ms |
| **Develop total** | **15.0 s** | **7.2 s**: budget ≤ 2.0 s (GPU), not met |
| **Peak native heap** | **1.46 GB** | **595 MB**: budget ≤ 700 MB |
| Shutter → ready for next shot | 0.2–0.3 ms | budget ≤ 150 ms |
| Copy frames out of the camera buffers | 300–410 ms | (in the background, after "ready") |

What changed: a fast interior path for bilinear demosaic, a 4096-entry sRGB lookup table for
encoding, a vectorised SSD for tiles inside the frame, the coarse-level median computed once per
level, the pyramid and Bayer helpers split across cores, frames normalised one at a time as merge
consumes them, and each finishing step freeing its input. All checked against the golden images
(SSIM ≥ 0.98) and the alignment property test (1,000 cases). Searching ±1 instead of ±2 at the finer
levels was tried and dropped: the chart golden fell to SSIM 0.93.

Plan for the 2 s budget, largest step first (milestone M6.1):
1. Align on the GPU (the per-tile SSD search is the same shape as the merge kernels): ~2.2 s. #52
2. Upload RAW16 frames to the GPU and normalise there, instead of normalising and repacking each
   frame on the CPU for merge: most of the merge's 2.6 s is that CPU work and the upload. #53
3. Build the half-resolution luma straight from RAW16, without the full-size float frame. #54
4. Demosaic, colour and tone on the GPU while the merged mosaic is already there. #55
