// SPDX-License-Identifier: Apache-2.0
//! Local tone mapping (#60): shadows lifted, highlights held, as Google HDR+ does it, but cheap.
//!
//! HDR+ (Hasinoff et al. 2016, §6) fuses two synthetic exposures of the merged image, "short"
//! and "long" (short × r), with Mertens et al. 2007 exposure fusion on grayscale, weighting
//! well-exposed pixels. Here that fusion runs on a 1/8-size luma only (~500 × 375 for 12 MP).
//! The result becomes a log2 gain map, made edge-aware with a guided filter against the log-luma
//! (He et al. 2013; the "fast guided filter" upsampling), and applied per pixel inside encode:
//! `gain = 2^(a · log2(Y) + b)`, with `a` and `b` sampled bilinearly. Written from the papers;
//! no third-party code. See docs/adr/0021-local-tone-mapping.md.

use calotype_image::{Plane, RgbF32Image};
use rayon::prelude::*;

use crate::{Colour, look::box_mean, luma, srgb_encode, tone_curve};

/// The luma is reduced by this factor in each direction.
pub const SCALE: usize = 8;
/// The long exposure is at most this many times the short one: the most shadows are lifted
/// (HDR+ caps its ratio at 8× and calls its compression "generally mild").
pub const MAX_RATIO: f32 = 4.0;
/// The ratio brings the scene's 25th-percentile luma (after the global gain) up to this, linear:
/// about 8-bit sRGB 90. Scenes already brighter than that get no local tone mapping.
pub const SHADOW_TARGET: f32 = 0.10;
/// Well-exposedness weight: Gaussian around 0.5 in sRGB-encoded luma (Mertens et al.).
pub const SIGMA: f32 = 0.2;
/// Guided filter at 1/8 size: radius in small pixels and regulariser in log2 units squared.
pub const RADIUS: usize = 6;
pub const EPS: f32 = 0.04;
/// Darkest that the map may make a pixel, in stops (the fusion can pull highlights down a little).
pub const MIN_LOG_GAIN: f32 = -0.5;
/// Linear luma (after the global gain) up to which the full lift is allowed, and from which none.
pub const LIFT_START: f32 = 0.1;
pub const LIFT_END: f32 = 0.5;
/// Below this linear luma, log2 is taken of this (keeps black from setting the map).
const FLOOR: f32 = 1.0 / 1024.0;

/// The per-pixel gain, as a guided-filter fit on the log-luma.
pub struct GainMap {
    pub a: Plane<f32>,
    pub b: Plane<f32>,
    /// The global gain the map was computed after.
    pub global: f32,
    /// log2 of the exposure ratio: the largest lift.
    pub max_log: f32,
    pub ratio: f32,
    pub levels: usize,
    /// The 1/[`SCALE`] luma the map was fitted on (linear, before the global gain).
    pub small: Plane<f32>,
}

impl GainMap {
    /// The gain for a pixel whose linear luma before the global gain is `y_lin`, given `a` and
    /// `b` already sampled at that pixel.
    #[inline]
    pub fn gain(&self, a: f32, b: f32, y_lin: f32) -> f32 {
        let y = y_lin * self.global;
        // The lift fades out between LIFT_START and LIFT_END: bright pixels are never pushed
        // towards white (more clipped highlights than stock otherwise); darkening is always allowed.
        let room = ((LIFT_END - y) / (LIFT_END - LIFT_START)).clamp(0.0, 1.0);
        let l = fast_log2(y.max(FLOOR));
        fast_exp2((a * l + b).clamp(MIN_LOG_GAIN, self.max_log * room))
    }
}

impl GainMap {
    /// The log2 gain for a portrait's blurred background (#78): the map's own gain at its
    /// 1/[`SCALE`] size, from the sharp picture, then blurred about as far as the background
    /// (`radius_px` at full size; two box passes of half the radius). Evaluating the per-pixel
    /// fit on blurred pixels instead drew a thin line wherever a smooth slope crossed the fit's
    /// clamp, along each sharp outline behind the person.
    pub fn background_log_gain(&self, radius_px: f32) -> Plane<f32> {
        let r = ((radius_px / SCALE as f32 / 2.0).round() as usize).max(1);
        let log_gain = Plane::from_vec(
            self.small.width,
            self.small.height,
            (0..self.small.data.len())
                .map(|i| fast_log2(self.gain(self.a.data[i], self.b.data[i], self.small.data[i])))
                .collect(),
        );
        box_mean(&box_mean(&log_gain, r), r)
    }
}

/// log2 within 0.005 (stops), a 2nd-order fit of the mantissa: plenty for a smooth gain.
#[inline]
pub fn fast_log2(x: f32) -> f32 {
    let bits = x.to_bits();
    let e = ((bits >> 23) & 0xff) as f32 - 127.0;
    let m = f32::from_bits((bits & 0x007f_ffff) | 0x3f80_0000); // 1 ≤ m < 2
    e + (-0.344_845_6 * m + 2.024_658_7) * m - 1.674_877_6
}

