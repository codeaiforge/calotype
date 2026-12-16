// SPDX-License-Identifier: Apache-2.0
//! Mask-guided finishing (skin-aware exposure) and sharpening.
//!
//! Masks are small planes (the segmenter's 256 × 256) that cover the whole image in the sensor's
//! orientation; they are sampled bilinearly, so their edges stay soft at full size. Nothing here
//! smooths skin: the merge is the only luma denoise (dim scenes also get colour-only cleanup,
//! [`crate::chroma`]), and faces are sharpened like the rest (#34).

use calotype_image::{Plane, Rgb16Image, RgbF32Image};
use rayon::prelude::*;

use crate::{Colour, luma};

/// Skin below this linear luminance (after the global gain) is lifted towards it: about L* 41
/// (8-bit sRGB ~97), a face left in shadow or beside a lamp. Raised from 0.08 in #60: real faces
/// indoors came out at ~77 against ~117 for stock. Kept below mid-grey so the darkest skin tones
/// are not brightened beyond their real tone.
const SKIN_FLOOR: f32 = 0.12;
/// At most one stop of extra exposure on skin.
const MAX_BOOST: f32 = 2.0;
/// Below this share of the frame, skin is too small to judge exposure by.
const MIN_COVERAGE: f32 = 0.005;
/// Mean probability of the pixels called skin; below it the mask is uncertain (the segmenter is
/// weakest on Monk skin tones 9–10) and exposure stays global.
const MIN_CONFIDENCE: f32 = 0.75;

/// Unsharp mask on sRGB luma: strength and Gaussian σ in pixels. Tuned on the indoor face test
/// (#34, docs/tests/face-test.md): σ 2.5 or strength 3 start to look gritty.
pub const SHARPEN: f32 = 2.0;
pub const SHARPEN_SIGMA: f32 = 1.5;
/// Coring: luma differences below this (16-bit; about 1.5 of 255 levels) are grain, not detail,
/// and are left alone, so sharpening does not amplify the noise the merge left.
pub const SHARPEN_CORING: f32 = 385.0;
/// Sharpening darkens a pixel by at most this share of its luma: in a lifted dim shadow the
/// undershoot beside an edge outweighs the pixel, and clipped every channel to black (#122).
pub const SHARPEN_MAX_DARKEN: f32 = 0.5;
/// On skin (#128), luma differences below this (16-bit; about 3 of 255 levels) are texture —
/// pores, fine lines — and are not raised.
pub const SKIN_TEXTURE: f32 = 770.0;
/// On skin, differences above this (about 6 of 255 levels) are detail — lashes, brows, the iris,
/// glasses rims — sharpened as anywhere else; between the two, a smooth ramp. Measured on a
/// lamp-lit 12-frame selfie: texture −34 % on the cheek, −30 % on the forehead; eyes −7 %, brows
/// −13 %. A boost above 1 on detail doubled the isolated dark specks (noise passes as detail in
/// dim light), so there is none.
pub const SKIN_DETAIL: f32 = 1540.0;

/// Bilinear sample of `p`, which covers a `w` × `h` image, at that image's pixel (x, y).
#[inline]
pub fn sample(p: &Plane<f32>, x: usize, y: usize, w: usize, h: usize) -> f32 {
    let (x0, x1, ax) = tap(x, w, p.width);
    let (y0, y1, ay) = tap(y, h, p.height);
    let row = |y| p.get(x0, y) * (1.0 - ax) + p.get(x1, y) * ax;
    row(y0) * (1.0 - ay) + row(y1) * ay
}

/// Image pixel `i` of `n` on a plane axis `size` long: the two plane samples and the weight of
/// the second.
#[inline]
fn tap(i: usize, n: usize, size: usize) -> (usize, usize, f32) {
    let f = ((i as f32 + 0.5) * size as f32 / n as f32 - 0.5).clamp(0.0, (size - 1) as f32);
    let i0 = f as usize;
    (i0, (i0 + 1).min(size - 1), f - i0 as f32)
}

/// [`sample`] with each column's and row's taps worked out once: the same arithmetic, so the same
/// values bit for bit, without the divisions per pixel (#93).
pub struct Sampler {
    cols: Vec<(usize, usize, f32)>,
    rows: Vec<(usize, usize, f32)>,
}

