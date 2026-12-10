// SPDX-License-Identifier: Apache-2.0
//! Mask-guided finishing: skin-aware exposure and face-aware sharpening.
//!
//! Masks are small planes (the segmenter's 256 × 256) that cover the whole image in the sensor's
//! orientation; they are sampled bilinearly, so their edges stay soft at full size. Nothing here
//! smooths skin: the merge is the only denoise, and faces get gentler sharpening, not blur.

use calotype_image::{Plane, Rgb16Image, RgbF32Image};
use rayon::prelude::*;

use crate::{Colour, luma};

/// Skin below this linear luminance (after the global gain) is lifted towards it: about L* 34,
/// a face left in shadow. Properly exposed skin of any tone sits above it, so skin tone is kept.
const SKIN_FLOOR: f32 = 0.08;
/// At most one stop of extra exposure on skin.
const MAX_BOOST: f32 = 2.0;
/// Below this share of the frame, skin is too small to judge exposure by.
const MIN_COVERAGE: f32 = 0.005;
/// Mean probability of the pixels called skin; below it the mask is uncertain (the segmenter is
/// weakest on Monk skin tones 9–10) and exposure stays global.
const MIN_CONFIDENCE: f32 = 0.75;

/// Unsharp-mask amounts on sRGB luma: everywhere, and on confirmed faces.
pub const SHARPEN: f32 = 0.5;
pub const SHARPEN_FACES: f32 = 0.2;

/// Bilinear sample of `p`, which covers a `w` × `h` image, at that image's pixel (x, y).
#[inline]
pub fn sample(p: &Plane<f32>, x: usize, y: usize, w: usize, h: usize) -> f32 {
    let at = |i: usize, n: usize, size: usize| {
        ((i as f32 + 0.5) * size as f32 / n as f32 - 0.5).clamp(0.0, (size - 1) as f32)
    };
    let (fx, fy) = (at(x, w, p.width), at(y, h, p.height));
    let (x0, y0) = (fx as usize, fy as usize);
    let (x1, y1) = ((x0 + 1).min(p.width - 1), (y0 + 1).min(p.height - 1));
    let (ax, ay) = (fx - x0 as f32, fy - y0 as f32);
    let row = |y| p.get(x0, y) * (1.0 - ax) + p.get(x1, y) * ax;
    row(y0) * (1.0 - ay) + row(y1) * ay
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

/// Unsharp mask on sRGB luma, in place: each channel moves by `amount × (Y − blur₃ₓ₃(Y))`.
/// `amount` is sampled per pixel from `faces` (0..=1): [`SHARPEN`] outside faces, down to
/// [`SHARPEN_FACES`] on them.
pub fn sharpen(img: &mut Rgb16Image, faces: Option<&Plane<f32>>) {
    let (w, h) = (img.width, img.height);
    if w < 3 || h < 3 {
        return;
    }
    let y: Vec<f32> = img
        .data
        .par_iter()
        .map(|p| luma(p.map(f32::from)))
        .collect();
    img.data
        .par_chunks_mut(w)
        .enumerate()
        .for_each(|(row, px)| {
            let (up, down) = (row.saturating_sub(1), (row + 1).min(h - 1));
            for (x, p) in px.iter_mut().enumerate() {
                let (l, r) = (x.saturating_sub(1), (x + 1).min(w - 1));
                let at = |xx: usize, yy: usize| y[yy * w + xx];
                // [1 2 1] ⊗ [1 2 1] / 16
                let blurred = (at(l, up)
                    + 2.0 * at(x, up)
                    + at(r, up)
                    + 2.0 * (at(l, row) + 2.0 * at(x, row) + at(r, row))
                    + at(l, down)
                    + 2.0 * at(x, down)
                    + at(r, down))
                    / 16.0;
                let face = faces.map_or(0.0, |f| sample(f, x, row, w, h));
                let amount = SHARPEN + (SHARPEN_FACES - SHARPEN) * face;
                let d = amount * (at(x, row) - blurred);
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
    fn sharpen_leaves_flat_areas_and_is_gentler_on_faces() {
        let mut flat = Plane::new(8, 8, [30000u16; 3]);
        sharpen(&mut flat, None);
        assert!(flat.data.iter().all(|p| *p == [30000; 3]));

        let edge = Plane::from_vec(
            8,
            8,
            (0..64)
                .map(|i| if i % 8 < 4 { [20000u16; 3] } else { [40000; 3] })
                .collect(),
        );
        let (mut open, mut face) = (edge.clone(), edge.clone());
        sharpen(&mut open, None);
        sharpen(&mut face, Some(&Plane::new(2, 2, 1.0)));
        let overshoot = |p: &Rgb16Image| p.get(4, 4)[1] - 40000;
        assert!(overshoot(&open) > overshoot(&face) && overshoot(&face) > 0);
    }
}