/// 2^x within 0.32 % for |x| < 126, a 2nd-order fit of the fraction.
#[inline]
pub fn fast_exp2(x: f32) -> f32 {
    let x = x.clamp(-126.0, 126.0);
    let i = x.floor();
    let f = x - i;
    let m = (0.343_046_5 * f + 0.656_953_5) * f + 1.0;
    f32::from_bits(((i as i32 + 127) as u32) << 23) * m
}

/// The 1/[`SCALE`] luma (linear, before the global gain): each block's mean over four samples.
fn small_luma(img: &RgbF32Image, colour: &Colour) -> Plane<f32> {
    let (w, h) = (img.width.div_ceil(SCALE), img.height.div_ceil(SCALE));
    let data = (0..w * h)
        .into_par_iter()
        .map(|i| {
            let (bx, by) = ((i % w) * SCALE, (i / w) * SCALE);
            let mut s = 0.0;
            for (dx, dy) in [(2, 2), (6, 2), (2, 6), (6, 6)] {
                let (x, y) = ((bx + dx).min(img.width - 1), (by + dy).min(img.height - 1));
                s += luma(colour.apply(&img.get(x, y)));
            }
            s / 4.0
        })
        .collect();
    Plane::from_vec(w, h, data)
}

/// 5-tap binomial blur and 2× decimation.
fn down(p: &Plane<f32>) -> Plane<f32> {
    const K: [f32; 5] = [1.0, 4.0, 6.0, 4.0, 1.0];
    let (nw, nh) = (p.width.div_ceil(2), p.height.div_ceil(2));
    let data = (0..nw * nh)
        .into_par_iter()
        .map(|i| {
            let (x, y) = ((i % nw) as isize, (i / nw) as isize);
            let mut s = 0.0;
            for (j, kj) in K.iter().enumerate() {
                for (k, ki) in K.iter().enumerate() {
                    s += kj * ki * p.get_clamped(2 * x + k as isize - 2, 2 * y + j as isize - 2);
                }
            }
            s / 256.0
        })
        .collect();
    Plane::from_vec(nw, nh, data)
}

/// Bilinear 2× upsampling to `w` × `h`.
fn up(p: &Plane<f32>, w: usize, h: usize) -> Plane<f32> {
    let at = crate::local::Sampler::of(p, w, h);
    let data = (0..w * h)
        .into_par_iter()
        .map(|i| at.at(p, i % w, i / w))
        .collect();
    Plane::from_vec(w, h, data)
}

fn sub(a: &Plane<f32>, b: &Plane<f32>) -> Plane<f32> {
    Plane::from_vec(
        a.width,
        a.height,
        a.data.iter().zip(&b.data).map(|(x, y)| x - y).collect(),
    )
}

/// Mertens exposure fusion of `exposures` (encoded 0..1) with weights `weights`, `levels` deep.
fn fuse(exposures: &[Plane<f32>], weights: &[Plane<f32>], levels: usize) -> Plane<f32> {
    let (w, h) = (exposures[0].width, exposures[0].height);
    // Normalise the weights per pixel.
    let total: Vec<f32> = (0..w * h)
        .map(|i| weights.iter().map(|p| p.data[i]).sum::<f32>().max(1e-6))
        .collect();
    let mut fused: Vec<Plane<f32>> = Vec::new();
    for (e, wt) in exposures.iter().zip(weights) {
        let mut g = Plane::from_vec(
            w,
            h,
            wt.data.iter().zip(&total).map(|(a, t)| a / t).collect(),
        );
        let mut img = e.clone();
        for level in 0..levels {
            let last = level + 1 == levels;
            let (band, next) = if last {
                (img.clone(), img.clone())
            } else {
                let next = down(&img);
                (sub(&img, &up(&next, img.width, img.height)), next)
            };
            let contrib = Plane::from_vec(
                band.width,
                band.height,
                band.data
                    .iter()
                    .zip(&g.data)
                    .map(|(b, wt)| b * wt)
                    .collect(),
            );
            match fused.get_mut(level) {
                Some(f) => f
                    .data
                    .iter_mut()
                    .zip(&contrib.data)
                    .for_each(|(f, c)| *f += c),
                None => fused.push(contrib),
            }
            img = next;
            if !last {
                g = down(&g);
            }
        }
    }
    let mut out = fused.pop().expect("at least one level");
    while let Some(band) = fused.pop() {
        let u = up(&out, band.width, band.height);
        out = Plane::from_vec(
            band.width,
            band.height,
            u.data.iter().zip(&band.data).map(|(a, b)| a + b).collect(),
        );
    }
    out
}

fn srgb_decode(v: f32) -> f32 {
    let v = v.clamp(0.0, 1.0);
    if v <= 0.040_45 {
        v / 12.92
    } else {
        ((v + 0.055) / 1.055).powf(2.4)
    }
}

