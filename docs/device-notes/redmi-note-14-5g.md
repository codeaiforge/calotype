# Xiaomi Redmi Note 14 5G (model 24094RAD4G)

First target device. SoC MediaTek Dimensity 7025, GPU IMG BXM-8-256, main sensor 108 MP Samsung ISOCELL HM6 binned to 12 MP.
Measured with CamProbe (`tools/camprobe`), 2026-12-08.

| Fact | Value |
|---|---|
| Main camera (id 0) | LEVEL_3, RAW, MANUAL_SENSOR, BURST, YUV reprocessing; RAW 4000×3000 @30 fps advertised; exposure 0.1 ms–16 s (HAL says 30 s); ISO 50–16000 |
| Ultra-wide (id 2, hidden) | Opens directly; 8 MP; 1.65 mm on a 3.66 × 2.74 mm sensor (16 mm equivalent, 0.66× the main 24 mm); RAW + burst; lens distortion metadata all zeros → needs in-app calibration. Missing from `cameraIdList` and from every logical camera's physical ids: the app finds it by probing ids 0–9 |
| Macro (id 3, hidden) | 2 MP fixed focus → replace with main-camera crop + super-resolution |
| Logical (id 4) | main + ultra-wide; not needed |
| 108 MP | Only via Xiaomi vendor stream config (JPEG/YUV, not RAW); not exposed to apps. Rechecked 2026-12-12: no ULTRA_HIGH_RESOLUTION_SENSOR capability, no maximum-resolution pixel mode or 12000×9000 size in `dumpsys media.camera`; `vendor.camera.aux.packagelist` allows only Xiaomi test apps (cameratest, factory.mmi, runin), so the HAL gates by package name. Not reachable without root |
| Known stock-app weaknesses | Soft 3× crop zoom, smeared faces indoors (long ~70 ms exposure + heavy NR + face smoothing) |

## Consequences for Calotype
- RAW bursts at 12 MP from camera 0 are the primary input. 108 MP is out of reach for apps.
- The ultra-wide needs an in-app distortion calibration (`pages/calibration`, `features/calibrate-lens`).
  First try (2026-12-11) on a curved monitor: bend 0.22 % → 0.18 %, k1 > 0; the curve, not the lens, bent the lines, so such fits are now refused. A flat-board fit is still to be done.
- Macro is replaced by a main-camera crop with multi-frame super-resolution.
- Indoor faces: shorter per-frame exposure plus merge instead of one long exposure and heavy NR.
- Software: Android 16 (API 36), HyperOS.

## How to re-measure
```bash
cd tools/camprobe && ./gradlew :app:installDebug   # run "Run all" on the phone
./camprobe-adb.sh                                   # pulls the report; output is git-ignored
```
Captured reports and sample DNGs stay out of git: they contain device identifiers. Real bursts go to Git LFS under `core/testdata/bursts/real/` only after the owner decides to publish them.

## Installing debug builds (HyperOS 3.0)
Observed 2026-12-09 on the test phone, which also has a Microsoft Intune work profile (user 10).

- `adb install` and `./gradlew installDebug` fail with `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`, even with **Install via USB** and **USB debugging (Security settings)** on.
- Without `--user 0`, the install also targets the work profile, whose policy sets `no_install_unknown_sources`. With `--user 0` the owner has no restriction, yet Xiaomi's Security app (`com.miui.permcenter.install.AdbInstallActivity`) still refuses. Play Protect allows the APK; the refusal is HyperOS's. Its dialog throws a `NullPointerException` in Xiaomi code and checks the SIM; a Xiaomi account sign-in is the usual requirement.
- Opening the APK with a VIEW intent from adb is redirected to Xiaomi's app-store chooser, so it does not help.
- **What works**: the **first** install from File Manager → Internal storage → Download (the "Downloads" shortcut does not list files copied over USB). After that, **updates over USB succeed** (`adb install --user 0 -r`): HyperOS only blocks the first USB install of a new package. `tools/scripts/install-debug.sh` tries adb and falls back to copying the APK to `Download/`.
- If the app is uninstalled (or its signing key changes), the first install has to go through File Manager again.
- After installing, `adb shell am start --user 0 -n com.codeaiforge.calotype/.app.MainActivity` and logcat work normally.
- First cold start of the 0.4.0 **debug** build (placeholder screen): 1.5–1.7 s. Not comparable with the 600 ms budget, which applies to release builds with a baseline profile (M5).