impl Sampler {
    /// For a plane `plane_w` × `plane_h` covering a `w` × `h` image.
    pub fn new(plane_w: usize, plane_h: usize, w: usize, h: usize) -> Self {
        Self {
            cols: (0..w).map(|x| tap(x, w, plane_w)).collect(),
            rows: (0..h).map(|y| tap(y, h, plane_h)).collect(),
        }
    }

    /// For `p`, covering a `w` × `h` image.
    pub fn of(p: &Plane<f32>, w: usize, h: usize) -> Self {
        Self::new(p.width, p.height, w, h)
    }

    /// [`sample`] of `p` (the size given to [`Self::new`]) at image pixel (x, y).
    #[inline]
    pub fn at(&self, p: &Plane<f32>, x: usize, y: usize) -> f32 {
        let ((x0, x1, ax), (y0, y1, ay)) = (self.cols[x], self.rows[y]);
        let row = |y| p.get(x0, y) * (1.0 - ax) + p.get(x1, y) * ax;
        row(y0) * (1.0 - ay) + row(y1) * ay
    }
}

/// [`Sampler`] for whole image rows, with each row of the plane interpolated across the image's
/// width once, up front: a row of samples is then two contiguous rows blended, which vectorises,
/// instead of a gather of four plane values per pixel (#93). The same arithmetic in the same
/// order as [`Sampler::at`], so the same values bit for bit.
pub struct WideSampler {
    /// Plane row `py`, interpolated at every image column: `w` values per plane row.
    across: Vec<f32>,
    rows: Vec<(usize, usize, f32)>,
    w: usize,
}

impl WideSampler {
    /// For `p`, covering a `w` × `h` image.
    pub fn new(p: &Plane<f32>, w: usize, h: usize) -> Self {
        let s = Sampler::of(p, w, h);
        let mut across = vec![0.0f32; p.height * w];
        across.par_chunks_mut(w).enumerate().for_each(|(py, out)| {
            for (o, &(x0, x1, ax)) in out.iter_mut().zip(&s.cols) {
                *o = p.get(x0, py) * (1.0 - ax) + p.get(x1, py) * ax;
            }
        });
        Self {
            across,
            rows: s.rows,
            w,
        }
    }

    /// Row `y` of the samples, into `out` (`w` long).
    pub fn row(&self, y: usize, out: &mut [f32]) {
        let (y0, y1, ay) = self.rows[y];
        let w = self.w;
        let (a, b) = (&self.across[y0 * w..][..w], &self.across[y1 * w..][..w]);
        for ((o, u), v) in out.iter_mut().zip(a).zip(b) {
            *o = u * (1.0 - ay) + v * ay;
        }
    }
}

/// [`sample`] for whole rows: the column weights are computed once per image and each small
/// plane row is interpolated once per image row, so a pixel costs two multiply-adds.
pub struct RowSampler {
    /// For each image column: the two plane columns and the weight of the second.
    cols: Vec<(u32, u32, f32)>,
    w: usize,
    h: usize,
}

impl RowSampler {
    /// For planes `plane_w` wide covering a `w` × `h` image.
    pub fn new(plane_w: usize, w: usize, h: usize) -> Self {
        let cols = (0..w)
            .map(|x| {
                let f = ((x as f32 + 0.5) * plane_w as f32 / w as f32 - 0.5)
                    .clamp(0.0, (plane_w - 1) as f32);
                let x0 = f as usize;
                (x0 as u32, (x0 + 1).min(plane_w - 1) as u32, f - x0 as f32)
            })
            .collect();
        Self { cols, w, h }
    }

    /// Row `y` of the image, sampled vertically from `p` into `out` (`p.width` long).
    pub fn row(&self, p: &Plane<f32>, y: usize, out: &mut Vec<f32>) {
        let f = ((y as f32 + 0.5) * p.height as f32 / self.h as f32 - 0.5)
            .clamp(0.0, (p.height - 1) as f32);
        let y0 = f as usize;
        let y1 = (y0 + 1).min(p.height - 1);
        let a = f - y0 as f32;
        let (r0, r1) = (
            &p.data[y0 * p.width..(y0 + 1) * p.width],
            &p.data[y1 * p.width..(y1 + 1) * p.width],
        );
        out.clear();
        out.extend(r0.iter().zip(r1).map(|(u, v)| u + (v - u) * a));
    }

