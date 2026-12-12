// SPDX-License-Identifier: Apache-2.0
//! Mask-guided finishing (skin-aware exposure) and sharpening.
//!
//! Masks are small planes (the segmenter's 256 × 256) that cover the whole image in the sensor's
//! orientation; they are sampled bilinearly, so their edges stay soft at full size. Nothing here
//! smooths skin: the merge is the only denoise, and faces are sharpened like the rest (#34).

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
    sharpen_with(img, None);
}

/// The Gaussian taps of the sharpening blur, normalised.
fn sharpen_kernel() -> Vec<f32> {
    let r = ((3.0 * SHARPEN_SIGMA).ceil() as usize).max(1);
    let k: Vec<f32> = (0..=2 * r)
        .map(|i| (-((i as f32 - r as f32).powi(2)) / (2.0 * SHARPEN_SIGMA * SHARPEN_SIGMA)).exp())
        .collect();
    let norm: f32 = k.iter().sum();
    k.into_iter().map(|v| v / norm).collect()
}

/// The sharpening's first pass for one row: the horizontal blur of its luma into `out` (zeroed,
/// as long as the row). A pass that already has the row in cache (look) runs it there (#93).
pub struct SharpenRows {
    k: Vec<f32>,
}

impl Default for SharpenRows {
    fn default() -> Self {
        Self {
            k: sharpen_kernel(),
        }
    }
}

impl SharpenRows {
    pub fn row(&self, px: &[[u16; 3]], out: &mut [f32]) {
        let (w, r) = (px.len(), self.k.len() / 2);
        // The row's luma, padded by r clamped samples at each end. Each tap is multiply-adds over
        // a contiguous run, which vectorise.
        let padded: Vec<f32> = (0..w + 2 * r)
            .map(|i| luma(px[i.saturating_sub(r).min(w - 1)].map(f32::from)))
            .collect();
        for (j, kj) in self.k.iter().enumerate() {
            for (o, v) in out.iter_mut().zip(&padded[j..j + w]) {
                *o += kj * v;
            }
        }
    }
}

/// [`sharpen`], given the horizontal pass ([`SharpenRows`] over every row) if it was already done.
pub fn sharpen_with(img: &mut Rgb16Image, horiz: Option<Vec<f32>>) {
    let (w, h) = (img.width, img.height);
    if w < 3 || h < 3 {
        return;
    }
    let k = sharpen_kernel();
    let r = k.len() / 2;
    // One full-size buffer only (memory traffic is the cost on the phone): the horizontal blur
    // of the luma.
    let horiz = horiz.filter(|b| b.len() == w * h).unwrap_or_else(|| {
        let rows = SharpenRows::default();
        let mut b = vec![0.0f32; w * h];
        b.par_chunks_mut(w)
            .zip(img.data.par_chunks(w))
            .for_each(|(out, px)| rows.row(px, out));
        b
    });
    // Vertical blur of one row at a time, applied to that row straight away.
    img.data.par_chunks_mut(w).enumerate().for_each(|(yy, px)| {
        let mut blurred = vec![0.0f32; w];
        for (j, kj) in k.iter().enumerate() {
            let sy = (yy + j).saturating_sub(r).min(h - 1);
            for (o, v) in blurred.iter_mut().zip(&horiz[sy * w..(sy + 1) * w]) {
                *o += kj * v;
            }
        }
        for (p, b) in px.iter_mut().zip(&blurred) {
            let diff = luma(p.map(f32::from)) - b;
            let d = SHARPEN * diff.signum() * (diff.abs() - SHARPEN_CORING).max(0.0);
            *p = p.map(|c| (f32::from(c) + d).round().clamp(0.0, 65535.0) as u16);
        }
    });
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
