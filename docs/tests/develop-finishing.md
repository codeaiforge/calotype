# Develop time: the finishing passes after demosaic (#93)

Develop was over its 4.5 s budget (docs/performance-budgets.md). On the Redmi Note 14 5G (12-frame
12 MP burst, develop 5.2 s) the steps after demosaic that touch every pixel took encode 562 +
look 333 + sharpen 133 + jpeg 230 ms. This rework makes them cheaper without changing the photo.

## What changed

- **encode in stages:** each row is worked in runs of 256 pixels, one stage at a time (white
  balance + colour matrix with the highlight fix, then the gains, then local tone mapping's gain,
  then tone curve and sRGB). The pixels of a run are independent, so the core overlaps them
  instead of waiting on one pixel's long chain of dependent operations; the plain arithmetic
  vectorises. The strip's luminance buffer for the HDR gain map is one per worker, not one
  allocation per strip.
- **look:** the detail and skin masks are interpolated across the image width once per mask row
  (`WideSampler`), so each image row blends two contiguous rows (vectorised) instead of gathering
  four mask values per pixel and mask. `v / 65535` is a product corrected by one fused
  multiply-add where the CPU has FMA (every arm64 phone): exact for every 16-bit value (tested
  exhaustively), and three divisions per pixel fewer.
- **sharpen in bands, 8 bits out:** bands of 64 rows run in parallel; in each, the luma is blurred
  across as rows come and kept in a ring as tall as the blur (11 rows), and a row is sharpened
  once the rows below it are in. The 48 MB full-size blur buffer is gone, and the pass writes the
  photo in the output's layout (`Settings::output`): RGBA 8-bit for the platform JPEG encoder on
  Android, RGB 8-bit for the CLI's JPEG, 16-bit for a PNG. The `jpeg` step no longer converts
  72 MB of 16-bit pixels to RGBA. Lens correction (ultra-wide) resamples, so it still takes the
  16-bit pixels and converts after; so does a downscaled develop (box average of 16-bit).
- **The Ultra HDR gain map is unchanged:** encode still measures it from the luminance before and
  after the tone curve, in the same pass.
- **Record:** the steps keep their names (`encode`, `look`, `sharpen`); `sharpen` adds `pass` and
  `output`, the `jpeg` step adds `pixels` (the layout it was given).

**Same photo, bit for bit.** The bench's pixel hash with 16-bit output (`CALOTYPE_RGB16=1`) is
unchanged at 1 and 2 threads (`656f77af4188cf71`, `d54fdc7b9c644476`) and in the x86-64-v3 build;
at 8 threads the hash already varied between runs of the same build (the shades-of-grey reduce).
The 8-bit outputs are the high byte of the 16-bit photo exactly (pipeline test
`eight_bit_output_is_the_high_byte_of_the_16_bit_photo`, through rotation, crops and lens
correction), so the JPEG's input is the same bytes as before: maximum difference 0. Goldens pass
(chart SSIM 0.99858, motion 0.99796).

## Method

`cargo bench -p calotype-pipeline --bench finish -- 7`: one 12 MP synthetic frame, dim (local tone
mapping and the skin lift apply), a skin mask with a face, turned 90° by EXIF tag, Ultra HDR on,
output as the app takes it (RGBA 8-bit). Fastest of 7 runs, `RAYON_NUM_THREADS` = 1, 2 (the phone's
two big cores) and 8 (its core count). "Before" is the parent commit; its `jpeg`-step conversion to
RGBA (`to_8bit`) is timed by the same bench with `CALOTYPE_RGB16=1` (the `(to_rgba8)` line).

Two desktop builds: the default x86-64 target, and `RUSTFLAGS="-C target-cpu=x86-64-v3"`, which
like arm64 has fused multiply-add and rounding instructions (the default x86-64 target calls a
library function for every `round()`, so it overstates what rounding costs on the phone). The
machine was shared with other builds (load 6–11 on 20 threads): expect ±10 %.

## Results

encode + look + sharpen + RGBA conversion, ms (fastest of 7):

| Build, threads | Before | After | Change | Phone (Redmi, 8 threads) |
|---|---|---|---|---|
| x86-64, 1 | 714 + 430 + 187 + 23 = 1354 | 548 + 342 + 221 = 1111 | −18 % | |
| x86-64, 2 | 362 + 223 + 95 + 14 = 694 | 280 + 176 + 114 = 570 | −18 % | |
| x86-64, 8 | 99 + 71 + 31 + 7 = 208 | 89 + 47 + 36 = 172 | −17 % | |
| x86-64-v3, 1 | 590 + 356 + 146 + 18 = 1110 | 406 + 260 + 122 = 788 | −29 % | |
| x86-64-v3, 2 | 304 + 194 + 73 + 13 = 584 | 208 + 133 + 64 = 405 | −31 % | |
| x86-64-v3, 8 | 81 + 52 + 21 + 7 = 161 | 60 + 35 + 21 = 116 | −28 % | |
| Phone: encode + look + sharpen + jpeg | 562 + 333 + 133 + 230 = 1258 | | | |

Sharpen alone is slower than before in the x86-64 rows: it now includes the horizontal blur that
look used to run (look's time fell by more).

On the phone, read the app's step log (`capture: steps`) for encode, look, sharpen and jpeg on a
12-frame shot, settled (not the first shot), three shots; the `sharpen` step's record says
`"output": "Rgba8"`, the `jpeg` step's `"pixels": "Rgba8"`.

## Tried and dropped

- **Look fused into sharpen's bands** (look recomputed for the 5 rows above and below each band, so
  the look's 16-bit output never exists at full size): the recomputation (+15 % of look's work)
  cost more than the memory traffic it saved, on the desktop single-threaded about +10 % for look +
  sharpen.
- **Look in runs** (masks sampled for 256 pixels, then the pixels): slower than per pixel while the
  sampling was still a gather; the wide sampler above replaced it.
- **Splitting encode's tone curve from its sRGB step:** no gain.

## Open

- The tone curve's shoulder calls `exp` per channel above 0.7: up to half of encode's time on the
  desktop in an all-bright frame. A table or polynomial would be faster but changes the 16-bit
  values (by well under one 8-bit level); left as it is to keep the photo identical.
