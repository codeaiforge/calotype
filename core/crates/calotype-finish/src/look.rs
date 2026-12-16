// SPDX-License-Identifier: Apache-2.0
//! The look after tone: local contrast ("clarity") and vibrance, on the 16-bit sRGB image (#60).
//!
//! Both are gentle and measured on the indoor face test (docs/tests/face-test.md). Neither smooths
//! anything or invents detail: local contrast only scales differences already in the image.

use calotype_image::{Plane, Rgb16Image};
use rayon::prelude::*;

use crate::{local, luma};

/// Local contrast: the luma's difference from an edge-preserving base is multiplied by
/// `1 + clarity`, weighted towards mid-tones so shadows and highlights do not clip. This much
/// in bright scenes...
pub const CLARITY: f32 = 1.5;
/// ...and half in dim ones (a room under a lamp, brightened ~6×), where the full amount dug in
/// the lines of faces (#122, two front-camera selfies); log-interpolated between, as the tone
/// target ([`crate::brightness_t`]).
pub const CLARITY_DIM: f32 = 0.75;

/// The local contrast for a scene of this brightness (see [`CLARITY_DIM`]).
pub fn clarity(scene_brightness: Option<f32>) -> f32 {
    CLARITY_DIM + (CLARITY - CLARITY_DIM) * crate::brightness_t(scene_brightness)
}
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

/// The 1/[`CLARITY_SCALE`] luma of the 16-bit sRGB image (0..1), each block's mean. The encode
/// pass measures the same values while it writes the image (`finish_srgb16_measured`), so look
/// need not read the image an extra time (#93).
pub fn small_luma(img: &Rgb16Image) -> Plane<f32> {
    let s = CLARITY_SCALE;
    let (w, h) = (img.width.div_ceil(s), img.height.div_ceil(s));
    let small: Vec<f32> = (0..w * h)
        .into_par_iter()
        .map(|i| {
            let (x0, y0) = ((i % w) * s, (i / w) * s);
            let (x1, y1) = ((x0 + s).min(img.width), (y0 + s).min(img.height));
            let rows = (y0..y1).map(|y| &img.data[y * img.width..(y + 1) * img.width]);
            block_luma(rows, x0, x1)
        })
        .collect();
    Plane::from_vec(w, h, small)
}

/// Mean luma (0..1) of columns `x0..x1` of `rows`: the sum in row order, as [`small_luma`] needs.
#[inline]
pub(crate) fn block_luma<'a>(
    rows: impl Iterator<Item = &'a [[u16; 3]]>,
    x0: usize,
    x1: usize,
) -> f32 {
    let (mut sum, mut n) = (0.0, 0);
    for row in rows {
        for p in &row[x0..x1] {
            sum += luma(p.map(f32::from));
        }
        n += x1 - x0;
    }
    sum / n as f32 / 65535.0
}

/// The local-contrast detail at 1/[`CLARITY_SCALE`] size: the downscaled luma minus its
/// self-guided filter (He, Sun & Tang 2010). Taking the detail from the small luma boosts only
/// structure of about 8 px and up, so grain (and finer texture, the sharpener's job) is left
/// alone; near strong edges the filter follows the edge, so the detail there is ~0 (no halo).
fn detail(y: Plane<f32>) -> Plane<f32> {
    let (w, h) = (y.width, y.height);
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
    if let Some(look) = Look::new(small_luma(img), protect, img.width, img.height, CLARITY) {
        look.apply(img);
    }
}

/// The look's per-pixel rule for one image, given its [`small_luma`] (which the encode pass
/// measures, #93, so the look need not read the image for it).
pub struct Look {
    detail: local::WideSampler,
    /// Where vibrance is left out (skin).
    protect: Option<local::WideSampler>,
    /// The local contrast ([`clarity`]).
    clarity: f32,
}

impl Look {
    /// For a `w` × `h` image whose [`small_luma`] is `small`; None (the look leaves the image as
    /// it is) when the image is smaller than a block.
    pub fn new(
        small: Plane<f32>,
        protect: Option<&Plane<f32>>,
        w: usize,
        h: usize,
        clarity: f32,
    ) -> Option<Self> {
        if w < CLARITY_SCALE || h < CLARITY_SCALE {
            return None;
        }
        Some(Self {
            detail: local::WideSampler::new(&detail(small), w, h),
            protect: protect.map(|m| local::WideSampler::new(m, w, h)),
            clarity,
        })
    }

    /// Local contrast and vibrance on `img` (the size given to [`Self::new`]), in place. Each
    /// row's mask samples are taken for the whole row first (contiguous, vectorised), then the
    /// pixels worked out (#93).
    pub fn apply(&self, img: &mut Rgb16Image) {
        let w = img.width;
        img.data.par_chunks_mut(w).enumerate().for_each_init(
            || (vec![0.0f32; w], vec![0.0f32; w]),
            |(detail, skin), (y, row)| {
                self.detail.row(y, detail);
                match &self.protect {
                    Some(s) => s.row(y, skin),
                    None => skin.fill(0.0),
                }
                for ((p, &detail), &skin) in row.iter_mut().zip(detail.iter()).zip(skin.iter()) {
                    *p = pixel(*p, detail, skin, self.clarity);
                }
            },
        );
    }
}

