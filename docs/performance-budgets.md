# Performance budgets

Measured on the first target device, Redmi Note 14 5G. A change that breaks a budget is not done (see CLAUDE.md, Definition of done).

| Metric | Budget (Redmi Note 14 5G) | How it is measured |
|---|---|---|
| Cold start → live viewfinder | ≤ 600 ms | Macrobenchmark `StartupBenchmark` in `android/baselineprofile`, first preview frame |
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

### Redmi Note 14 5G
Not measured yet: needs `calotype-ffi` on the device (M6).
