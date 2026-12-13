# ADR-0041: The camera's JPEG encoder through YUV reprocessing, behind a switch
- Status: proposed
- Date: 2026-12-13
- Deciders: Dimitris Sofianos

## Context
Issue #112. The `jpeg` step encodes the developed photo on the CPU (`AndroidBitmap_compress`,
libjpeg-turbo with NEON, #93): ~230 ms on the Redmi Note 14 5G after #93's finishing rework,
295–600 ms before. Android has no public hardware JPEG API, but the Redmi's main camera offers
YUV reprocessing (docs/device-notes): an app can feed a YUV_420_888 image back into the camera
through an `ImageWriter` and get a JPEG from the camera's encoder. The photo after the core is an
Ultra HDR file (#110, ADR-0034): the encoder's JPEG gets an orientation tag, a gain map with MPF and
XMP, the place, and Content Credentials that sign the whole file (ADR-0010, ADR-0023). The session
today is RAW + preview (shared/camera `CameraController`); capture must never depend on the
encoder working.

## Decision
- **The core asks; the app encodes.** `CopiedFrames.develop` and `develop_fallback` take an
  optional `JpegEncoder` (UniFFI foreign trait, calotype-ffi `hardware_jpeg`). For a full-size
  photo the core first asks `declines(width, height)` (cheap: no conversion for a photo the
  camera cannot take), then converts its 8-bit RGBA to planar YUV 4:2:0 with JFIF's full-range
  BT.601 coefficients and 2 × 2 chroma means (what libjpeg does internally; rayon, fixed point) and
  calls `encode`. A `Declined` answer, or bytes that are not a JPEG, fall back to the software
  encoder. Previews (`develop_single`), re-develop and the gallery pass no encoder.
- **Same container.** The core keeps only the encoder's bitstream (`bare_jpeg`: APPn and COM
  segments dropped, cut at the first EOI after the scan), so the camera's EXIF, thumbnail and vendor
  data go, and the orientation tag, the Ultra HDR assembly, the place and C2PA follow exactly as
  after the software encoder. A calotype-c2pa test signs and verifies such an APP-less Ultra HDR file.
- **Record.** The `jpeg` step's `encoder` names the camera's encoder
  ("camera hardware (YUV reprocessing, camera 0)") or the software one; `hardware` holds `yuv_ms`,
  `encoder_ms` and, after a fallback, `declined` with the reason. No new step; `generative` stays false.
- **Session (shared/camera).** `CameraController.useJpegReprocessing(true)` adds an
  `InputConfiguration` (YUV_420_888) and a JPEG `ImageReader` output to the RAW + preview session,
  reconfiguring an open one. Only at the RAW stream's size, when it is both a YUV input size and a
  JPEG output size and YUV reprocesses to JPEG (`getValidOutputFormatsForInput`): any other size
  would make the camera scale. The camera must offer NOISE_REDUCTION_MODE_OFF and EDGE_MODE_OFF.
  `isSessionConfigurationSupported` is asked first; when it cannot answer (not implemented, or the
  deferred preview output), the session is tried. A refused check or a refused session is
  configured again without reprocessing (then, as before, without RAW), so capture never depends on it.
- **Request.** `createReprocessCaptureRequest` from the session's newest capture result, the input
  image's timestamp set to that result's; NOISE_REDUCTION_MODE_OFF, EDGE_MODE_OFF, our quality (95),
  JPEG_ORIENTATION 0, no thumbnail. Tone map, colour and the other ISP controls do not apply to YUV
  reprocessing (Camera2: only `jpeg.*`, noise reduction, edge and the effective exposure factor do),
  so nothing else is set. The caller waits up to 3 s; a capture failure or a timeout declines.
  Answers are matched to their request by that result's sensor timestamp (the JPEG's timestamp,
  the request's tag for a failure); a late JPEG or failure of a timed-out request is dropped, and
  each request needs a newer result than the last. Filling the input image through submitting the
  request holds one lock that closing the writer also takes, so an image is never filled after
  its writer closed. Input images the camera has not released yet are counted; with both out, the
  photo declines instead of blocking in `dequeueInputImage`.
- **Plane layout.** `writeYuv420` fills the camera's input image whatever its layout: planar, or
  NV12/NV21 (U and V buffers one byte apart, detected by writing a test byte), whole rows at a time.
- **Off, measured** (2026-12-13, docs/tests/hardware-jpeg.md): on the Redmi the camera's path took
  median 291 ms against 199 ms for the software encode, and changed the picture (39 dB PSNR, errors
  up to 72 levels). `HARDWARE_JPEG` (features/capture-photo config) stays false. A debug build
  turns it on, together with a comparison, when `files/hardware-jpeg-compare` exists: the core
  also encodes the photo in software after the record is written and hands both JPEGs to the app,
  which saves the newest five pairs in `files/hardware-jpeg/` and logs PSNR, max and mean error
  (docs/tests/hardware-jpeg.md). It goes on by default only if it is faster and the numbers show
  no ISP processing.

## Consequences
### Positive
- The encode can move off the CPU while the photo, its container, signature and record stay as
  they are; falling back costs only the `declines` call.
- The record says which encoder made each photo and why the camera's was not used.
### Negative
- Only 4:3 photos without zoom on a camera that reprocesses at its RAW size can use it; other
  shapes and zoom fall back (recorded).
- With the switch on, the session holds two more streams (an input of two 12 MP YUV images and two
  JPEG buffers, ~60 MB more while the camera is open) and may configure more slowly.
- The camera's JPEG has no ICC profile or JFIF segment; viewers take untagged JPEGs as sRGB, which
  they are.
- The FFI hands the YUV planes over by copy (1.5 bytes per pixel), counted in `encoder_ms`.

## Alternatives considered
- **RGBA → YUV in Kotlin.** Simpler FFI (RGBA bytes), but 4 bytes per pixel across the FFI and a
  single-threaded JVM loop; the core's rayon conversion is faster and its tests pin the colour maths.
- **Writing into the input image's `HardwareBuffer` from Rust.** No copy through the JVM, but a
  callback from Kotlin back into Rust in the middle of a Rust callback; kept for later if
  `encoder_ms` shows the copy matters.
- **Reconfiguring the input size per photo.** Would cover every shape and zoom but costs a session
  reconfiguration (~0.7 s, performance budgets) per shot and interrupts the preview.
- **Copying the software JPEG's APP segments onto the camera's bitstream.** Unneeded: the core
  writes every segment the photo needs itself.
