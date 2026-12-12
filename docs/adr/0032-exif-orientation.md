# ADR-0032: Photos stored in the sensor's orientation, turned upright by the EXIF Orientation tag
- Status: accepted
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
The sensor is mounted at 90° to the portrait-only app, so every photo had to be turned. The
`orient` step rotated all 12 M pixels of the 16-bit image: 180 ms of the 3.75 s daylight develop
on the Redmi Note 14 5G (#93), more under sustained shooting. Turning the photo while converting it
for the JPEG was tried earlier and dropped (the rotated reads cost the same).

JPEG has a lossless, standard way to say how to show the pixels: the EXIF Orientation tag, which
every phone gallery, browser and photo editor honours, as phone cameras have written it for years.

## Decision
- The core leaves the developed pixels in the sensor's orientation. `calotype-ffi` writes an EXIF
  segment holding only the Orientation tag (6 for 90°, 3 for 180°, 8 for 270°) right after the
  JPEG's SOI/JFIF segment. The record's `orient` step says
  `"method": "EXIF Orientation tag; the pixels stay in the sensor's orientation"`, and the `jpeg`
  step gives the tag's value. `DevelopResult.width`/`height` stay the upright size.
- The tag is written before the place (ADR-0023) and the Content Credentials (ADR-0010), so the
  signature covers it; `ExifInterface` edits of the GPS tags keep it (unit test).
- Every reader in the app turns the photo upright: Compose screens decode with `ImageDecoder`
  (`shared/gl` `decodeImage`), which applies the EXIF orientation; `imageSize` (viewer zoom) now
  swaps width and height for a quarter turn, since BitmapFactory's header read ignores the tag;
  the Assist result page decodes with `decodeImage` instead of BitmapFactory; the core's
  `decode_jpeg` (Assist descriptions) applies the tag; the HEIC copy decodes with `ImageDecoder`,
  so it is written upright. The review's "before" image and re-developed photos carry the tag too.
- The desktop CLI (`Settings::exif_orientation` false) and the goldens still rotate pixels; with
  the tag, the pixels are exactly the rotated ones turned back (pipeline test).

## Consequences
### Positive
- ~180 ms less develop on the phone (one full read and write of a 72 MB image), and one fewer
  full-size image alive at the end of develop.
- Lossless, as before.
### Negative
- A viewer that ignores EXIF orientation shows the photo on its side. All mainstream ones honour
  it; code in this app that reads pixels from a saved photo must decode with `ImageDecoder` or
  apply the tag (BitmapFactory does not).
- Tools that strip all metadata without applying the orientation would leave the photo sideways.
  The app's own share paths keep the EXIF (only GPS tags are removed) or re-encode upright (HEIC).

## Alternatives considered
- **Rotate during an existing pass** (encode, sharpen or the 8-bit conversion): measured in #93 to
  cost what the separate step does, because the rotated writes or reads are scattered.
- **Rotate on the GPU**: not tried; the finishing steps stay on the CPU because this phone's GPU
  reads about 0.7 G samples/s (performance-budgets.md, M6.1), and a rotation is pure memory traffic.
- **Set the tag in Kotlin with `ExifInterface`**: needs a temporary file per photo (it cannot edit
  bytes in memory); the core inserts 36 bytes instead.