    /// The value at image column `x` of a row made by [`Self::row`].
    #[inline]
    pub fn at(&self, row: &[f32], x: usize) -> f32 {
        let (x0, x1, a) = self.cols[x];
        let (u, v) = (row[x0 as usize], row[x1 as usize]);
        u + (v - u) * a
    }

    pub fn width(&self) -> usize {
        self.w
    }
}

/// The extra exposure for skin, or why there is none.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct SkinExposure {
    /// Gain on top of the global one where the weight mask is 1; 1.0 = no change.
    pub boost: f32,
    /// Share of the frame that is skin (probability > 0.5).
    pub coverage: f32,
    /// Mean probability over those pixels.
    pub confidence: f32,
    /// `None` when the boost applies; otherwise why exposure stays global.
    pub fallback: Option<&'static str>,
}

/// Measures skin in every 7th pixel (as [`crate::tone_gain`]) and decides the skin boost.
pub fn skin_exposure(
    img: &RgbF32Image,
    colour: &Colour,
    gain: f32,
    skin: &Plane<f32>,
) -> SkinExposure {
    let (w, h) = (img.width, img.height);
    let found: Vec<(f32, f32)> = img
        .data
        .par_iter()
        .enumerate()
        .step_by(7)
        .filter_map(|(i, p)| {
            let s = sample(skin, i % w, i / w, w, h);
            (s > 0.5).then(|| (luma(colour.apply(p)) * gain, s))
        })
        .collect();
    let total = img.data.len().div_ceil(7).max(1);
    let coverage = found.len() as f32 / total as f32;
    let confidence = found.iter().fold(0.0, |a, f| a + f.1) / found.len().max(1) as f32;
    let global = |why| SkinExposure {
        boost: 1.0,
        coverage,
        confidence,
        fallback: Some(why),
    };
    if coverage < MIN_COVERAGE {
        return global("too little skin");
    }
    if confidence < MIN_CONFIDENCE {
        return global("mask uncertain");
    }
    let mut ys: Vec<f32> = found.into_iter().map(|f| f.0).collect();
    let mid = ys.len() / 2;
    let median = *ys.select_nth_unstable_by(mid, f32::total_cmp).1;
    SkinExposure {
        boost: (SKIN_FLOOR / median.max(1e-6)).clamp(1.0, MAX_BOOST),
        coverage,
        confidence,
        fallback: None,
    }
}

/// Where the skin boost applies: 0 below probability 0.5, 1 from 0.9 (smoothstep between), so
/// uncertain pixels keep the global exposure.
pub fn skin_weight(skin: &Plane<f32>) -> Plane<f32> {
    skin.map(|p| {
        let t = ((p - 0.5) / 0.4).clamp(0.0, 1.0);
        t * t * (3.0 - 2.0 * t)
    })
}

/// Box blur of a small plane, so masks fade over many pixels at full size (no halos).
pub fn blur(p: &Plane<f32>, radius: usize) -> Plane<f32> {
    let (w, h) = (p.width, p.height);
    let data = (0..w * h)
        .map(|i| {
            let (x, y) = (i % w, i / w);
            let (xs, ys) = (
                x.saturating_sub(radius)..=(x + radius).min(w - 1),
                y.saturating_sub(radius)..=(y + radius).min(h - 1),
            );
            let n = xs.clone().count() * ys.clone().count();
            ys.flat_map(|yy| xs.clone().map(move |xx| (xx, yy)))
                .map(|(xx, yy)| p.get(xx, yy))
                .sum::<f32>()
                / n as f32
        })
        .collect();
    Plane::from_vec(w, h, data)
}

/// Unsharp mask on sRGB luma, in place: each channel moves by `SHARPEN × core(Y − gaussian_σ(Y))`,
/// where `core` shrinks the difference towards 0 by [`SHARPEN_CORING`]. The same everywhere,
/// faces included.
pub fn sharpen(img: &mut Rgb16Image) {
    *img = sharpen_into(img, [0; 3], &[], None, |p| p);
}

