// SPDX-License-Identifier: Apache-2.0
//! The HDR gain map of an Ultra HDR JPEG (#110, ADR-0034).
//!
//! The tone curve rolls highlights off above [`crate::SHOULDER`] so they fit the SDR photo. The
//! gain map keeps what it took away: per block, how much brighter the luminance was before the
//! curve than after it. An HDR screen multiplies the SDR photo by up to that much (Android
//! Ultra HDR / Adobe gain map: `HDR = (SDR + offset) × 2^G − offset`, in linear light); every
//! other viewer shows the SDR photo as it is. Below the shoulder the curve is the identity, so
//! the gain is 1 there: only highlights brighten.

use calotype_image::{Plane, Rgb16Image};
use rayon::prelude::*;

/// The gain map is 1/`SCALE` of the photo on each side (one value per 4 × 4 block).
pub const SCALE: usize = 4;
/// `offset` in `HDR = (SDR + offset) × gain − offset`, for SDR and HDR alike (libultrahdr's
/// default): keeps the ratio finite in black.
pub const OFFSET: f32 = 1.0 / 64.0;
/// The most a highlight is brightened: 3 stops. The Redmi's panel reaches 1000 nits, about 5× its
/// SDR white at typical brightness; the screen scales the boost down to what it can show.
pub const MAX_BOOST: f32 = 8.0;
/// Below this largest boost (log2, about 7 %) the photo has no highlights worth a gain map.
pub const MIN_LOG2: f32 = 0.1;

/// log2 of how much brighter `before` (linear luminance before the tone curve) is than `after`
/// (after it), with [`OFFSET`]; never below 0 (the curve never brightens).
#[inline]
pub fn log2_boost(before: f32, after: f32) -> f32 {
    ((before.max(0.0) + OFFSET) / (after.max(0.0) + OFFSET))
        .log2()
        .max(0.0)
}

/// Fills `ratios` (whole gain-map rows, `width.div_ceil(SCALE)` each) from a strip of per-pixel
/// (before, after) luminances `width` wide: each block's [`log2_boost`] of its mean luminances.
pub(crate) fn block_ratios(lum: &[[f32; 2]], width: usize, ratios: &mut [f32]) {
    let gw = width.div_ceil(SCALE);
    let rows = lum.len() / width;
    for (i, r) in ratios.iter_mut().enumerate() {
        let (by, bx) = (i / gw, i % gw);
        let (y0, y1) = ((by * SCALE).min(rows), ((by + 1) * SCALE).min(rows));
        let (x0, x1) = (bx * SCALE, ((bx + 1) * SCALE).min(width));
        let mut sum = [0.0f32; 2];
        for y in y0..y1 {
            for l in &lum[y * width + x0..y * width + x1] {
                sum[0] += l[0];
                sum[1] += l[1];
            }
        }
        let n = ((y1 - y0) * (x1 - x0)).max(1) as f32;
        *r = log2_boost(sum[0] / n, sum[1] / n);
    }
}

/// A gain map ready to encode: grey 16-bit, 0 = no boost, 65535 = `max_log2` stops.
#[derive(Clone, Debug, PartialEq)]
pub struct GainMap {
    /// The same value in all three channels, so it follows the photo through the pipeline's
    /// geometric steps (lens correction, rotation, crops) like any image.
    pub image: Rgb16Image,
    /// The largest boost in the map, log2 (the file's `GainMapMax` and `HDRCapacityMax`).
    pub max_log2: f32,
}

