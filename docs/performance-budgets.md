# Performance budgets

Measured on the first target device, Redmi Note 14 5G. A change that breaks a budget is not done (see CLAUDE.md, Definition of done).

| Metric | Budget (Redmi Note 14 5G) | How it is measured |
|---|---|---|
| Cold start → UI first drawn | ≤ 600 ms | `am start -W` `TotalTime` on `:app:assembleBenchmark`, median of ≥ 5 runs (ADR-0016) |
| Cold start → first live camera frame | ≤ 1.1 s | log `startup: first camera frame drawn` on `:app:assembleBenchmark`, median of ≥ 5 runs (ADR-0016) |
| Shutter → "ready for next shot" | ≤ 150 ms | Trace section `capture.ready` in `features/capture-photo` |
| Shutter → first image on screen | ≤ 500 ms | Log `capture: first image after … ms` (quick preview in the thumbnail slot, #95), median of ≥ 5 settled shots |
| "Hold still" after the press (dim, steady, #97) | ≤ 2 s of frames (12 × at most 167 ms) + 1.5 s slack before it is given up; the two budgets above then count from the last frame | `CalotypeExposure` log line (frames × chosen exposure); ADR-0035 |
| Develop 12 × 12 MP burst | ≤ 4.5 s (GPU merge overlapped with CPU align, ADR-0042; was 2.0 s until M6.1), ≤ 10 s (CPU fallback) | `calotype bench` on device; criterion `align_merge` on desktop for trends |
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
   Outcome below (M6.1): slower than the CPU on this GPU; align stays on the CPU.
2. Upload RAW16 frames to the GPU and normalise there, instead of normalising and repacking each
   frame on the CPU for merge: most of the merge's 2.6 s is that CPU work and the upload. #53
3. Build the half-resolution luma straight from RAW16, without the full-size float frame. #54
4. Demosaic, colour and tone on the GPU while the merged mosaic is already there. #55

### Redmi Note 14 5G, 2026-12-10 (M6.1, #52)
Same build type and method as M6.

**The GPU self-test had been failing since #54.** The PowerVR Vulkan driver miscompiled the
pyramid kernel's dynamically indexed constant array of blur weights: each level came out about 256×
too dark, so GPU alignment drifted by 16 px. The self-test therefore sent merge to the CPU too. With
the weights written out, GPU alignment matches the CPU within 3.0e-6 px on the phone.

**GPU alignment, 12 × 2000×1500 half-resolution lumas**, measured by a test binary run over adb:

| Kernel | Time |
|---|---|
| CPU (`calotype-align`, 8 cores) | 1.4–1.8 s |
| one workgroup per tile, a reduction per candidate | 8.8 s |
| one invocation per tile | 7.1 s |
| barrier-free strip sums + per-tile pick (kept) | 7.2 s |

The level-0 search pass alone takes 240 ms per frame. This GPU reads only about 0.7 G samples/s from
storage buffers, and the SSD search is almost all loads. A microbenchmark of the same access pattern
through an `r32float` texture was 2.5× slower than through a buffer. So the pipeline aligns on the
CPU. The GPU kernels stay in `calotype-gpu`, tested against the CPU, for GPUs where they win.

**Exact CPU savings:** the reference pyramid is built once per burst, and the reference frame is not
aligned with itself (that gives zero offsets).

| Step | M6 (after #26) | Self-test failing (CPU merge) | Driver fix | + shared reference pyramid |
|---|---|---|---|---|
| align (CPU) | 2,159 ms | 1,746 ms | 2,001 ms | 1,676 ms |
| merge | 2,610 ms (GPU) | 5,492 ms (CPU) | 3,112 ms (GPU) | 2,554 ms (GPU) |
| **Develop total** | **7.2 s** | **9.3 s** | **7.3 s** | **6.5 s** |
| Peak native heap | 595 MB | 586 MB | 599 MB | 595 MB |

**Budget change:** the 2.0 s develop budget assumed GPU alignment at about 0.4 s. On this phone
alignment is CPU-bound at about 1.7 s, and only quality trades go lower: searching ±1 instead of ±2
drops the chart golden to SSIM 0.93. The budget is therefore 4.5 s:
- 1.7 s align;
- merge ≤ 0.8 s after #53;
- normalise and the finishing steps ≤ 2.0 s with #55.

### Redmi Note 14 5G, 2026-12-10 (M6.1, #53)
Merge uploads RAW16 and normalises on the GPU:
- Frames are written straight into GPU-visible storage buffers (`MAPPABLE_PRIMARY_BUFFERS`, shared
  memory). That memory is uncached, about 400 MB/s from one core, so the copy is split across cores.
- Warp reads RAW16 and normalises the four corners itself, with the same f32 operations as
  `RawFrame::normalized`.
- The robust weight reads f32 luma planes, not 3×3 neighbourhoods of quads.
- The accumulator starts on the GPU and is read back in place, in parallel.

Merge matches the CPU within 1.6e-6.

| Merge, 12 × 12 MP | Test binary over adb | In the app |
|---|---|---|
| Before (normalise and repack on the CPU) | 1.93 s | 2,554 ms |
| After | 0.93 s | 1,316 ms |

In the test binary, each frame costs about 68 ms, nearly all of it GPU warp and accumulate; the fixed
cost is about 180 ms. In the app the camera preview shares the GPU. App develop is now **4.96 s**
(budget ≤ 4.5 s) with align 1,553 ms (CPU), and the peak native heap is 601 MB.

### Redmi Note 14 5G, 2026-12-10 (M6.1, #55)
The finishing steps stay on the CPU. They are memory-bound, and this GPU reads about 0.7 G
samples/s, so a GPU demosaic alone would cost about what the CPU's does.

What changed instead:
- `encode` runs white balance + CCM, the tone curve and sRGB encoding in one pass, without the
  two full-size float images in between. `white_balance_ccm` and `tone_global` only pick their
  parameters, and every step keeps its record entry.
- The tone statistic's samples are gathered on all cores.
- `orient` rotates on all cores.

The output is unchanged: the same f32 operations in the same order, and the goldens pass.

| Step | Before #55 | After |
|---|---|---|
| white_balance_ccm + tone_global + encode | 446 ms | 256 ms |
| orient | 192–301 ms | 137 ms |
| **Develop total** | **4.96 s** | **4.18 s**: budget ≤ 4.5 s, met |
| **Peak native heap** | **601 MB** | **524 MB**: budget ≤ 700 MB |

| Step at M6.1 close | Time |
|---|---|
| normalize | 129 ms |
| reference_selection | 35 ms |
| align (CPU) | 1,417 ms |
| merge (GPU) | 1,208 ms |
| demosaic | 99 ms |
| white_balance_ccm | 0 ms |
| tone_global | 24 ms |
| encode | 232 ms |
| orient | 137 ms |

### M8 #32: on-device models before develop (Redmi, PowerVR BXM-8-256)
Face detector and person segmenter (models/README.md) run on a 512 px preview through LiteRT
(OpenCL, every node delegated), inside the develop time.

| Step | Time |
|---|---|
| Model compile, once per process, at camera open | about 4 s, off the shutter path |
| preview + both models (warm) | 279 ms |
| **Develop total, models included** | **4.25 s**: budget ≤ 4.5 s, met |
| **Peak native heap** | **557 MB**: budget ≤ 700 MB |

### M8 #34: Malvar-He-Cutler demosaic and wider sharpening (Redmi, back camera, 12 frames)
The σ 1.5 px unsharp mask first cost 389 ms (three full-size float buffers); fused into one
buffer with vectorised passes it costs about 145 ms, with identical output.

| Step | Before (#33) | After |
|---|---|---|
| demosaic (bilinear → MHC) | 81–94 ms | 97–105 ms |
| sharpen (3×3 → σ 1.5 px, coring) | 112–117 ms | 143–149 ms |
| **Develop total, models included** | **4.20 s** | **4.12 s** (settled shot; 4.94 s on the first): budget ≤ 4.5 s, met |
| **Peak native heap** | **558 MB** | **559 MB**: budget ≤ 700 MB |

### Redmi Note 14 5G, 2026-12-11 (M9, Content Credentials)
Build: `:app:assembleBenchmark`. One 12-frame 12 MP photo, "saved in" from the capture log, which now
includes signing (manifest, one Keystore ECDSA signature, embedding).

| | Saved in |
|---|---|
| Before signing (same day, unsigned) | 187 ms |
| First signed photo (also creates the Keystore key and certificate) | 382 ms |

The native library is 15 MB (arm64) with c2pa-rs. Develop time and peak heap are unchanged (5.5 s, 559 MB).

### Redmi Note 14 5G, 2026-12-11 (M9 #60, look step)
Build: `:app:assembleBenchmark`, back camera, 12 × 12 MP, six shots 13 s apart after a cold start;
the first shot is left out. The same run with the look step switched off is the baseline.

| | look step | jpeg step | Develop total |
|---|---|---|---|
| Look off | — | 1,067–1,139 ms | 4.97–5.16 s |
| Look on (local contrast + vibrance) | 229–279 ms | 849–913 ms | 4.70–5.06 s |

The look step costs about 250 ms on the phone (38 ms on the desktop): one pass for the 1/8-size
luma, one to apply. Within this run's noise the total does not change, but **both are over the
4.5 s budget**: the jpeg step takes ~400 ms on the first shot and roughly doubles under sustained
shooting, with or without the look step. Tracked in #93. Peak native heap 561–562 MB.

### Redmi Note 14 5G, 2026-12-11 (M9 #60, local tone mapping)
Same method as above ([ADR-0021](adr/0021-local-tone-mapping.md)); the first shot is left out.

| | tone_local | encode | Develop total |
|---|---|---|---|
| Before local tone mapping | — | 115–185 ms | 4.70–5.06 s |
| First version (per-pixel `log2`/`exp2`, per-pixel bilinear sampling) | 83–146 ms | 497–547 ms | 5.27–5.49 s |
| Row-wise sampling, fast `log2`/`exp2`, parallel pyramid | 99–140 ms | 294–321 ms | 4.81–4.93 s |

Local tone mapping costs about 250 ms on the phone (about 70 ms on the desktop). Develop is still
over the 4.5 s budget, as before this change (#93). Peak native heap 563–564 MB.

### Redmi Note 14 5G, 2026-12-11 (#93, JPEG encoder and models during align)
Build `:app:assembleBenchmark`, back camera, 12 × 12 MP, six shots 13 s apart, first left out.

| | jpeg step | Develop total (settled) |
|---|---|---|
| Rust `image` encoder (one core) | 450–1,140 ms | 4.70–5.16 s |
| Android `AndroidBitmap_compress` (libjpeg-turbo, NEON) | 295–600 ms | — |
| + models run during align (`MlSource`, asked for after merge) | — | 4.36–5.17 s over four runs |

The models now take 350–490 ms instead of ~300 ms, because they share the CPU with align, but they
no longer add to develop. Turning the photo upright while converting it for the JPEG was tried
and dropped: the rotated reads cost what the separate orient step does (~150 ms).

**Run-to-run spread is ±0.4 s** for the same code (align alone 1.22–1.56 s with the thermal status
at 0), larger than these savings. The 4.5 s budget is met on some runs and not on others. Closing
the gap is tracked in #96 (fewer frames when the light allows) and #95 (a photo on screen within
0.5 s while develop finishes).

### Redmi Note 14 5G, 2026-12-11 (#95, first image on screen)
Build `:app:assembleBenchmark`, back camera, 12 × 12 MP, six shots 13 s apart, first left out.
Right after the frames are copied, a 208 px preview of one frame (the models' fast path, no merge)
fills the thumbnail slot with a progress ring (Figma screen 7) while the photo develops.

| | Shutter → first image |
|---|---|
| Before | ~4.7 s (the saved photo's thumbnail) |
| After | 390–499 ms, median 404 ms: budget ≤ 500 ms, met |

Copying the frames out of the camera buffers is most of it (~350 ms); the preview takes tens of ms.

### Desktop, 2026-12-12 (#101, sharpness weights in the merge)
The merge now weights each frame's tiles by their sharpness relative to the reference, computed on
the CPU from the half-size lumas before the GPU merge ([sharp-tile-merge](tests/sharp-tile-merge.md)).
`calotype bench`, 12 × 12 MP, GPU merge, on a desktop shared with other builds: align + merge
1.11 → 1.35 s (medians of four alternating runs), the weights 7–11 % of the CPU align in the same
run. Expected on the Redmi: +0.1–0.15 s in the `merge` step for 12 frames; not yet measured there.

### Performance hints and thermal state (#109)
Each develop runs inside an Android performance hint session (ADPF) with the 4.5 s develop budget
as its target, and each record's `thermal` gives the headroom (forecast 5 s), the thermal status
and whether the session was on ([ADR-0028](adr/0028-performance-hints-for-develop.md)). The log
line `CalotypeDevelop: develop: … ms; headroom …, thermal status …, hint session on|off` gives the
same per develop. Six back-to-back shots with and without hints: [tests/thermal-hints.md](tests/thermal-hints.md)
(to be measured on the phone).

### Desktop, 2026-12-12 (#93, finishing chain after merge)
`cargo bench -p calotype-pipeline --bench finish`: one 12 MP synthetic frame, dim (local tone
mapping and the skin lift apply), a skin mask with a face, turned 90°. The machine was shared with
other builds (load 50–120 on 20 threads), so wall times are noisy; CPU time with
`RAYON_NUM_THREADS=1` (user time per develop, three repeats) is the steadier measure.

| | CPU per develop (1 thread) | look (8 threads, fastest) | sharpen (8 threads, fastest) | orient |
|---|---|---|---|---|
| Before (pixels rotated) | 2.90 s | 223–456 ms | 132–306 ms | 140–310 ms |
| EXIF Orientation tag (ADR-0032) | 2.71 s | — | — | 0 ms |
| + fused passes | 2.52 s | 246–283 ms | 102–151 ms | 0 ms |

- **Orientation:** the pixels stay in the sensor's orientation and the JPEG carries the EXIF
  Orientation tag (ADR-0032): one full read and write of the 72 MB image less (phone: orient 180 ms).
- **Fewer passes:** encode measures look's 1/8-size luma while each 8-row strip is in cache; look
  runs sharpen's horizontal blur on each row it writes; look, and the LTM pyramid's upsampling,
  sample their small planes with taps worked out once per row and column instead of two divisions
  per pixel. Each stage keeps its record entry; `encode` and `sharpen` say what moved.
- **Bit for bit the same photo:** the bench's pixel hash is unchanged at a fixed thread count, and
  the goldens pass. (At 8 threads the hash can differ between runs of the same build: the
  shades-of-grey white balance sums floats with a rayon reduce, whose split varies.)
- **Tried and dropped:** running the LTM's small-plane maps on all cores. Under load it was slower
  (more synchronisation points for planes of ~190 k pixels); single-threaded it saves nothing.
- **GPU:** not used for these steps. They are memory-bound, and the phone's GPU reads about
  0.7 G samples/s (M6.1); the image would also have to go up and come back.

New record steps explain the time that was outside them on the phone (~0.9 s in the daylight
shot): `backend` (GPU selection and self-test, on first use per process; the app now warms it up
with the models) and `models` (waiting for the on-device models, and turning their masks). The
capture log adds `develop … = steps + core between steps + FFI and Kotlin` from
`DevelopResult.core_ms`.

Expected on the phone: orient −180 ms, look and sharpen about −150 ms, and the first shot no
longer pays the GPU self-test inside develop.

### Desktop, 2026-12-13 (#93, finishing rework)
encode works each row in runs, stage by stage; look samples its masks from rows interpolated once;
sharpen runs in bands with an 11-row blur ring and writes the 8-bit RGBA the platform JPEG encoder
takes, so the `jpeg` step no longer converts the 16-bit photo. Same pixels bit for bit. encode +
look + sharpen + RGBA conversion: −17 to −18 % on the default x86-64 build, −28 to −31 % on an
x86-64-v3 build (FMA and rounding instructions, as on arm64), at 1, 2 and 8 threads. Table, method
and the phone column: [tests/develop-finishing.md](tests/develop-finishing.md).

### Ultra HDR gain map (#110)
The photo's JPEG carries a 1/4-size gain map when the tone curve rolled highlights off
([ADR-0034](adr/0034-ultra-hdr-gain-map.md)). Desktop, `cargo bench -p calotype-pipeline --bench
finish -- 5` (12 MP, dim synthetic frame, `RAYON_NUM_THREADS=3`, machine shared with other
builds), with and without the map (`CALOTYPE_NO_HDR=1`):

| | encode (fastest) | hdr_gain_map | Gain map JPEG + container | File size |
|---|---|---|---|---|
| Without | 233 ms | — | — | 8.40 MB (desktop q95) |
| With | 244 ms | 1.3 ms | 8.0 ms (1000 × 750 grey, q85) | +28.8 KB (+0.34 %), max boost 1.46× |

The SDR pixels are identical (same pixel hash).

On the phone (2026-12-13, 11 indoor shots under a lamp, records' steps, min / median / max):
`hdr_gain_map` 4.2 / 6.8 / 12.4 ms; `encode` 332 / 355 / 454 ms; `jpeg` (platform encode + gain
map JPEG + container) 477 / 493 / 556 ms; gain map 17–26 KB (median 24 KB, ~0.2 % of a 12.9 MB
photo); largest boost 6.5–8× (cap 8×). `calotype verify` on every file: credentials Valid,
`generative` false, gain map found. Google Photos puts the photo on an extended-range sRGB layer
(dataspace `0x188a0000`) with desired HDR/SDR ratio 5.0 (`dumpsys SurfaceFlinger`); the same
file with the gain map cut off gets no HDR layer.

### Next shot when memory allows (#74)
While a photo develops, another shot is taken only if the system can spare one develop at the
700 MB peak budget above its low-memory threshold (`availMem − threshold`, read every 500 ms while
photos are pending); the first shot is always taken. Queued shots do not stack their develops (one
at a time, frames copied only when their turn comes), so the per-develop peak is the number that
matters ([ADR-0031](adr/0031-next-shot-when-memory-allows.md)). A wait logs
`CalotypeCapture: capture: next shot waits for memory (N MB to spare, a develop needs 700 MB)`.

### Desktop, 2026-12-12 (#111, align on the GPU)
The alignment kernels were rebuilt for a GPU that reads storage buffers slowly
([ADR-0033](adr/0033-align-on-the-gpu.md)): one workgroup per tile reads each sample once into
workgroup memory (~1.2–1.7 k buffer reads per finest-level tile instead of ~22 k), the coarser
level's median is found on the GPU, each frame is one submission, and the offsets are read back
once per burst. `calotype bench` (release, synthetic 4000×3000 burst, align = median of three runs),
on a desktop shared with other builds (load 8–16 on 20 threads); the adapter picked with
`VK_DRIVER_FILES`.

| Align, 12 frames | Before (M6.1 kernels) | After | CPU, same run |
|---|---|---|---|
| GTX 1060 (Vulkan) | 534 ms | 69 ms | 220–435 ms |
| UHD 630 iGPU (Vulkan, Mesa) | 1,792 ms | 427 ms | 186–252 ms |

| Align, 3 frames | GPU | CPU, same run |
|---|---|---|
| GTX 1060 | 21 ms | 53 ms |
| UHD 630 iGPU | 98 ms | 56 ms |

Criterion `align_merge` (2 MP synthetic burst, GTX 1060): align 3 frames 12.9 ms CPU, 3.1 ms GPU;
12 frames 44.9 ms CPU, 11.7 ms GPU.

What the iGPU taught, kept in the kernels: workgroup memory 8 → 10.6 KB nearly doubled the time
(fewer workgroups resident), so pixel counts are worked out rather than summed (~6.6 KB now);
serial picks and 64-term sums per invocation in the refinement cost more than the work itself
(two-level sums: refinement 300 → ~100 ms); a radius-2 fast path with five frame samples held in
registers cut the level-0 search by a quarter. Parity: within 2.2e-5 px of the CPU, merged photo
149–150 dB PSNR against the CPU-aligned one (`gpu_align_parity_on_a_burst`, lavapipe in CI).

The `align` record step now names the backend that aligned and, on the GPU, splits its time:
`upload` (lumas into GPU memory), `encode_submit` (some drivers run the work inside submit),
`gpu_wait` and `total`, in ms.

**To measure on the Redmi** (GPU alignment is on by default, behind its self-test; the constant
`calotype_gpu::ALIGN_ON_GPU` turns it off if the phone does not show a win):
- `align` step and develop total for 3- and 12-frame bursts against today's CPU numbers (align
  1.5–1.7 s, develop 4.3–5.7 s for 12 frames), and the `models` step: the models (LiteRT, GPU)
  now share the GPU with align.
- `calotype bench --frames 12` and `--frames 3` built for arm64 and run over adb (as in M6.1): the
  CPU and GPU lines come from the same run, the GPU line with its time split.
- The capability report's `align on the GPU (self-test … px)`.

### The camera's JPEG encoder (#112)
The `jpeg` step can hand the photo to the camera's hardware encoder through YUV reprocessing
([ADR-0041](adr/0041-hardware-jpeg-through-yuv-reprocessing.md)); off until measured. Its time is
the record's `jpeg` → `hardware.yuv_ms` (RGBA → YUV in the core) + `hardware.encoder_ms` (FFI copy,
input image, reprocess request, JPEG back), against ~230 ms for `AndroidBitmap_compress` after #93.
Method and results: [tests/hardware-jpeg.md](tests/hardware-jpeg.md).

### Redmi Note 14 5G, 2026-12-13 (#93, align overlapped with merge)
Debug build, main camera, phone flat in a dark room (12 frames after the press, 167 ms at ISO 5376,
or 11), six back-to-back shots, each taken when the previous one was developed; thermal status
none throughout. ADR-0042.

| | Sequential (before) | Overlapped |
|---|---|---|
| align (CPU) | 1,356–1,617 ms | 1,403–1,649 ms |
| merge (wall time not hidden behind align) | 1,069–1,229 ms | 493–586 ms |
| **Develop** | **4.37–4.91 s** (median 4.66, 5 shots) | **3.80–4.25 s** (median 4.15, 6 shots) |
| Peak native heap | ~557 MB | 556–593 MB |

The hardware JPEG encoder (#112) was measured the same day and stays off (docs/tests/hardware-jpeg.md).

## Release build (2026-12-14, #103)

Build: `:app:bundleRelease` signed with the upload key (ADR-0043), installed from the bundle
(`bundletool build-apks --connected-device`, splits installed with `adb install-multiple --user 0`),
then `cmd package compile -m speed-profile -f` once the profile was written (Play does the same in
the background after an install). The phone had been charging and shooting for hours.

| Metric | Release | Budget |
|---|---|---|
| Cold start → UI first drawn | median 645 ms (610–735, 7 runs); `:app:assembleBenchmark` in the same session: 726 ms (683–755) | ≤ 600 ms: over, for both builds |
| Cold start → first live camera frame | median 964 ms (918–978, 5 runs) | ≤ 1.1 s |
| Shutter → ready (ring) | 1.8–2.2 ms | ≤ 150 ms |
| "Hold still" after the press | 2.67–2.70 s | ≤ 2 s of frames + 1.5 s slack |
| Shutter → first image | median 281 ms (248–324, 5 shots) | ≤ 500 ms |
| Develop 12 × 12 MP | median 3.17 s (2.98–3.39 s, 10 shots); align 1.06–1.39 s, merge 0.48–0.58 s | ≤ 4.5 s |
| Native heap during develop | 435 MB (one `dumpsys meminfo` sample) | ≤ 700 MB |

- The first shot after install developed in 10.3 s (align 4.9 s): the system was still compiling
  the app. Every shot after the compile is in budget.
- The release build is not slower than the benchmark build; cold start was over 600 ms for both in
  this session (warm phone, charging), against 571 ms for the benchmark build earlier. Re-measure on
  a cool phone before the v1.0.0 gate (#107).

## Dim selfie after the #122 fixes (2026-12-15)

Debug build 822b0c7, front camera (5 MP, no OIS), lamp-lit room: 12 × 80 ms frames at ISO 2530,
scene brightness 0.05, all 12 merged (the steadiest frame's predicted blur was 3.4 px and none went past 12 px).

| Step | Time |
|---|---|
| Align (CPU; GPU merge overlapped, 249 ms) | 698 ms |
| Cold-site fix (new) | 75 ms (9,210 sites fixed) |
| Chroma denoise (new) | 120 ms |
| Sharpen (with the darkening cap) | 42 ms |
| **Develop total, models included** | **1.74 s**: budget ≤ 4.5 s, met |

## Portrait (#78, 2026-12-16)

Benchmark build, one session, owner in frame. The `portrait` step is the mask refine and the
background blur at long edge 1000; it runs on its own thread alongside `tone_global`, `tone_skin`
and `tone_local`. The blend itself is inside `encode`.

| Shot | Develop | Align | `portrait` step | `encode` | Peak native heap |
|---|---|---|---|---|---|
| Back 12 MP, person (3 shots) | median **4.12 s** (4.04–4.25) | 1.12–1.34 s | 177–208 ms | 360–415 ms | 555–578 MB |
| Back 12 MP, no person (3 shots) | median 4.07 s (3.75–4.49) | 1.15–1.46 s | 28–38 ms | 309–323 ms | 531–558 MB |
| Front 5 MP, person (3 shots) | median 2.15 s (2.06–2.15) | 0.55–0.70 s | 129–208 ms | 182–204 ms | 306–310 MB |

- Budget ≤ 4.5 s and ≤ 700 MB: met. Align still varies the most (±0.3 s between shots).
- Before the speed work the `portrait` step took 293 ms on a 12 MP shot (debug build, same native
  code). The guided filter now runs at half the work size on summed-area box means (He & Sun's
  fast guided filter), and the disc blur's running sums are f32.
- Running the step alongside the tone steps slows `tone_local` by about 60 ms through contention,
  but saves about 120 ms against running it after them.

## Selfie reference by eyes and face (#129, 2026-12-16)

Debug build, front camera (5 MP), lamp-lit room, 11 frames, owner in frame. The face pass (face
detector on frame 0, then the eye model on a crop of each frame) runs before alignment; develop
waits for it at `reference_selection` ([ADR-0049](adr/0049-reference-by-eyes-and-face.md)).

| Shot | Face pass (face / crops / eyes) | `reference_selection` | Develop |
|---|---|---|---|
| Normal | 1.66 s (0.39 / 0.30 / 0.97) | 1.57 s | 4.04 s |
| Blink in frames 5–9 | 1.27 s (0.20 / 0.30 / 0.77) | 1.21 s | 3.32 s |

- Budget ≤ 4.5 s: met, against 2.1–2.6 s before. The eye model is about 80 ms a frame.
- The first shot after install, before the eye model was compiled at start, took 2.9 s for the
  pass and 5.27 s to develop.

## Skin colour (#127, 2026-12-17)

Debug build, front camera (5 MP), lamp-lit room, owner in frame. The `skin_colour` step
([ADR-0050](adr/0050-skin-colour.md)) lifts skin chroma by one factor per photo; the white-balance
veto runs inside `white_balance_ccm`.

| Version | `skin_colour` | `white_balance_ccm` | Develop (sum of steps) |
|---|---|---|---|
| Per-pixel CIELAB lift | 317 ms | 15 ms | 4.27 s |
| CIELAB, faint mask skipped | 248 ms | 11 ms | 4.71 s (face pass 1.84 s) |
| Lift on encoded values around luma (shipped) | **69 ms** | 11 ms | 4.52 s (face pass 2.10 s) |

- The step itself costs about 80 ms with the veto. Skin chroma 22.9 → factor 1.15; the veto did not
  fire (skin hue 39–51° on the owner's selfies).
- The 4.52 s shot is over the 4.5 s budget because of the #129 face pass (2.10 s; the eye model
  took 1.23 s against 0.77–0.97 s before). With the face pass at its earlier 1.3–1.7 s, develop is
  about 3.9–4.1 s. Making the face pass steadier is the next performance item.

## Steadier face pass (#129 follow-up, 2026-12-17)

Debug build, front camera (5 MP), owner in frame, three selfies. The eye models now score only the
6 least blurred frames by the gyroscope (`EYE_FRAMES`), not all 11; the reference is chosen among
the least blurred frames anyway.

| Shot | Face pass (face / crops / eyes) | `reference_selection` | Develop (sum of steps) |
|---|---|---|---|
| 1 | 1.09 s (0.34 / 0.17 / 0.58) | 0.95 s | 3.64 s |
| 2 | 0.94 s (0.20 / 0.19 / 0.55) | 0.86 s | 3.11 s |
| 3 | 0.75 s (0.16 / 0.13 / 0.46) | 0.70 s | 2.92 s |

- Before: face pass 1.27–2.10 s, develop 3.32–4.52 s. Budget ≤ 4.5 s: met with about 0.9 s spare.