/// [`sharpen`], each sharpened pixel written to a new image through `store` (16-bit as it is, or
/// the 8 bits a JPEG takes, #93). Bands of [`BAND_ROWS`] rows run in parallel; in each, the
/// rows' luma is blurred across as they come, kept in a ring as tall as the blur, and a row is
/// sharpened as soon as the rows below it are in. The blurred luma never exists at full size, and
/// the image is read once. Each plane of `strength` (any size, stretched over the image) scales
/// the sharpening at each pixel by its value, and they multiply: the portrait's mask leaves the
/// background unsharpened; none sharpens everywhere alike. `skin` (a probability plane, any
/// size) gates the sharpening by contrast where it is high: faint texture left, strong detail
/// sharpened as elsewhere (see [`SKIN_TEXTURE`], #128).
pub fn sharpen_into<P: Copy + Send + Sync>(
    img: &Rgb16Image,
    fill: P,
    strength: &[&Plane<f32>],
    skin: Option<&Plane<f32>>,
    store: impl Fn([u16; 3]) -> P + Sync,
) -> Plane<P> {
    let (w, h) = (img.width, img.height);
    if w < 3 || h < 3 {
        // Too small to sharpen.
        return img.map(store);
    }
    let k = sharpen_kernel();
    let r = k.len() / 2;
    let n = 2 * r + 1;
    let strength: Vec<_> = strength
        .iter()
        .map(|m| (*m, Sampler::of(m, w, h)))
        .collect();
    let skin = skin.map(|m| (m, Sampler::of(m, w, h)));
    let mut out = Plane::new(w, h, fill);
    out.data
        .par_chunks_mut(w * BAND_ROWS)
        .enumerate()
        // The horizontal blur of row y lives in slot y % n of the ring; the scratch rows are
        // allocated once per worker, not per band.
        .for_each_init(
            || {
                (
                    vec![0.0f32; w * n],
                    vec![0.0f32; w + 2 * r],
                    vec![0.0f32; w],
                )
            },
            |(horiz, padded, blurred), (band, dst)| {
                let y0 = band * BAND_ROWS;
                let y1 = (y0 + BAND_ROWS).min(h);
                let (lo, hi) = (y0.saturating_sub(r), (y1 + r).min(h));
                for y in lo..hi + r {
                    if y < hi {
                        let s = y % n;
                        let row = &img.data[y * w..(y + 1) * w];
                        blur_row(&k, row, padded, &mut horiz[s * w..(s + 1) * w]);
                    }
                    // Row c has every row its blur needs (y = c + r, or the last row of the image).
                    let Some(c) = y.checked_sub(r).filter(|c| (y0..y1).contains(c)) else {
                        continue;
                    };
                    blur_column(&k, c, h, |sy| &horiz[sy % n * w..][..w], blurred);
                    let row = &img.data[c * w..(c + 1) * w];
                    let o = &mut dst[(c - y0) * w..(c - y0 + 1) * w];
                    for (x, ((o, p), b)) in o.iter_mut().zip(row).zip(blurred.iter()).enumerate() {
                        let amount: f32 = strength.iter().map(|(m, s)| s.at(m, x, c)).product();
                        let skin = skin.as_ref().map_or(0.0, |(m, s)| s.at(m, x, c));
                        *o = store(sharpened(*p, *b, amount, skin));
                    }
                }
            },
        );
    out
}

/// Rows per band of [`sharpen_into`]. Each band also blurs the luma of the blur radius (5 rows)
/// above and below it, which the bands next to it blur too: 64 rows keep that extra work small
/// and leave ~47 bands for a 12 MP photo, enough to keep the phone's two fast and six slow cores
/// busy to the end.
pub const BAND_ROWS: usize = 64;

/// The Gaussian taps of the sharpening blur, normalised.
fn sharpen_kernel() -> Vec<f32> {
    let r = ((3.0 * SHARPEN_SIGMA).ceil() as usize).max(1);
    let k: Vec<f32> = (0..=2 * r)
        .map(|i| (-((i as f32 - r as f32).powi(2)) / (2.0 * SHARPEN_SIGMA * SHARPEN_SIGMA)).exp())
        .collect();
    let norm: f32 = k.iter().sum();
    k.into_iter().map(|v| v / norm).collect()
}