/// A pixel after local contrast, vibrance and the toe, given the detail and skin weight there.
#[inline]
fn pixel(p: [u16; 3], detail: f32, skin: f32, clarity: f32) -> [u16; 3] {
    let c = p.map(unit);
    let yl = luma(c);
    // Mid-tone weight: 1 at 0.5, 0 at black and white.
    let d = clarity * detail * 4.0 * yl * (1.0 - yl);
    let lo = c[0].min(c[1]).min(c[2]);
    let hi = c[0].max(c[1]).max(c[2]);
    let sat = if hi > 0.0 { (hi - lo) / hi } else { 0.0 };
    let v = 1.0 + VIBRANCE * (1.0 - sat) * (1.0 - skin);
    c.map(|ch| (s_curve((yl + (ch - yl) * v + d).clamp(0.0, 1.0)) * 65535.0).round() as u16)
}

/// `v / 65535`, bit for bit, without a division where the CPU fuses multiply-adds (every arm64
/// phone): the product with the reciprocal, corrected by one fused multiply-add (exact for every
/// u16, tested exhaustively). Three divisions per pixel were a large share of the look's time;
/// elsewhere (x86 without FMA, where `mul_add` is a library call) it stays a division.
#[inline]
fn unit(v: u16) -> f32 {
    if cfg!(any(target_arch = "aarch64", target_feature = "fma")) {
        unit_fma(v)
    } else {
        f32::from(v) / 65535.0
    }
}

/// [unit]'s FMA path, always compiled so its exhaustive test runs on every host (`mul_add` is
/// correctly rounded whether it is an instruction or a library call).
#[inline]
fn unit_fma(v: u16) -> f32 {
    const R: f32 = 1.0 / 65535.0;
    let v = f32::from(v);
    let q = v * R;
    (-q).mul_add(65535.0, v).mul_add(R, q)
}

#[cfg(test)]
mod tests {
    #[test]
    fn local_contrast_is_halved_in_a_dim_room() {
        // Selfies under a lamp (scene brightness 0.03): the faces' lines were dug in (#122).
        assert_eq!(clarity(Some(0.03)), CLARITY_DIM);
        assert_eq!(clarity(Some(crate::SCENE_DIM)), CLARITY_DIM);
        assert_eq!(clarity(Some(crate::SCENE_BRIGHT * 4.0)), CLARITY);
        let mid = clarity(Some(32.0));
        assert!(mid > CLARITY_DIM && mid < CLARITY, "{mid}");
        // Unknown brightness (no exposure metadata): as before.
        assert_eq!(clarity(None), CLARITY);
    }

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

    /// A deterministic, textured linear image whose size is not a multiple of the block size.
    fn textured(w: usize, h: usize) -> calotype_image::RgbF32Image {
        let mut rng = calotype_image::synth::Rng::new(7);
        Plane::from_vec(
            w,
            h,
            (0..w * h)
                .map(|i| {
                    let base = 0.02 + 0.3 * ((i % w) as f32 / w as f32);
                    std::array::from_fn(|c| base * (1.0 + 0.2 * c as f32) + 0.05 * rng.uniform())
                })
                .collect(),
        )
    }

    /// The fused passes (#93) give the same bits as the separate ones: encode's measured luma is
    /// look's, and the banded sharpening is the full-size one, 16 or 8 bits out.
    #[test]
    fn fused_passes_match_the_separate_ones_bit_for_bit() {
        let rgb = textured(203, 141);
        let colour = crate::Colour::new(
            [0.6, 1.0, 0.8],
            &crate::mat_inv(&crate::SRGB_TO_XYZ).unwrap(),
        );
        let boost = Plane::from_vec(7, 5, (0..35).map(|i| i as f32 / 35.0).collect());
        let ltm = crate::ltm::gain_map(&rgb, &colour, 2.0);
        let plain =
            crate::finish_srgb16_local(&rgb, &colour, 2.0, Some((&boost, 1.5)), ltm.as_ref(), None);
        let (img, small) = crate::finish_srgb16_measured(
            &rgb,
            &colour,
            2.0,
            Some((&boost, 1.5)),
            ltm.as_ref(),
            None,
        );
        assert_eq!(img, plain);
        assert_eq!(small, small_luma(&img));

        let protect = Plane::from_vec(9, 6, (0..54).map(|i| (i % 5) as f32 / 4.0).collect());
        let mut separate = img.clone();
        apply(&mut separate, Some(&protect));
        local::sharpen(&mut separate);
        let mut reference = img.clone();
        apply(&mut reference, Some(&protect));
        sharpen_as_before(&mut reference);
        assert_eq!(separate, reference);
        let look = Look::new(small, Some(&protect), img.width, img.height, CLARITY);
        assert!(look.is_some());
        let mut looked = img;
        look.unwrap().apply(&mut looked);
        let fused = local::sharpen_into(&looked, [0u16; 3], &[], None, |p| p);
        assert_eq!(fused, separate);
        // The 8 bits the JPEG takes, written straight from the pass.
        let eight = local::sharpen_into(&looked, [0u8; 4], &[], None, |p| {
            [(p[0] >> 8) as u8, (p[1] >> 8) as u8, (p[2] >> 8) as u8, 255]
        });
        assert_eq!(
            eight.data,
            separate
                .data
                .iter()
                .map(|p| [(p[0] >> 8) as u8, (p[1] >> 8) as u8, (p[2] >> 8) as u8, 255])
                .collect::<Vec<_>>()
        );
    }

