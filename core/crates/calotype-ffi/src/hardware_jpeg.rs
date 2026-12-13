// SPDX-License-Identifier: Apache-2.0
//! The camera's own JPEG encoder through YUV reprocessing (#112, ADR-0041).
//!
//! The core turns the photo's 8-bit RGBA into planar YUV 4:2:0 (JFIF: full-range BT.601, the
//! same conversion libjpeg makes before it encodes), hands it to the app's [`JpegEncoder`] (the
//! camera, through an `ImageWriter` and a reprocess capture request) and keeps only the encoder's
//! bitstream: the camera's own EXIF, thumbnail and other APPn segments are dropped, so the
//! orientation tag, the Ultra HDR gain map, the place and the Content Credentials go in exactly as
//! they do after the software encoder. Any refusal or failure falls back to the software encoder.

use rayon::prelude::*;

/// A photo as planar YUV 4:2:0, full range (JFIF): `y` is `width × height`, `u` (Cb) and `v` (Cr)
/// are `⌈width/2⌉ × ⌈height/2⌉`, each row-major without padding.
#[derive(Debug, Clone, uniffi::Record)]
pub struct YuvImage {
    pub width: u32,
    pub height: u32,
    pub y: Vec<u8>,
    pub u: Vec<u8>,
    pub v: Vec<u8>,
}

/// What the app's encoder did with a [`YuvImage`].
#[derive(Debug, Clone, uniffi::Enum)]
pub enum JpegOutcome {
    /// A JPEG of exactly the image's pixels; `encoder` names it for the record.
    Encoded { jpeg: Vec<u8>, encoder: String },
    /// Not encoded (camera closed, size not reprocessable, timeout, …): the core encodes in
    /// software and the record keeps `reason`.
    Declined { reason: String },
}

/// A JPEG encoder outside the core: the camera's hardware encoder, implemented in Kotlin over YUV
/// reprocessing (ADR-0041). Called on the develop thread; may block until the JPEG is back.
#[uniffi::export(with_foreign)]
pub trait JpegEncoder: Send + Sync {
    /// Why a `width` × `height` photo would not be encoded now (camera closed, size it cannot
    /// reprocess, …), or None: asked before the pixels are converted.
    fn declines(&self, width: u32, height: u32) -> Option<String>;
    /// Encodes `image` at `quality` (1–100).
    fn encode(&self, image: YuvImage, quality: u8) -> JpegOutcome;
    /// Debug comparison (docs/tests/hardware-jpeg.md): also encode in software and hand both
    /// JPEGs to [`Self::compared`]. Off in normal use.
    fn compare(&self) -> bool;
    /// The encoder's bitstream for this photo (`hardware`, APPn segments dropped) and the
    /// software encoder's JPEG of the same pixels, with the software encode's time.
    fn compared(&self, hardware: Vec<u8>, software: Vec<u8>, software_ms: f64);
}