/// The horizontal blur (taps `k`) of the luma of one row `px` into `out` (as long as the row).
/// `padded` is scratch, `px.len() + k.len() - 1` long: the luma with the end samples repeated.
/// Each tap is multiply-adds over a contiguous run, which vectorise.
fn blur_row(k: &[f32], px: &[[u16; 3]], padded: &mut [f32], out: &mut [f32]) {
    let (w, r) = (px.len(), k.len() / 2);
    for (o, p) in padded[r..r + w].iter_mut().zip(px) {
        *o = luma(p.map(f32::from));
    }
    let (first, last) = (padded[r], padded[r + w - 1]);
    padded[..r].fill(first);
    padded[r + w..].fill(last);
    out.fill(0.0);
    for (j, kj) in k.iter().enumerate() {
        for (o, v) in out.iter_mut().zip(&padded[j..j + w]) {
            *o += kj * v;
        }
    }
}

/// The vertical blur (taps `k`) at row `y` of an image `h` rows tall, whose horizontally blurred
/// rows `row` gives (edges clamped), into `out`.
#[inline]
fn blur_column<'a>(
    k: &[f32],
    y: usize,
    h: usize,
    row: impl Fn(usize) -> &'a [f32],
    out: &mut [f32],
) {
    let r = k.len() / 2;
    out.fill(0.0);
    for (j, kj) in k.iter().enumerate() {
        let sy = (y + j).saturating_sub(r).min(h - 1);
        for (o, v) in out.iter_mut().zip(row(sy)) {
            *o += kj * v;
        }
    }
}

