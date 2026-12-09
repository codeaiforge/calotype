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

Develop 12 × 12 MP and peak native memory: not measured yet (needs `calotype-ffi` on the device, M6).
