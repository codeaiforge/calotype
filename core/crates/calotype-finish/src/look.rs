// SPDX-License-Identifier: Apache-2.0
//! The look after tone: local contrast ("clarity") and vibrance, on the 16-bit sRGB image (#60).
//!
//! Both are gentle and measured on the indoor face test (docs/tests/face-test.md). Neither smooths
//! anything or invents detail: local contrast only scales differences already in the image.

use calotype_image::{Plane, Rgb16Image};
use rayon::prelude::*;

use crate::{local, luma};

/// Local contrast: the luma's difference from an edge-preserving base is multiplied by
/// `1 + CLARITY`, weighted towards mid-tones so shadows and highlights do not clip.
pub const CLARITY: f32 = 1.5;
/// The base is computed at 1/`CLARITY_SCALE` of the size...
pub const CLARITY_SCALE: usize = 8;
/// ...with a guided filter of this radius there (so 8 × 4 = 32 px at full size)...
pub const CLARITY_RADIUS: usize = 4;
/// ...and this regulariser (sRGB luma, 0..1, squared): edges with more contrast than about
/// √ε = 0.1 are kept in the base, so they do not get halos.
pub const CLARITY_EPS: f32 = 0.01;

/// Black point after local tone mapping: values below mid-grey are pulled down by a toe
/// `o − TOE · 8 · o · (0.5 − o)²` (slope 1 − 2·TOE at black, 1 at mid-grey, nothing above), so
/// blacks stay black once shadows are lifted and highlights are not pushed towards white.
pub const TOE: f32 = 0.35;

/// Vibrance: saturation is raised by up to this share, most for the least saturated colours.
pub const VIBRANCE: f32 = 0.45;

/// The [`TOE`]: continuous with slope 1 at mid-grey, identity above.
#[inline]
fn s_curve(o: f32) -> f32 {
    if o < 0.5 {
        o - TOE * 8.0 * o * (0.5 - o) * (0.5 - o)
    } else {
        o
    }
}

/// Separable box mean of radius `r` over a small plane, edges clamped.
pub(crate) fn box_mean(p: &Plane<f32>, r: usize) -> Plane<f32> {
    let (w, h) = (p.width, p.height);
    let pass = |src: &[f32], n: usize, stride: usize, i: usize| {
        let lo = i.saturating_sub(r);
        let hi = (i + r).min(n - 1);
        (lo..=hi).map(|j| src[j * stride]).sum::<f32>() / (hi - lo + 1) as f32
    };
    let mut horiz = vec![0.0; w * h];
    horiz.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, o) in row.iter_mut().enumerate() {
            *o = pass(&p.data[y * w..], w, 1, x);
        }
    });
    let data = (0..w * h)
        .into_par_iter()
        .map(|i| pass(&horiz[i % w..], h, w, i / w))
        .collect();
    Plane::from_vec(w, h, data)
}

/// The local-contrast detail at 1/[`CLARITY_SCALE`] size: the downscaled luma minus its
/// self-guided filter (He, Sun & Tang 2010). Taking the detail from the small luma boosts only
/// structure of about 8 px and up, so grain (and finer texture, the sharpener's job) is left
/// alone; near strong edges the filter follows the edge, so the detail there is ~0 (no halo).
fn detail(img: &Rgb16Image) -> Plane<f32> {
    let s = CLARITY_SCALE;
    let (w, h) = (img.width.div_ceil(s), img.height.div_ceil(s));
    let small: Vec<f32> = (0..w * h)
        .into_par_iter()
        .map(|i| {
            let (x0, y0) = ((i % w) * s, (i / w) * s);
            let (x1, y1) = ((x0 + s).min(img.width), (y0 + s).min(img.height));
            let mut sum = 0.0;
            for y in y0..y1 {
                for x in x0..x1 {
                    sum += luma(img.get(x, y).map(f32::from));
                }
            }
            sum / ((x1 - x0) * (y1 - y0)) as f32 / 65535.0
        })
        .collect();
    let y = Plane::from_vec(w, h, small);
    let mean = box_mean(&y, CLARITY_RADIUS);
    let sq = box_mean(&y.map(|v| v * v), CLARITY_RADIUS);
    let a: Vec<f32> = mean
        .data
        .iter()
        .zip(&sq.data)
        .map(|(m, s2)| {
            let var = (s2 - m * m).max(0.0);
            var / (var + CLARITY_EPS)
        })
        .collect();
    let b: Vec<f32> = a
        .iter()
        .zip(&mean.data)
        .map(|(a, m)| (1.0 - a) * m)
        .collect();
    let a = box_mean(&Plane::from_vec(w, h, a), CLARITY_RADIUS);
    let b = box_mean(&Plane::from_vec(w, h, b), CLARITY_RADIUS);
    let d = (0..w * h)
        .map(|i| y.data[i] - (a.data[i] * y.data[i] + b.data[i]))
        .collect();
    Plane::from_vec(w, h, d)
}