/// Pixel `p` sharpened by `amount` (0..=1) of the usual strength, given the blurred luma `b`
/// around it.
#[inline]
fn sharpened(p: [u16; 3], b: f32, amount: f32, skin: f32) -> [u16; 3] {
    let l = luma(p.map(f32::from));
    let diff = l - b;
    let t = ((diff.abs() - SKIN_TEXTURE) / (SKIN_DETAIL - SKIN_TEXTURE)).clamp(0.0, 1.0);
    let gate = 1.0 - skin * (1.0 - t * t * (3.0 - 2.0 * t));
    let d = (SHARPEN * amount * gate * diff.signum() * (diff.abs() - SHARPEN_CORING).max(0.0))
        .max(-SHARPEN_MAX_DARKEN * l);
    p.map(|c| (f32::from(c) + d).round().clamp(0.0, 65535.0) as u16)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// An sRGB camera (its ColorMatrix is XYZ → sRGB), so colour is the identity.
    fn identity_colour() -> Colour {
        Colour::new([1.0; 3], &crate::mat_inv(&crate::SRGB_TO_XYZ).unwrap())
    }

    #[test]
    fn sampling_a_constant_plane_is_constant_and_corners_hit_corners() {
        let p = Plane::from_vec(2, 2, vec![0.0, 1.0, 2.0, 3.0]);
        assert_eq!(sample(&p, 0, 0, 100, 50), 0.0);
        assert_eq!(sample(&p, 99, 49, 100, 50), 3.0);
        assert_eq!(sample(&Plane::new(4, 4, 0.7), 13, 2, 40, 30), 0.7);
    }

    #[test]
    fn dark_confident_skin_is_lifted_and_uncertain_skin_is_not() {
        let img = Plane::new(64, 64, [0.02f32; 3]);
        let colour = identity_colour();
        let sure = skin_exposure(&img, &colour, 1.0, &Plane::new(8, 8, 0.95));
        assert_eq!(sure.fallback, None);
        assert!((sure.boost - MAX_BOOST).abs() < 1e-6, "{sure:?}");
        let unsure = skin_exposure(&img, &colour, 1.0, &Plane::new(8, 8, 0.6));
        assert_eq!(
            (unsure.boost, unsure.fallback),
            (1.0, Some("mask uncertain"))
        );
        let none = skin_exposure(&img, &colour, 1.0, &Plane::new(8, 8, 0.1));
        assert_eq!(none.fallback, Some("too little skin"));
    }

    #[test]
    fn well_exposed_skin_keeps_its_tone() {
        let img = Plane::new(64, 64, [0.15f32; 3]);
        let e = skin_exposure(&img, &identity_colour(), 1.0, &Plane::new(8, 8, 0.95));
        assert_eq!(e.boost, 1.0);
    }

    /// #122: in a lifted dim shadow the undershoot beside a bright edge is larger than the
    /// pixel itself; subtracted from every channel it clipped them to 0, a black speck on
    /// eyebrows and glasses frames. Sharpening darkens a pixel by at most half.
    #[test]
    fn sharpen_never_turns_a_dark_pixel_black() {
        let mut img = Plane::new(16, 16, [40000u16; 3]);
        img.set(8, 8, [3000, 2000, 1500]);
        sharpen(&mut img);
        let p = img.get(8, 8);
        assert!(p.iter().all(|&c| c > 0), "{p:?}");
        assert!(
            luma(p.map(f32::from)) >= 0.5 * luma([3000.0, 2000.0, 1500.0]) - 1.0,
            "{p:?}"
        );
    }

    /// #128: the strength planes multiply: one at zero anywhere leaves that pixel as it was.
    #[test]
    fn sharpen_strength_is_the_product_of_the_planes() {
        let edge = Plane::from_vec(
            16,
            16,
            (0..256)
                .map(|i| {
                    if i % 16 < 8 {
                        [20000u16; 3]
                    } else {
                        [40000; 3]
                    }
                })
                .collect(),
        );
        let half = Plane::new(4, 4, 0.5f32);
        let mut off = Plane::new(4, 4, 1.0f32);
        off.data[..8].fill(0.0); // the top half of the image
        let full = sharpen_into(&edge, [0; 3], &[], None, |p| p);
        let both = sharpen_into(&edge, [0; 3], &[&half, &off], None, |p| p);
        assert_eq!(both.get(8, 2), edge.get(8, 2), "top: not sharpened");
        let (f, b) = (full.get(8, 12)[1] - 40000, both.get(8, 12)[1] - 40000);
        assert!(
            b > 0 && b.abs_diff(f / 2) <= 2,
            "bottom: half the overshoot, {b} vs {f}"
        );
    }

    /// #128: on skin, faint texture (pores, fine lines) is not raised and strong detail (lashes,
    /// brows, glasses rims) is sharpened as it is elsewhere.
    #[test]
    fn on_skin_faint_texture_is_left_and_strong_detail_sharpened_more() {
        let stripes = |lo: u16, hi: u16| {
            Plane::from_vec(
                16,
                16,
                (0..256)
                    .map(|i| [if i % 16 < 8 { lo } else { hi }; 3])
                    .collect(),
            )
        };
        let skin = Plane::new(2, 2, 1.0f32);
        // A faint step (~6 of 255 levels): sharpened off skin, left as it is on skin.
        let faint = stripes(30000, 31500);
        assert!(sharpen_into(&faint, [0; 3], &[], None, |p| p) != faint);
        assert!(sharpen_into(&faint, [0; 3], &[], Some(&skin), |p| p) == faint);
        // A strong edge: the same overshoot on skin.
        let strong = stripes(20000, 40000);
        let off = sharpen_into(&strong, [0; 3], &[], None, |p| p).get(8, 8)[1];
        let on = sharpen_into(&strong, [0; 3], &[], Some(&skin), |p| p).get(8, 8)[1];
        assert!(off > 40000 && on == off, "{on} vs {off}");
    }

    #[test]
    fn sharpen_leaves_flat_areas_and_overshoots_edges() {
        let mut flat = Plane::new(16, 16, [30000u16; 3]);
        sharpen(&mut flat);
        assert!(flat.data.iter().all(|p| *p == [30000; 3]));

        let mut edge = Plane::from_vec(
            16,
            16,
            (0..256)
                .map(|i| {
                    if i % 16 < 8 {
                        [20000u16; 3]
                    } else {
                        [40000; 3]
                    }
                })
                .collect(),
        );
        sharpen(&mut edge);
        assert!(
            edge.get(8, 8)[1] > 40000 && edge.get(7, 8)[1] < 20000,
            "edge gains contrast"
        );
        assert_eq!(
            edge.get(0, 8),
            [20000; 3],
            "far from the edge nothing moves"
        );
    }
}
