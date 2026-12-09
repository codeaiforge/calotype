# CamProbe — what can a third-party app do with the Redmi Note 14 5G camera?

Two parts:

| Part | Answers | Needs |
|---|---|---|
| **CamProbe app** (`app/`) | What a normal app is *allowed* to do: cameras, RAW, manual exposure, 108MP, burst fps, lens access | Android Studio |
| **`camprobe-adb.sh`** | What the camera *driver (HAL)* really has, and Xiaomi's allow-list properties | `adb`, USB debugging |

The difference between the two is what Xiaomi hides from you.

## 1. Build and run the app
1. Android Studio → **Open** → this folder. If it complains about a missing Gradle wrapper, accept "use Gradle wrapper / create" or run `gradle wrapper` once.
2. Phone: Settings → About phone → tap *OS version* 7× → Developer options → **USB debugging** ON (on HyperOS also turn on **USB debugging (Security settings)** if you want installs to work without prompts).
3. Run the `app` configuration on the phone, grant the camera permission.
4. Press **Run all**. Point the camera at something with detail; keep it still during the long-exposure test.

Output: `/sdcard/Android/data/com.codeaiforge.camprobe/files/`
- `camprobe_<time>.txt` — full report, ending in a **VERDICT** block
- `jpeg_max_*.jpg`, `raw_*.dng`, `maxres_*` — sample captures from each test that passed

## 2. Run the adb script
```bash
chmod +x camprobe-adb.sh
./camprobe-adb.sh
```
It saves `dumpsys media.camera` (HAL view), camera properties and pulls the app report.

## What the tests tell you

| Result | Meaning for the GCam-style app |
|---|---|
| hwLevel `FULL` / `LEVEL_3` | Good base for manual control and burst capture |
| `RAW` capability + DNG written | Real HDR+-style RAW merge is possible |
| Manual exposure **honoured** | Night mode with controlled exposures is possible |
| YUV burst ≥ 15 fps at ~12MP | Multi-frame merge is practical |
| `ULTRA_HIGH_RESOLUTION_SENSOR` or a ~108MP highRes JPEG | Full 108MP is reachable by apps |
| Ultra-wide/macro listed or reachable as hidden/physical id | Multi-lens features possible |
| Camera in `dumpsys` but not reachable in the app | Blocked by Xiaomi; needs root (allow-list) |

## Notes
- Tests that the phone doesn't support are reported as SKIP, not FAIL.
- Probing hidden ids 0–63 only reads metadata; whether they open is tested separately.
- This code has not been built or run yet. Expect a fix or two the first time.

## In the Calotype repository
- Imported from the standalone CamProbe project on 2026-12-09 (ADR-0012). It stays a standalone Gradle build: it is not part of `android/`.
- Report format: the plain-text report ending in a VERDICT block is format **v1**. A change to its fields bumps the version.
- A device is supported when its report shows: hardware level LEVEL_3 or FULL, RAW, MANUAL_SENSOR, and YUV burst ≥ 15 fps at 12 MP.
- Results (`camprobe_adb_*/`) are git-ignored: they contain device identifiers and installed packages.
- Measured facts for the first target device: [docs/device-notes/redmi-note-14-5g.md](../../docs/device-notes/redmi-note-14-5g.md).