/// 8-bit RGBA (alpha ignored) to planar YUV 4:2:0 with JFIF's full-range BT.601 coefficients in
/// 16-bit fixed point; chroma is the mean of each 2 × 2 block (edge blocks of odd sizes average
/// what they have), rounded.
pub fn rgba_to_yuv420(rgba: &[[u8; 4]], width: usize, height: usize) -> YuvImage {
    assert_eq!(rgba.len(), width * height, "RGBA size");
    let (cw, ch) = (width.div_ceil(2), height.div_ceil(2));
    let mut y = vec![0u8; width * height];
    let mut u = vec![0u8; cw * ch];
    let mut v = vec![0u8; cw * ch];
    if width == 0 || height == 0 {
        return YuvImage {
            width: width as u32,
            height: height as u32,
            y,
            u,
            v,
        };
    }
    y.par_chunks_mut(width * 2)
        .zip(u.par_chunks_mut(cw).zip(v.par_chunks_mut(cw)))
        .enumerate()
        .for_each(|(cy, (ys, (us, vs)))| {
            let rows = ys.len() / width;
            for (dy, yrow) in ys.chunks_mut(width).enumerate() {
                let src = &rgba[(cy * 2 + dy) * width..][..width];
                for (out, &[r, g, b, _]) in yrow.iter_mut().zip(src) {
                    let (r, g, b) = (i32::from(r), i32::from(g), i32::from(b));
                    *out = ((19595 * r + 38470 * g + 7471 * b + 32768) >> 16) as u8;
                }
            }
            for cx in 0..cw {
                let cols = if cx * 2 + 1 < width { 2 } else { 1 };
                let (mut cb, mut cr) = (0i64, 0i64);
                for dy in 0..rows {
                    let row = &rgba[(cy * 2 + dy) * width..][..width];
                    for &[r, g, b, _] in &row[cx * 2..cx * 2 + cols] {
                        let (r, g, b) = (i64::from(r), i64::from(g), i64::from(b));
                        cb += -11059 * r - 21709 * g + 32768 * b;
                        cr += 32768 * r - 27439 * g - 5329 * b;
                    }
                }
                let n = (rows * cols) as i64;
                // Mean over the block, then offset by 128, rounding half up (both stay in 0..=255).
                let finish = |sum: i64| -> u8 {
                    let scaled = sum + n * (128 << 16);
                    ((scaled + n * 32768) / (n << 16)).clamp(0, 255) as u8
                };
                us[cx] = finish(cb);
                vs[cx] = finish(cr);
            }
        });
    YuvImage {
        width: width as u32,
        height: height as u32,
        y,
        u,
        v,
    }
}

/// The JPEG's bitstream without its APPn and COM segments (EXIF, JFIF, thumbnails, vendor data)
/// and without anything after its end marker; `None` if `jpeg` is not a well-formed JPEG up to its
/// first scan.
pub fn bare_jpeg(jpeg: &[u8]) -> Option<Vec<u8>> {
    if jpeg.len() < 4 || jpeg[..2] != [0xFF, 0xD8] {
        return None;
    }
    let mut out = Vec::with_capacity(jpeg.len());
    out.extend_from_slice(&[0xFF, 0xD8]);
    let mut at = 2;
    loop {
        if at + 4 > jpeg.len() || jpeg[at] != 0xFF {
            return None;
        }
        let marker = jpeg[at + 1];
        if marker == 0xFF {
            // Fill byte before a marker.
            at += 1;
            continue;
        }
        if marker == 0xDA {
            // Start of scan: the image runs to its end marker, the first FF D9 after it
            // (entropy-coded data stuffs every FF; anything after, such as a second image, goes).
            let end = at + jpeg[at..].windows(2).position(|w| w == [0xFF, 0xD9])? + 2;
            out.extend_from_slice(&jpeg[at..end]);
            return Some(out);
        }
        let len = usize::from(u16::from_be_bytes([jpeg[at + 2], jpeg[at + 3]]));
        let next = at + 2 + len;
        if len < 2 || next > jpeg.len() {
            return None;
        }
        let app_or_comment = (0xE0..=0xEF).contains(&marker) || marker == 0xFE;
        if !app_or_comment {
            out.extend_from_slice(&jpeg[at..next]);
        }
        at = next;
    }
}

/// The photo's pixels through `encoder`: its bitstream and name, or why it was not used. `ms`
/// gets the conversion's and the encoder's times for the record.
pub fn encode(
    encoder: &dyn JpegEncoder,
    rgba: &[[u8; 4]],
    width: usize,
    height: usize,
    quality: u8,
    ms: &mut serde_json::Map<String, serde_json::Value>,
) -> Result<(Vec<u8>, String), String> {
    if let Some(reason) = encoder.declines(width as u32, height as u32) {
        return Err(reason);
    }
    let started = std::time::Instant::now();
    let yuv = rgba_to_yuv420(rgba, width, height);
    ms.insert("yuv_ms".into(), round_ms(started.elapsed()).into());
    let encoding = std::time::Instant::now();
    let outcome = encoder.encode(yuv, quality);
    ms.insert("encoder_ms".into(), round_ms(encoding.elapsed()).into());
    match outcome {
        JpegOutcome::Encoded { jpeg, encoder } => bare_jpeg(&jpeg)
            .map(|bare| (bare, encoder))
            .ok_or_else(|| "the encoder's output is not a JPEG".to_string()),
        JpegOutcome::Declined { reason } => Err(reason),
    }
}

