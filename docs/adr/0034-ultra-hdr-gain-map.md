# ADR-0034: Ultra HDR JPEG: a gain map written by the core around the platform's SDR JPEG
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
The merge keeps highlight headroom (linear, 16-bit) that the tone curve's shoulder (above 0.7)
rolls off so the photo fits SDR. The reference phone's panel shows HDR10/HLG/HDR10+ at up to
1000 nits and reports an HDR/SDR ratio (ADR-0029). Android 14+ galleries, Chrome and recent
photo apps show an **Ultra HDR JPEG** (Android's format; Adobe gain map 1.0 metadata, ISO 21496-1
from Android 15): an ordinary SDR JPEG plus a small gain map that an HDR screen multiplies it by.
Every other viewer shows the SDR JPEG and ignores the rest (#110).

The file has to keep working with what follows develop: the EXIF Orientation tag (ADR-0032), the
place (ADR-0023, `ExifInterface` edits), Content Credentials signed over the final bytes
(ADR-0010), and the share options (JPEG with or without place and credentials, HEIC).

Three ways to write it were weighed:
1. **Platform API** (`Bitmap.setGainmap` + `Bitmap.compress`, API 34+). The JPEG is encoded in the
   core with `AndroidBitmap_compress` (NDK); the NDK has no gain map API, so the 12 MP photo would
   have to cross JNI into a Java `Bitmap` (48 MB) with a second `Bitmap` for the map, be encoded in
   Kotlin, and come back for the orientation tag, place and signature. Needs minSdk 34 gating
   (ours is 31), and the encoder's base JPEG is not guaranteed to match today's bytes.
2. **libultrahdr** (Apache-2.0, C++). A second native build (NDK and desktop) and a C++ toolchain
   in CI for what is, given our own gain map, ~150 lines of container writing; it would re-encode
   the base JPEG unless fed a compressed one.
3. **The core writes the container** around the JPEG it already makes.

## Decision
- Option 3. `calotype-finish::ultra_hdr` inserts two segments after the JPEG's leading APP0/APP1
  (JFIF, EXIF Orientation): an XMP packet (`hdrgm:Version="1.0"`, Google container directory
  naming the gain map and its length) and an MPF (CIPA DC-007) directory, and appends the gain map
  JPEG (grey, quality 85, with its own `hdrgm` XMP). The SDR photo's bytes are exactly what the
  platform encoder wrote. Written on every Android version: older ones show the SDR photo, which
  is the same file they always got.
- **The gain map** (`calotype-finish::hdr`): measured in the `encode` pass (no extra read of the
  image), per 4 × 4 block, as log2 of the mean linear luminance before the tone curve over the
  mean after it, with offsets 1/64; so it is 1 (0 stops) wherever the curve is the identity, and
  only rolled-off highlights brighten. Single channel, capped at 8× (3 stops), normalised to the
  photo's own largest boost (`GainMapMax` = `HDRCapacityMax`; `GainMapMin` = `HDRCapacityMin` = 0,
  `Gamma` 1). No gain map when the largest boost is under 2^0.1 (about 7 %): a plain JPEG.
- The map follows the photo through lens correction, rotation, zoom crop and aspect crop; with
  the EXIF Orientation tag it stays in the sensor's orientation like the photo.
- Record: an `hdr_gain_map` step (applied, scale, size, max boost, cap, offset, gamma) and the
  `jpeg` step's `ultra_hdr` (format, gain map size and bytes). `generative` stays false: the map
  only restores luminance the photo's own data had.
- The review's "before" preview (downscaled) is a plain JPEG. The desktop CLI writes Ultra HDR for
  `.jpg` output; the goldens are PNG and unchanged.
- No setting: SDR viewers see the same photo, so there is nothing to opt out of.

## Consequences
### Positive
- HDR screens show real highlight headroom (windows, sky, lamps); the SDR photo is unchanged bit
  for bit (unit test), so goldens, quality metrics and every SDR viewer are unaffected.
- **Credentials:** the C2PA manifest (APP11) goes in after APP0, before the MPF segment, and its
  hash covers the whole file including the gain map; MPF offsets count from the MPF segment, so
  they survive it (`calotype-c2pa` test: Valid, gain map found). The same holds for the EXIF GPS
  edit (`ExifInterface` rewrites the header and copies the rest; Robolectric test) and for
  "record off" (`withoutCredentials` drops only APP11 segments).
- **Share:** JPEG copies keep the gain map (with or without place and credentials). A HEIC copy is
  re-encoded from the decoded SDR photo and has no gain map (HeifWriter cannot write one): SDR.
- No new dependency, no API-level branch, no extra copy of the photo across JNI.
### Negative
- Our writer must track the format: it writes the XMP (Adobe gain map 1.0) form, which Android
  14+ and Chrome read; the ISO 21496-1 binary form (preferred by Android 15+ when present) is not
  written yet.
- A tool that inserts segments *after* the MPF segment or edits the end of the file would cut the
  gain map off (the photo still shows, in SDR).
- Files grow by the gain map (measured in performance-budgets.md); the encode pass does a little
  more work per pixel when the map is measured.
- Single-channel map: a coloured highlight's HDR rendition keeps the SDR photo's hue and
  saturation; a three-channel map could restore saturated highlights more exactly.

## Alternatives considered
- **Platform `Bitmap.setGainmap`** and **libultrahdr**: see Context.
- **Gain map from the finished SDR photo** (inverting the shoulder): no geometry to follow, but
  near white the 8-bit SDR cannot say how bright the scene was; measuring before the curve can.
- **A setting**: not needed while SDR output is identical; can be added if a viewer misbehaves.