/// The gain map from [`crate::finish_srgb16_hdr`]'s log2 ratios, capped at [`MAX_BOOST`] and
/// normalised to its own largest boost; `None` when that is below [`MIN_LOG2`].
pub fn quantize(log2: &Plane<f32>) -> Option<GainMap> {
    let cap = MAX_BOOST.log2();
    let max_log2 = log2
        .data
        .par_iter()
        .copied()
        .reduce(|| 0.0, f32::max)
        .min(cap);
    if max_log2.is_nan() || max_log2 < MIN_LOG2 {
        return None;
    }
    let data = log2
        .data
        .par_iter()
        .map(|&v| [((v.clamp(0.0, max_log2) / max_log2) * 65535.0).round() as u16; 3])
        .collect();
    Some(GainMap {
        image: Plane::from_vec(log2.width, log2.height, data),
        max_log2,
    })
}

/// Linear `sdr` brightened by a gain-map value `encoded` (0..=1) on a screen with all the headroom
/// the map asks for: what an Ultra HDR decoder shows (for tests and measurements).
pub fn apply(sdr: f32, encoded: f32, max_log2: f32) -> f32 {
    (sdr + OFFSET) * (encoded * max_log2).exp2() - OFFSET
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Colour, SRGB_TO_XYZ, finish_srgb16_hdr, finish_srgb16_measured, mat_inv};
    use calotype_image::Plane;

    /// A grey ramp from black to 6, left to right (12 after a gain of 2: past the 8× cap).
    fn ramp(w: usize, h: usize) -> calotype_image::RgbF32Image {
        Plane::from_vec(
            w,
            h,
            (0..w * h)
                .map(|i| [(i % w) as f32 / w as f32 * 6.0; 3])
                .collect(),
        )
    }

    fn neutral() -> Colour {
        Colour::new([1.0, 1.0, 1.0], &mat_inv(&SRGB_TO_XYZ).unwrap())
    }

    #[test]
    fn the_gain_map_leaves_the_photo_bit_for_bit_and_restores_the_highlights() {
        let (w, h) = (203, 37);
        let rgb = ramp(w, h);
        let (img, small) = finish_srgb16_measured(&rgb, &neutral(), 2.0, None, None, None);
        let (hdr_img, hdr_small, ratio) =
            finish_srgb16_hdr(&rgb, &neutral(), 2.0, None, None, None);
        assert_eq!(img, hdr_img, "the SDR photo does not change");
        assert_eq!(small, hdr_small);
        assert_eq!((ratio.width, ratio.height), (51, 10));

        let map = quantize(&ratio).expect("highlights past the shoulder");
        // Up to 3 × 2 = 6 before the curve, about 0.999 after it: capped at 3 stops.
        assert!((map.max_log2 - 3.0).abs() < 1e-3, "{}", map.max_log2);
        for gx in 0..ratio.width {
            let xs = gx * SCALE..((gx + 1) * SCALE).min(w);
            let n = xs.len() as f32;
            let before = xs.clone().map(|x| rgb.get(x, 0)[0] * 2.0).sum::<f32>() / n;
            let sdr = xs
                .map(|x| crate::tone_curve(rgb.get(x, 0)[0], 2.0))
                .sum::<f32>()
                / n;
            let encoded = f32::from(map.image.get(gx, 0)[0]) / 65535.0;
            let shown = apply(sdr, encoded, map.max_log2);
            if before <= crate::SHOULDER {
                assert_eq!(encoded, 0.0, "no boost below the shoulder (block {gx})");
            } else if before < MAX_BOOST * 0.9 {
                // An HDR screen shows the luminance from before the curve.
                assert!(
                    (shown / before - 1.0).abs() < 0.01,
                    "block {gx}: before {before}, shown {shown}"
                );
            } else if before > MAX_BOOST * 1.05 {
                assert_eq!(encoded, 1.0, "capped (block {gx})");
            }
        }
    }

    #[test]
    fn a_photo_without_highlights_gets_no_gain_map() {
        let rgb = Plane::from_vec(16, 16, vec![[0.2f32; 3]; 256]);
        let (_, _, ratio) = finish_srgb16_hdr(&rgb, &neutral(), 2.0, None, None, None);
        assert!(ratio.data.iter().all(|&v| v == 0.0));
        assert_eq!(quantize(&ratio), None);
    }
}