fn round_ms(d: std::time::Duration) -> f64 {
    (d.as_secs_f64() * 1e4).round() / 10.0
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn grey_white_and_primaries_convert_like_jfif() {
        let px = |r, g, b| [r, g, b, 255];
        // 2 × 2 blocks of one colour each: white, black, red, blue (4 × 4 image).
        let colours = [px(255, 255, 255), px(0, 0, 0), px(255, 0, 0), px(0, 0, 255)];
        let rgba: Vec<[u8; 4]> = (0..16)
            .map(|i| colours[(i / 8) * 2 + (i % 4) / 2])
            .collect();
        let yuv = rgba_to_yuv420(&rgba, 4, 4);
        assert_eq!((yuv.y.len(), yuv.u.len(), yuv.v.len()), (16, 4, 4));
        assert_eq!([yuv.y[0], yuv.y[2], yuv.y[8], yuv.y[10]], [255, 0, 76, 29]);
        // JFIF: Cb = 128 + 0.5 B − 0.1687 R − 0.3313 G, Cr = 128 + 0.5 R − 0.4187 G − 0.0813 B.
        assert_eq!(yuv.u, vec![128, 128, 85, 255]);
        assert_eq!(yuv.v, vec![128, 128, 255, 107]);
    }

    #[test]
    fn chroma_is_the_block_mean_and_odd_edges_keep_their_pixels() {
        // 3 × 3: the right column and bottom row are edge blocks of 2 and 1 pixels.
        let rgba: Vec<[u8; 4]> = (0..9)
            .map(|i| {
                if i % 3 == 2 {
                    [0, 0, 255, 0]
                } else {
                    [0, 0, 0, 0]
                }
            })
            .collect();
        let yuv = rgba_to_yuv420(&rgba, 3, 3);
        assert_eq!((yuv.u.len(), yuv.v.len()), (4, 4));
        // Black blocks stay neutral; the blue column's Cb is 128 + 127.5 → 255 (rounded half up).
        assert_eq!(yuv.u, vec![128, 255, 128, 255]);
        assert_eq!(yuv.y, vec![0, 0, 29, 0, 0, 29, 0, 0, 29]);
    }

    #[test]
    fn half_blue_block_rounds_like_the_mean() {
        // One blue pixel in a 2 × 2 block: Cb = 128 + 127.5 / 4 = 159.875 → 160.
        let mut rgba = vec![[0, 0, 0, 255]; 4];
        rgba[0] = [0, 0, 255, 255];
        let yuv = rgba_to_yuv420(&rgba, 2, 2);
        assert_eq!(yuv.u, vec![160]);
    }

    fn sample_jpeg() -> Vec<u8> {
        let img = image::RgbImage::from_pixel(16, 8, image::Rgb([200, 100, 50]));
        let mut out = Vec::new();
        img.write_to(
            &mut std::io::Cursor::new(&mut out),
            image::ImageFormat::Jpeg,
        )
        .unwrap();
        out
    }

    #[test]
    fn bare_jpeg_drops_app_segments_and_trailing_bytes() {
        let plain = sample_jpeg();
        // A camera's JPEG: an EXIF APP1 and a comment after SOI, padding after EOI.
        let mut camera = vec![0xFF, 0xD8];
        camera.extend_from_slice(&[0xFF, 0xE1, 0x00, 0x08, b'E', b'x', b'i', b'f', 0, 0]);
        camera.extend_from_slice(&[0xFF, 0xFE, 0x00, 0x04, b'h', b'i']);
        camera.extend_from_slice(&plain[2..]);
        camera.extend_from_slice(&[0; 64]);
        let bare = bare_jpeg(&camera).unwrap();
        assert_eq!(bare, bare_jpeg(&plain).unwrap());
        assert_eq!(&bare[bare.len() - 2..], &[0xFF, 0xD9]);
        assert!(!bare.windows(4).any(|w| w == b"Exif"));
        let decoded = image::load_from_memory(&bare).unwrap();
        assert_eq!((decoded.width(), decoded.height()), (16, 8));
        assert_eq!(bare_jpeg(b"not a jpeg"), None);
        assert_eq!(bare_jpeg(&camera[..20]), None);
    }
}