/// The gain map for this image after the global `gain`, or `None` when the shadows are already
/// bright enough (ratio 1: nothing to lift).
pub fn gain_map(img: &RgbF32Image, colour: &Colour, gain: f32) -> Option<GainMap> {
    if img.width < SCALE * 16 || img.height < SCALE * 16 {
        return None;
    }
    let ys = small_luma(img, colour);
    let mut sorted: Vec<f32> = ys.data.iter().map(|v| v * gain).collect();
    let k = sorted.len() / 4;
    let p25 = *sorted.select_nth_unstable_by(k, f32::total_cmp).1;
    let ratio = (SHADOW_TARGET / p25.max(1e-6)).clamp(1.0, MAX_RATIO);
    if ratio < 1.05 {
        return None;
    }
    let short = ys.map(|v| srgb_encode(tone_curve(v, gain)));
    let long = ys.map(|v| srgb_encode(tone_curve(v, gain * ratio)));
    let weight = |e: &Plane<f32>| e.map(|v| (-(v - 0.5).powi(2) / (2.0 * SIGMA * SIGMA)).exp());
    // Down to ~16 × 12 px at the coarsest level, at most 6 levels.
    let levels = ((ys.width.min(ys.height) as f32).log2() as usize)
        .saturating_sub(3)
        .clamp(1, 6);
    let fused = fuse(
        &[short.clone(), long.clone()],
        &[weight(&short), weight(&long)],
        levels,
    );
    // Gain in stops: what the fused luma needs relative to the short exposure.
    let guide = ys.map(|v| (v * gain).max(FLOOR).log2());
    let target = Plane::from_vec(
        ys.width,
        ys.height,
        fused
            .data
            .iter()
            .zip(&ys.data)
            .map(|(f, v)| {
                let want = srgb_decode(*f).max(FLOOR);
                let have = tone_curve(*v, gain).max(FLOOR);
                (want / have).log2().clamp(MIN_LOG_GAIN, ratio.log2())
            })
            .collect(),
    );
    // Guided filter: target ≈ a · guide + b locally, with a, b averaged.
    let mean_i = box_mean(&guide, RADIUS);
    let mean_p = box_mean(&target, RADIUS);
    let ip = Plane::from_vec(
        guide.width,
        guide.height,
        guide
            .data
            .iter()
            .zip(&target.data)
            .map(|(i, p)| i * p)
            .collect(),
    );
    let ii = guide.map(|i| i * i);
    let mean_ip = box_mean(&ip, RADIUS);
    let mean_ii = box_mean(&ii, RADIUS);
    let n = guide.data.len();
    let mut a = vec![0.0; n];
    let mut b = vec![0.0; n];
    for k in 0..n {
        let cov = mean_ip.data[k] - mean_i.data[k] * mean_p.data[k];
        let var = mean_ii.data[k] - mean_i.data[k] * mean_i.data[k];
        a[k] = cov / (var + EPS);
        b[k] = mean_p.data[k] - a[k] * mean_i.data[k];
    }
    Some(GainMap {
        a: box_mean(&Plane::from_vec(guide.width, guide.height, a), RADIUS),
        b: box_mean(&Plane::from_vec(guide.width, guide.height, b), RADIUS),
        global: gain,
        max_log: ratio.log2(),
        ratio,
        levels,
        small: ys,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// An sRGB camera (its ColorMatrix is XYZ → sRGB), so colour is the identity.
    fn identity_colour() -> Colour {
        Colour::new([1.0; 3], &crate::mat_inv(&crate::SRGB_TO_XYZ).unwrap())
    }

    #[test]
    fn shadows_are_lifted_and_highlights_kept() {
        // Left half deep shadow, right half bright.
        let (w, h) = (512, 256);
        let img = Plane::from_vec(
            w,
            h,
            (0..w * h)
                .map(|i| {
                    if i % w < w / 2 {
                        [0.01f32; 3]
                    } else {
                        [0.6; 3]
                    }
                })
                .collect(),
        );
        let m = gain_map(&img, &identity_colour(), 1.0).expect("a dark scene gets a map");
        let at = |x, y, v| {
            let s = |p: &Plane<f32>| crate::local::sample(p, x, y, w, h);
            m.gain(s(&m.a), s(&m.b), v)
        };
        let shadow = at(64, 128, 0.01);
        let bright = at(448, 128, 0.6);
        assert!(shadow > 2.0, "shadow lifted: {shadow}");
        assert!((0.75..=1.1).contains(&bright), "highlights kept: {bright}");
    }

    #[test]
    fn fast_log2_and_exp2_are_close() {
        for &x in &[1e-3f32, 0.01, 0.1, 0.5, 1.0, 1.7, 3.0, 100.0] {
            assert!((fast_log2(x) - x.log2()).abs() < 0.01, "log2 {x}");
        }
        for &x in &[-3.0f32, -0.5, 0.0, 0.3, 0.99, 2.0, 5.5] {
            assert!((fast_exp2(x) / x.exp2() - 1.0).abs() < 0.005, "exp2 {x}");
        }
    }

    #[test]
    fn a_bright_scene_gets_no_map() {
        let img = Plane::new(256, 256, [0.3f32; 3]);
        assert!(gain_map(&img, &identity_colour(), 1.0).is_none());
    }
}
