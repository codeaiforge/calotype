# The camera's JPEG encoder vs ours (#112)

The photo can be encoded by the camera's hardware JPEG encoder through YUV reprocessing
([ADR-0041](../adr/0041-hardware-jpeg-through-yuv-reprocessing.md)) instead of
`AndroidBitmap_compress` (libjpeg-turbo, NEON; ~230 ms after #93, 295–600 ms before). It ships
**off** (`HARDWARE_JPEG` in `features/capture-photo/config/HardwareJpeg.kt`). It is turned on by
default only if, on the Redmi Note 14 5G, it is faster and the decoded JPEG matches ours by the
numbers below; otherwise #112 is closed with this table.

## What is compared

- **Time.** Hardware: the record's `jpeg` step → `hardware.yuv_ms` (RGBA → YUV 4:2:0 in the core)
  + `hardware.encoder_ms` (FFI hand-over, filling the camera's input image, the reprocess request,
  the JPEG coming back). Software: the comparison's `software encode` time (the same pixels through
  `AndroidBitmap_compress`, run after the photo is saved). The `jpeg` step's own duration also
  holds the gain map and the container, the same for both.
- **Fidelity.** Both bitstreams are decoded (`BitmapFactory`, ARGB_8888) and compared over R, G
  and B: PSNR, largest error, mean error. Two encoders at quality 95 differ by their rounding and
  quantisation tables only, so a high PSNR (expected ≥ 40 dB) and a small max error are the
  pass mark; any processing by the camera (noise reduction, sharpening, tone, colour) shows up as
  a low PSNR, a large max error or a mean error far from zero, worst on edges and in flat areas.
  The saved pairs can be examined further on the desktop (e.g. a difference image).
- **Coverage.** Only photos at the camera's reprocess size are encoded by it: 4:3 without zoom
  (4000 × 3000 on the main camera). Other shapes, zoom, re-develop and the ultra-wide or front
  camera (if they do not reprocess) fall back; the record's `jpeg` step says why
  (`hardware.declined`).

## How to measure on the phone

1. Debug build: `cd android && ./gradlew :app:installDebug`.
2. Turn the comparison on (it also turns the camera's encoder on):
   `adb shell run-as com.codeaiforge.calotype touch files/hardware-jpeg-compare`
3. Force-stop and reopen the app (the session is reconfigured with the reprocessing input when the
   viewfinder's capture starts). `adb logcat -s CalotypeCamera:* CalotypeCapture:* CalotypeHardwareJpeg:*`
   must show `jpeg reprocessing: camera 0 at 4000x3000` and
   `session configured (raw=true, reprocess=true)`; a `jpeg reprocessing off: …` line says why not.
4. Main camera, 4:3, zoom 1×: six shots of a detailed scene (daylight and indoor), 13 s apart; the
   first is left out of the times.
5. Per shot, from logcat:
   - `capture: decisions … jpeg {…}`: `encoder` (must name the camera), `hardware.yuv_ms`,
     `hardware.encoder_ms`;
   - `CalotypeHardwareJpeg: compare …`: both sizes, `software encode … ms`, PSNR, max and mean error.
6. Pull the pairs for a closer look if needed:
   `adb shell run-as com.codeaiforge.calotype tar c files/hardware-jpeg | tar x`
7. Check one 16:9 shot: `hardware.declined` names the size, and the photo is saved as before.
8. Turn it off again: `adb shell run-as com.codeaiforge.calotype rm files/hardware-jpeg-compare`
   (and reopen the app).

The comparison runs a second encode and two decodes per photo, so develop totals in this mode
are not representative; the per-encoder times above are.

## Results

Redmi Note 14 5G, debug build, main camera, 4000 × 3000, quality 95.

| Shot | Scene | yuv_ms | encoder_ms | Hardware total | Software encode | Hardware / software bytes | PSNR (dB) | Max error | Mean error |
|---|---|---|---|---|---|---|---|---|---|
| | | | | | | | | | |

Decision: _pending the measurement._