    /// Images too small for the look, the sharpening or a whole band.
    #[test]
    fn look_and_banded_sharpening_match_the_reference_at_any_size() {
        let colour = crate::Colour::new([1.0; 3], &crate::mat_inv(&crate::SRGB_TO_XYZ).unwrap());
        for (w, h) in [
            (1, 1),
            (2, 9),
            (9, 2),
            (7, 7),
            (8, 8),
            (40, 5),
            (13, 64),
            (11, 70),
            (17, 133),
        ] {
            let img = crate::finish_srgb16(&textured(w, h), &colour, 2.0);
            let mut separate = img.clone();
            apply(&mut separate, None);
            sharpen_as_before(&mut separate);
            let mut fused = img.clone();
            if let Some(look) = Look::new(small_luma(&img), None, w, h, CLARITY) {
                look.apply(&mut fused);
            }
            let fused = local::sharpen_into(&fused, [0u16; 3], &[], None, |p| p);
            assert_eq!(fused, separate, "{w}×{h}");
        }
    }

    /// The sharpening as it was before the fused pass (#93), verbatim: the reference the fused
    /// pass must equal bit for bit.
    fn sharpen_as_before(img: &mut Rgb16Image) {
        let (w, h) = (img.width, img.height);
        if w < 3 || h < 3 {
            return;
        }
        let r = ((3.0 * local::SHARPEN_SIGMA).ceil() as usize).max(1);
        let k: Vec<f32> = (0..=2 * r)
            .map(|i| {
                (-((i as f32 - r as f32).powi(2))
                    / (2.0 * local::SHARPEN_SIGMA * local::SHARPEN_SIGMA))
                    .exp()
            })
            .collect();
        let norm: f32 = k.iter().sum();
        let k: Vec<f32> = k.into_iter().map(|v| v / norm).collect();
        let mut horiz = vec![0.0f32; w * h];
        for (out, px) in horiz.chunks_mut(w).zip(img.data.chunks(w)) {
            let padded: Vec<f32> = (0..w + 2 * r)
                .map(|i| luma(px[i.saturating_sub(r).min(w - 1)].map(f32::from)))
                .collect();
            for (j, kj) in k.iter().enumerate() {
                for (o, v) in out.iter_mut().zip(&padded[j..j + w]) {
                    *o += kj * v;
                }
            }
        }
        for (yy, px) in img.data.chunks_mut(w).enumerate() {
            let mut blurred = vec![0.0f32; w];
            for (j, kj) in k.iter().enumerate() {
                let sy = (yy + j).saturating_sub(r).min(h - 1);
                for (o, v) in blurred.iter_mut().zip(&horiz[sy * w..(sy + 1) * w]) {
                    *o += kj * v;
                }
            }
            for (p, b) in px.iter_mut().zip(&blurred) {
                let l = luma(p.map(f32::from));
                let diff = l - b;
                let d = (local::SHARPEN
                    * diff.signum()
                    * (diff.abs() - local::SHARPEN_CORING).max(0.0))
                .max(-local::SHARPEN_MAX_DARKEN * l);
                *p = p.map(|c| (f32::from(c) + d).round().clamp(0.0, 65535.0) as u16);
            }
        }
    }

    #[test]
    fn unit_is_the_division_for_every_16_bit_value() {
        for v in 0..=u16::MAX {
            assert_eq!(
                unit_fma(v).to_bits(),
                (f32::from(v) / 65535.0).to_bits(),
                "{v}"
            );
        }
    }

    #[test]
    fn precomputed_sampling_is_the_same_as_sampling() {
        let p = Plane::from_vec(13, 7, (0..91).map(|i| (i * 37 % 91) as f32 / 9.0).collect());
        for (w, h) in [(203, 141), (13, 7), (5, 3), (1000, 17)] {
            let s = local::Sampler::of(&p, w, h);
            let wide = local::WideSampler::new(&p, w, h);
            let mut row = vec![0.0; w];
            for y in 0..h {
                wide.row(y, &mut row);
                for (x, wide) in row.iter().enumerate() {
                    let exact = local::sample(&p, x, y, w, h).to_bits();
                    assert_eq!(s.at(&p, x, y).to_bits(), exact);
                    assert_eq!(wide.to_bits(), exact);
                }
            }
        }
    }
}