/// Local contrast and vibrance in one pass, in place. `protect` is a small plane covering the
/// image (the skin weight, 0..1) where vibrance is left out: skin keeps its colour.
pub fn apply(img: &mut Rgb16Image, protect: Option<&Plane<f32>>) {
    let (w, h) = (img.width, img.height);
    if w < CLARITY_SCALE || h < CLARITY_SCALE {
        return;
    }
    let detail = detail(img);
    img.data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, p) in row.iter_mut().enumerate() {
            let c = p.map(|v| f32::from(v) / 65535.0);
            let yl = luma(c);
            // Mid-tone weight: 1 at 0.5, 0 at black and white.
            let d = CLARITY * local::sample(&detail, x, y, w, h) * 4.0 * yl * (1.0 - yl);
            let lo = c[0].min(c[1]).min(c[2]);
            let hi = c[0].max(c[1]).max(c[2]);
            let sat = if hi > 0.0 { (hi - lo) / hi } else { 0.0 };
            let skin = protect.map_or(0.0, |m| local::sample(m, x, y, w, h));
            let v = 1.0 + VIBRANCE * (1.0 - sat) * (1.0 - skin);
            *p = c.map(|ch| {
                (s_curve((yl + (ch - yl) * v + d).clamp(0.0, 1.0)) * 65535.0).round() as u16
            });
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn flat_mid_grey_does_not_change_and_flat_grey_stays_neutral() {
        let mut mid = Plane::new(64, 64, [32768u16; 3]);
        apply(&mut mid, None);
        assert!(
            mid.data
                .iter()
                .all(|p| p.iter().all(|&c| c.abs_diff(32768) <= 1))
        );
        let mut flat = Plane::new(64, 64, [20000u16; 3]);
        apply(&mut flat, None);
        let p = flat.get(30, 30);
        assert!(
            p[0] == p[1] && p[1] == p[2] && p[0] < 20000,
            "shadows deepen: {p:?}"
        );
        let mut bright = Plane::new(64, 64, [50000u16; 3]);
        apply(&mut bright, None);
        assert_eq!(bright.get(30, 30), [50000; 3], "highlights untouched");
    }

    fn curved(v: u16) -> u16 {
        (s_curve(f32::from(v) / 65535.0) * 65535.0).round() as u16
    }

    #[test]
    fn soft_texture_gains_contrast_and_strong_edges_get_no_halo() {
        // Left: gentle stripes (texture); right: a hard step far away.
        let px = |x: usize| -> u16 {
            if x < 128 {
                if (x / 16).is_multiple_of(2) {
                    30000
                } else {
                    34000
                }
            } else if x < 192 {
                8000
            } else {
                56000
            }
        };
        let mut img = Plane::from_vec(256, 64, (0..256 * 64).map(|i| [px(i % 256); 3]).collect());
        apply(&mut img, None);
        let (lo, hi) = (img.get(40, 32)[1], img.get(56, 32)[1]);
        assert!(hi - lo > 4000, "texture amplified: {lo}..{hi}");
        // 16 px from a 7× step: the base followed the edge, so less than 2 % of full scale moved.
        assert!(
            img.get(176, 32)[1].abs_diff(curved(8000)) < 1300,
            "{:?}",
            img.get(176, 32)
        );
        assert!(
            img.get(208, 32)[1].abs_diff(curved(56000)) < 1300,
            "{:?}",
            img.get(208, 32)
        );
    }

    #[test]
    fn vibrance_lifts_dull_colour_more_than_vivid_and_spares_skin() {
        let dull = [30000u16, 26000, 24000];
        let mut img = Plane::new(64, 64, dull);
        apply(&mut img, None);
        let spread = |p: [u16; 3]| p[0] as i32 - p[2] as i32;
        assert!(spread(img.get(5, 5)) > spread(dull) + 1000);

        let mut skin = Plane::new(64, 64, dull);
        apply(&mut skin, Some(&Plane::new(4, 4, 1.0)));
        assert_eq!(skin.get(5, 5), dull.map(curved));
    }
}
