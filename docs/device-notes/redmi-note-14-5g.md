# Xiaomi Redmi Note 14 5G (model 24094RAD4G)

First target device. SoC MediaTek Dimensity 7025, GPU IMG BXM-8-256, main sensor 108 MP Samsung ISOCELL HM6 binned to 12 MP.
Measured with CamProbe (`tools/camprobe`), 2026-12-08.

| Fact | Value |
|---|---|
| Main camera (id 0) | LEVEL_3, RAW, MANUAL_SENSOR, BURST, YUV reprocessing; RAW 4000×3000 @30 fps advertised; exposure 0.1 ms–16 s (HAL says 30 s); ISO 50–16000 |
| Ultra-wide (id 2, hidden) | Opens directly; 8 MP; lens distortion metadata all zeros → needs in-app calibration |
| Macro (id 3, hidden) | 2 MP fixed focus → replace with main-camera crop + super-resolution |
| Logical (id 4) | main + ultra-wide; not needed |
| 108 MP | Only via Xiaomi vendor stream config (JPEG/YUV, not RAW); not exposed to apps |
| Known stock-app weaknesses | Soft 3× crop zoom, smeared faces indoors (long ~70 ms exposure + heavy NR + face smoothing) |

## Consequences for Calotype
- RAW bursts at 12 MP from camera 0 are the primary input. 108 MP is out of reach for apps.
- The ultra-wide needs an in-app distortion calibration (`pages/calibration`, `features/calibrate-lens`).
- Macro is replaced by a main-camera crop with multi-frame super-resolution.
- Indoor faces: shorter per-frame exposure plus merge instead of one long exposure and heavy NR.
- Software: Android 16 (API 36), HyperOS.

## How to re-measure
```bash
cd tools/camprobe && ./gradlew :app:installDebug   # run "Run all" on the phone
./camprobe-adb.sh                                   # pulls the report; output is git-ignored
```
Captured reports and sample DNGs stay out of git: they contain device identifiers. Real bursts go to Git LFS under `core/testdata/bursts/real/` only after the owner decides to publish them.
