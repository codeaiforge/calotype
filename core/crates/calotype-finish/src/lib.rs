// SPDX-License-Identifier: Apache-2.0
//! Stages after the merge: demosaic, white balance + colour matrix, tone, output encoding.

use calotype_image::{BayerPlane, Cfa, Channel, Plane, Rgb16Image, RgbF32Image};
use rayon::prelude::*;

pub mod chroma;
pub mod hdr;
pub mod lens;
pub mod local;
pub mod look;
pub mod ltm;
pub mod portrait;
pub mod skin;
pub mod ultra_hdr;

pub type Mat3 = [f32; 9];

/// Bilinear: the mean of same-colour sites in the 3×3 window. Used at the image border.
fn demosaic_pixel(mosaic: &BayerPlane<f32>, cfa: Cfa, x: usize, y: usize) -> [f32; 3] {
    let (w, h) = (mosaic.width, mosaic.height);
    let mut sum = [0.0f32; 3];
    let mut n = [0u32; 3];
    for dy in -1..=1isize {
        for dx in -1..=1isize {
            let (sx, sy) = (x as isize + dx, y as isize + dy);
            if sx < 0 || sy < 0 || sx >= w as isize || sy >= h as isize {
                continue;
            }
            let c = idx(cfa.channel(sx as usize, sy as usize));
            sum[c] += mosaic.get(sx as usize, sy as usize);
            n[c] += 1;
        }
    }
    let own = idx(cfa.channel(x, y));
    std::array::from_fn(|c| {
        if c == own {
            mosaic.get(x, y)
        } else {
            sum[c] / n[c].max(1) as f32
        }
    })
}

/// Malvar-He-Cutler demosaic (ICASSP 2004): each missing colour is the bilinear estimate corrected
/// by the Laplacian of the colour that is there, with the paper's 5×5 linear filters. Keeps more
/// detail than bilinear at edges with little colour change (most of a photo), at about twice the
/// cost. The two-pixel border uses [`demosaic_pixel`]. Results are clamped at 0: the correction
/// can undershoot at very sharp edges.
pub fn demosaic(mosaic: &BayerPlane<f32>, cfa: Cfa) -> RgbF32Image {
    let (w, h) = (mosaic.width, mosaic.height);
    let m = &mosaic.data;
    let mut out = vec![[0.0f32; 3]; w * h];
    out.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        if y < 2 || y + 2 >= h || w < 5 {
            for (x, px) in row.iter_mut().enumerate() {
                *px = demosaic_pixel(mosaic, cfa, x, y);
            }
            return;
        }
        let r = |dy: isize| &m[(y as isize + dy) as usize * w..(y as isize + dy + 1) as usize * w];
        let (uu, u, c, d, dd) = (r(-2), r(-1), r(0), r(1), r(2));
        // Colour of the first two sites in this row.
        let site = [idx(cfa.channel(0, y)), idx(cfa.channel(1, y))];
        for x in 2..w - 2 {
            let own = site[x & 1];
            let v = c[x];
            let axial2 = c[x - 2] + c[x + 2] + uu[x] + dd[x];
            let cross = c[x - 1] + c[x + 1] + u[x] + d[x];
            let diag = u[x - 1] + u[x + 1] + d[x - 1] + d[x + 1];
            let (h2, v2) = (c[x - 2] + c[x + 2], uu[x] + dd[x]);
            let at = |num: f32| (num / 8.0).max(0.0);
            row[x] = match own {
                0 | 2 => {
                    let g = at(4.0 * v + 2.0 * cross - axial2);
                    let opposite = at(6.0 * v + 2.0 * diag - 1.5 * axial2);
                    if own == 0 {
                        [v, g, opposite]
                    } else {
                        [opposite, g, v]
                    }
                }
                // Green: the horizontal neighbours carry this row's other colour.
                _ => {
                    let horiz = at(5.0 * v + 4.0 * (c[x - 1] + c[x + 1]) - h2 + 0.5 * v2 - diag);
                    let vert = at(5.0 * v + 4.0 * (u[x] + d[x]) - v2 + 0.5 * h2 - diag);
                    if site[(x + 1) & 1] == 0 {
                        [horiz, v, vert]
                    } else {
                        [vert, v, horiz]
                    }
                }
            };
        }
        for x in [0, 1, w - 2, w - 1] {
            row[x] = demosaic_pixel(mosaic, cfa, x, y);
        }
    });
    Plane::from_vec(w, h, out)
}

fn idx(c: Channel) -> usize {
    match c {
        Channel::R => 0,
        Channel::G => 1,
        Channel::B => 2,
    }
}

/// Linear sRGB (D65) → XYZ.
pub(crate) const SRGB_TO_XYZ: Mat3 = [
    0.412_456_4,
    0.357_576_1,
    0.180_437_5,
    0.212_672_9,
    0.715_152_2,
    0.072_175,
    0.019_333_9,
    0.119_192,
    0.950_304_1,
];

pub fn mat_mul(a: &Mat3, b: &Mat3) -> Mat3 {
    std::array::from_fn(|i| (0..3).map(|k| a[i / 3 * 3 + k] * b[k * 3 + i % 3]).sum())
}

pub fn mat_inv(m: &Mat3) -> Option<Mat3> {
    let [a, b, c, d, e, f, g, h, i] = *m;
    let det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
    if det.abs() < 1e-12 {
        return None;
    }
    let r = 1.0 / det;
    Some([
        (e * i - f * h) * r,
        (c * h - b * i) * r,
        (b * f - c * e) * r,
        (f * g - d * i) * r,
        (a * i - c * g) * r,
        (c * d - a * f) * r,
        (d * h - e * g) * r,
        (b * g - a * h) * r,
        (a * e - b * d) * r,
    ])
}

/// Camera RGB (already white-balanced) → linear sRGB, from a DNG `ColorMatrix` (XYZ → camera).
/// Rows of camera←sRGB are normalised so white stays white after white balance (dcraw method).
pub fn camera_to_srgb(color_matrix: &Mat3) -> Mat3 {
    let mut cam_rgb = mat_mul(color_matrix, &SRGB_TO_XYZ);
    for r in 0..3 {
        let s: f32 = cam_rgb[r * 3..r * 3 + 3].iter().sum();
        if s.abs() > 1e-6 {
            cam_rgb[r * 3..r * 3 + 3].iter_mut().for_each(|v| *v /= s);
        }
    }
    mat_inv(&cam_rgb).unwrap_or([1., 0., 0., 0., 1., 0., 0., 0., 1.])
}

/// White balance (divide by the illuminant's camera-space neutral) then camera → linear sRGB.
#[derive(Clone, Copy, Debug)]
pub struct Colour {
    /// The WB gains, for the processing record.
    pub gains: [f32; 3],
    m: Mat3,
}

impl Colour {
    pub fn new(neutral: [f32; 3], color_matrix: &Mat3) -> Self {
        let g = neutral[1].max(1e-6);
        Self {
            gains: neutral.map(|n| g / n.max(1e-6)),
            m: camera_to_srgb(color_matrix),
        }
    }

    /// This colour followed by per-channel gains `k` on its linear sRGB output (the skin veto,
    /// #127).
    pub fn tinted(mut self, k: [f32; 3]) -> Self {
        for (i, v) in self.m.iter_mut().enumerate() {
            *v *= k[i / 3];
        }
        self
    }

    #[inline]
    pub fn apply(&self, p: &[f32; 3]) -> [f32; 3] {
        let (g, m) = (self.gains, self.m);
        let c = [p[0] * g[0], p[1] * g[1], p[2] * g[2]];
        std::array::from_fn(|r| m[r * 3] * c[0] + m[r * 3 + 1] * c[1] + m[r * 3 + 2] * c[2])
    }
}

/// Exposure target for the 99th-percentile luminance in bright scenes.
pub const TARGET_BRIGHT: f32 = 0.95;
/// Target in dim scenes: about a stop lower, so a dim room looks dim and faces are not pushed
/// towards white (the indoor face test, #60: faces at 8-bit luma ~213 against ~159 for stock).
pub const TARGET_DIM: f32 = 0.55;
/// Scene brightness (see [`ToneGain::scene_brightness`]) at or below which [`TARGET_DIM`] applies,
/// and at or above which [`TARGET_BRIGHT`] does; log-interpolated between.
pub const SCENE_DIM: f32 = 8.0;
pub const SCENE_BRIGHT: f32 = 128.0;

/// Where the 99th-percentile luminance `p99` goes, and the scene brightness that decided it
/// (see [`ToneGain`]); `exposure` is (seconds, ISO) when known.
pub fn exposure_target(p99: f32, exposure: Option<(f32, u32)>) -> (f32, Option<f32>) {
    let scene_brightness = exposure
        .filter(|&(t, iso)| t > 0.0 && iso > 0)
        .map(|(t, iso)| p99 / (t * iso as f32 / 100.0));
    let target = TARGET_DIM + (TARGET_BRIGHT - TARGET_DIM) * brightness_t(scene_brightness);
    (target, scene_brightness)
}

/// Where a scene brightness sits from dim (0, at or below [`SCENE_DIM`]) to bright (1, at or
/// above [`SCENE_BRIGHT`]), log-interpolated; unknown counts as bright.
pub fn brightness_t(scene_brightness: Option<f32>) -> f32 {
    scene_brightness.map_or(1.0, |b| {
        ((b.max(1e-6).ln() - SCENE_DIM.ln()) / (SCENE_BRIGHT.ln() - SCENE_DIM.ln())).clamp(0.0, 1.0)
    })
}

/// The global exposure gain and why.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct ToneGain {
    pub gain: f32,
    /// Where the 99th-percentile luminance is put.
    pub target: f32,
    /// 99th-percentile linear luminance per (exposure seconds × ISO / 100): proportional to the
    /// scene's luminance. `None` when the frame has no exposure metadata (synthetic bursts).
    pub scene_brightness: Option<f32>,
}

/// Global exposure gain on linear sRGB (camera RGB through `colour`): brings the
/// 99th-percentile luminance of every 7th pixel to a target that is lower in dim scenes;
/// never darkens, at most 16×. `exposure` is (seconds, ISO) of the frame, when known.
///
/// ponytail: global curve; segmentation-aware local tone mapping replaces it later.
pub fn tone_gain(img: &RgbF32Image, colour: &Colour, exposure: Option<(f32, u32)>) -> ToneGain {
    let mut ys: Vec<f32> = img
        .data
        .par_iter()
        .step_by(7)
        .map(|p| luma(colour.apply(p)))
        .collect();
    let k = (ys.len() * 99 / 100).min(ys.len().saturating_sub(1));
    let p99 = if ys.is_empty() {
        1.0
    } else {
        *ys.select_nth_unstable_by(k, f32::total_cmp).1
    };
    let (target, scene_brightness) = exposure_target(p99, exposure);
    ToneGain {
        gain: (target / p99.max(1e-6)).clamp(1.0, 16.0),
        target,
        scene_brightness,
    }
}

/// Rec. 709 luminance.
#[inline]
pub fn luma(p: [f32; 3]) -> f32 {
    0.2126 * p[0] + 0.7152 * p[1] + 0.0722 * p[2]
}

/// Camera RGB (normalised, the sensor's white level is 1.0) from which a pixel counts as
/// clipping, and at which it is fully clipped (#94). Where one channel reaches the white level the
/// others are scaled past it by white balance, so a white window or lamp turns pink; such pixels
/// are blended towards neutral at their own luminance instead (brightness kept, so no more
/// pixels clip).
pub const CLIP_START: f32 = 0.90;
pub const CLIP_FULL: f32 = 0.98;

/// How clipped a camera-RGB pixel is: 0 below [`CLIP_START`], 1 from [`CLIP_FULL`], smooth between.
#[inline]
pub fn clip_weight(p: &[f32; 3]) -> f32 {
    let m = p[0].max(p[1]).max(p[2]);
    let t = ((m - CLIP_START) / (CLIP_FULL - CLIP_START)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// Share of every 7th pixel that is at least partly clipped (as [`tone_gain`] samples).
pub fn clipped_share(img: &RgbF32Image) -> f32 {
    let n = img.data.len().div_ceil(7).max(1);
    let c = img
        .data
        .par_iter()
        .step_by(7)
        .filter(|p| clip_weight(p) > 0.0)
        .count();
    c as f32 / n as f32
}

/// [`Colour::apply`], with clipped pixels blended towards neutral at their luminance.
#[inline]
pub fn apply_clipped(colour: &Colour, p: &[f32; 3]) -> [f32; 3] {
    let c = colour.apply(p);
    let t = clip_weight(p);
    if t > 0.0 {
        let y = luma(c);
        c.map(|v| v + (y - v) * t)
    } else {
        c
    }
}

/// Where the highlight shoulder starts (linear, after the gain). 0.7 since #60: with 0.8 values
/// above ~1.15 rendered as white; now they stay apart up to ~1.4 (fewer clipped highlights).
pub const SHOULDER: f32 = 0.7;

/// Tone curve after the exposure gain: identity up to [`SHOULDER`], then an exponential shoulder
/// (slope 1 at the knee) so highlights roll off instead of clipping.
#[inline]
pub fn tone_curve(v: f32, gain: f32) -> f32 {
    let v = (v * gain).max(0.0);
    if v <= SHOULDER {
        v
    } else {
        let room = 1.0 - SHOULDER;
        SHOULDER + room * (1.0 - (-(v - SHOULDER) / room).exp())
    }
}

/// White balance + colour matrix, tone curve and sRGB 16-bit encoding in one pass over the
/// demosaiced image: no full-size intermediate images.
pub fn finish_srgb16(img: &RgbF32Image, colour: &Colour, gain: f32) -> Rgb16Image {
    finish_srgb16_local(img, colour, gain, None, None, None)
}

/// [`finish_srgb16`] with a local exposure boost: `(weight, boost)` multiplies the gain by
/// `1 + (boost − 1) × weight`, the weight sampled from a small plane covering the image, and
/// local tone mapping (`ltm`), a per-pixel gain from [`ltm::GainMap`].
pub fn finish_srgb16_local(
    img: &RgbF32Image,
    colour: &Colour,
    gain: f32,
    boost: Option<(&Plane<f32>, f32)>,
    ltm: Option<&ltm::GainMap>,
    portrait: Option<&portrait::Layer>,
) -> Rgb16Image {
    encode(img, colour, gain, boost, ltm, portrait, false, false).0
}

/// [`finish_srgb16_local`], also measuring [`look::small_luma`] of the result while each strip
/// of rows is still in cache: look then need not read the whole image for it (#93). Bit for bit
/// the same image and the same small luma as the separate passes.
pub fn finish_srgb16_measured(
    img: &RgbF32Image,
    colour: &Colour,
    gain: f32,
    boost: Option<(&Plane<f32>, f32)>,
    ltm: Option<&ltm::GainMap>,
    portrait: Option<&portrait::Layer>,
) -> (Rgb16Image, Plane<f32>) {
    let (out, small, _) = encode(img, colour, gain, boost, ltm, portrait, true, false);
    (out, small)
}

/// [`finish_srgb16_measured`], also measuring the HDR gain map (#110): per [`hdr::SCALE`]-pixel
/// block, the log2 ratio of the luminance before the tone curve to the luminance after it
/// ([`hdr::log2_boost`]), in the same pass. Bit for bit the same image and small luma.
pub fn finish_srgb16_hdr(
    img: &RgbF32Image,
    colour: &Colour,
    gain: f32,
    boost: Option<(&Plane<f32>, f32)>,
    ltm: Option<&ltm::GainMap>,
    portrait: Option<&portrait::Layer>,
) -> (Rgb16Image, Plane<f32>, Plane<f32>) {
    encode(img, colour, gain, boost, ltm, portrait, true, true)
}

#[allow(clippy::too_many_arguments)]
fn encode(
    img: &RgbF32Image,
    colour: &Colour,
    gain: f32,
    boost: Option<(&Plane<f32>, f32)>,
    ltm: Option<&ltm::GainMap>,
    portrait: Option<&portrait::Layer>,
    measure: bool,
    hdr: bool,
) -> (Rgb16Image, Plane<f32>, Plane<f32>) {
    debug_assert!(
        measure || !hdr,
        "the gain map is measured in the strip pass"
    );
    let lut = srgb_lut();
    let (w, h) = (img.width, img.height);
    let s = look::CLARITY_SCALE;
    let mut out = Plane::new(w, h, [0u16; 3]);
    let mut small = if measure {
        Plane::new(w.div_ceil(s), h.div_ceil(s), 0.0f32)
    } else {
        Plane::new(0, 0, 0.0)
    };
    let boost_rows = boost.map(|(p, b)| (local::RowSampler::new(p.width, w, h), p, b));
    let ltm_rows = ltm.map(|m| (local::RowSampler::new(m.a.width, w, h), m));
    // The portrait layer's mask and its blurred picture's channels, stretched over the image.
    let portrait_rows = portrait.map(|l| {
        let channel = |i: usize| {
            Plane::from_vec(
                l.blurred.width,
                l.blurred.height,
                l.blurred.data.iter().map(|p| p[i]).collect(),
            )
        };
        let planes = [channel(0), channel(1), channel(2)];
        (
            local::RowSampler::new(l.mask.width, w, h),
            local::RowSampler::new(l.blurred.width, w, h),
            l,
            planes,
        )
    });
    // `lum`, when given, gets each pixel's linear luminance before and after the tone curve.
    let encode_row = |y: usize, dst: &mut [[u16; 3]], src: &[[f32; 3]], lum: &mut [[f32; 2]]| {
        let (mut wr, mut ar, mut br) = (Vec::new(), Vec::new(), Vec::new());
        if let Some((s, p, _)) = &boost_rows {
            s.row(p, y, &mut wr);
        }
        // The background's tone map, blurred with it (#78).
        let bg_tone = portrait_rows
            .as_ref()
            .and_then(|(ms, _, l, _)| l.tone.as_ref().map(|t| (ms, t)));
        let mut tr = Vec::new();
        if let Some((s, m)) = &ltm_rows {
            s.row(&m.a, y, &mut ar);
            s.row(&m.b, y, &mut br);
            if let Some((_, t)) = bg_tone {
                s.row(t, y, &mut tr);
            }
        }
        let (mut mr, mut cr) = (Vec::new(), [Vec::new(), Vec::new(), Vec::new()]);
        if let Some((ms, bs, l, planes)) = &portrait_rows {
            ms.row(&l.mask, y, &mut mr);
            for (plane, row) in planes.iter().zip(cr.iter_mut()) {
                bs.row(plane, y, row);
            }
        }
        // Each stage runs over a run of pixels before the next starts: the pixels of a run are
        // independent, so the core overlaps them (and vectorises the plain arithmetic) instead of
        // waiting on one pixel's long chain of dependent operations. The same operations per
        // pixel, so the same bits.
        let (mut cs, mut gs) = ([[0.0f32; 3]; RUN], [0.0f32; RUN]);
        for (run, (dst, src)) in dst.chunks_mut(RUN).zip(src.chunks(RUN)).enumerate() {
            let x0 = run * RUN;
            let (cs, gs) = (&mut cs[..src.len()], &mut gs[..src.len()]);
            for (c, p) in cs.iter_mut().zip(src) {
                *c = apply_clipped(colour, p);
            }
            // The background takes the blurred picture; the person (mask at least SUBJECT_KEEP)
            // keeps the sharp one, bit for bit.
            if let Some((ms, bs, _, _)) = &portrait_rows {
                for (i, c) in cs.iter_mut().enumerate() {
                    let m = ms.at(&mr, x0 + i);
                    if m < portrait::SUBJECT_KEEP {
                        for (v, row) in c.iter_mut().zip(&cr) {
                            *v = m * *v + (1.0 - m) * bs.at(row, x0 + i);
                        }
                    }
                }
            }
            match &boost_rows {
                Some((s, _, b)) => {
                    for (i, g) in gs.iter_mut().enumerate() {
                        *g = gain * (1.0 + (b - 1.0) * s.at(&wr, x0 + i));
                    }
                }
                None => gs.fill(gain),
            }
            if let Some((s, m)) = &ltm_rows {
                for (i, (g, c)) in gs.iter_mut().zip(cs.iter()).enumerate() {
                    let x = x0 + i;
                    let mut t = m.gain(s.at(&ar, x), s.at(&br, x), luma(*c));
                    if let Some((ms, _)) = bg_tone {
                        let k = ms.at(&mr, x);
                        if k < portrait::SUBJECT_KEEP {
                            t = k * t + (1.0 - k) * ltm::fast_exp2(s.at(&tr, x));
                        }
                    }
                    *g *= t;
                }
            }
            for (i, ((o, c), &g)) in dst.iter_mut().zip(cs.iter()).zip(gs.iter()).enumerate() {
                let toned = c.map(|v| tone_curve(v, g));
                *o = toned.map(|v| (srgb_encode_fast(lut, v) * 65535.0).round() as u16);
                if let Some(l) = lum.get_mut(x0 + i) {
                    *l = [luma(c.map(|v| (v * g).max(0.0))), luma(toned)];
                }
            }
        }
    };
    if !measure {
        out.data
            .par_chunks_mut(w)
            .zip(img.data.par_chunks(w))
            .enumerate()
            .for_each(|(y, (dst, src))| encode_row(y, dst, src, &mut []));
        return (out, small, Plane::new(0, 0, 0.0));
    }
    // The gain map's rows in one strip; without a gain map one unused value per strip, so the
    // strips still zip.
    let q = hdr::SCALE;
    debug_assert_eq!(s % q, 0, "whole gain-map rows per strip");
    let gw = w.div_ceil(q);
    let per_strip = if hdr { gw * (s / q) } else { 1 };
    let mut ratio = vec![0.0f32; h.div_ceil(s) * per_strip];
    // Strips of `s` rows: encoded row by row, then their block lumas while still in cache.
    out.data
        .par_chunks_mut(w * s)
        .zip(img.data.par_chunks(w * s))
        .zip(small.data.par_chunks_mut(w.div_ceil(s)))
        .zip(ratio.par_chunks_mut(per_strip))
        .enumerate()
        // The strip's luminances: one buffer per worker, not one allocation per strip (#93).
        .for_each_init(Vec::new, |lum, (strip, (((dst, src), lumas), ratios))| {
            // Every value is written by encode_row before block_ratios reads it.
            lum.resize(if hdr { src.len() } else { 0 }, [0.0f32; 2]);
            for (i, (d, r)) in dst.chunks_mut(w).zip(src.chunks(w)).enumerate() {
                let l = if hdr { &mut lum[i * w..][..w] } else { &mut [] };
                encode_row(strip * s + i, d, r, l);
            }
            for (bx, l) in lumas.iter_mut().enumerate() {
                let (x0, x1) = (bx * s, ((bx + 1) * s).min(w));
                *l = look::block_luma(dst.chunks(w), x0, x1);
            }
            if hdr {
                hdr::block_ratios(&lum[..src.len()], w, ratios);
            }
        });
    let ratio = if hdr {
        let gh = h.div_ceil(q);
        ratio.truncate(gw * gh);
        Plane::from_vec(gw, gh, ratio)
    } else {
        Plane::new(0, 0, 0.0)
    };
    (out, small, ratio)
}

/// sRGB transfer function, 0..=1 linear → 0..=1 encoded.
pub fn srgb_encode(v: f32) -> f32 {
    let v = v.clamp(0.0, 1.0);
    if v <= 0.003_130_8 {
        12.92 * v
    } else {
        1.055 * v.powf(1.0 / 2.4) - 0.055
    }
}

/// Pixels per run of encode's stages: their working values stay in the L1 cache.
const RUN: usize = 256;

const LUT_SIZE: usize = 4096;

/// sRGB encoding sampled at 4097 points; linear interpolation between them is within about 1.2
/// code values of 65535 of the exact curve (it is steepest just above the linear segment).
fn srgb_lut() -> &'static [f32; LUT_SIZE + 1] {
    static LUT: std::sync::OnceLock<[f32; LUT_SIZE + 1]> = std::sync::OnceLock::new();
    LUT.get_or_init(|| std::array::from_fn(|i| srgb_encode(i as f32 / LUT_SIZE as f32)))
}

#[inline]
fn srgb_encode_fast(lut: &[f32; LUT_SIZE + 1], v: f32) -> f32 {
    let t = v.clamp(0.0, 1.0) * LUT_SIZE as f32;
    let i = (t as usize).min(LUT_SIZE - 1);
    let f = t - i as f32;
    lut[i] + (lut[i + 1] - lut[i]) * f
}

#[cfg(test)]
mod tests {

    #[test]
    fn clipped_pixels_turn_neutral_and_unclipped_keep_their_colour() {
        // A camera whose white balance lifts red and blue above green.
        let colour = Colour::new([0.6, 1.0, 0.5], &crate::mat_inv(&SRGB_TO_XYZ).unwrap());
        let white = apply_clipped(&colour, &[1.0, 1.0, 1.0]);
        assert!(
            white[0] == white[1] && white[1] == white[2],
            "clipped is neutral: {white:?}"
        );
        let raw_pink = colour.apply(&[1.0, 1.0, 1.0]);
        assert!(
            raw_pink[0] > raw_pink[1],
            "without the fix it would be pink: {raw_pink:?}"
        );
        let mid = [0.3, 0.5, 0.2];
        assert_eq!(apply_clipped(&colour, &mid), colour.apply(&mid));
    }

    use super::*;

    #[test]
    fn demosaic_of_flat_field_is_flat() {
        let m = Plane::new(8, 6, 0.5f32);
        let rgb = demosaic(&m, Cfa::Rggb);
        assert!(
            rgb.data
                .iter()
                .all(|p| p.iter().all(|&v| (v - 0.5).abs() < 1e-6))
        );
    }

    #[test]
    fn demosaic_recovers_uniform_colour() {
        // A uniform colour (r, g, b) sampled through each CFA comes back unchanged.
        for cfa in [Cfa::Rggb, Cfa::Grbg, Cfa::Gbrg, Cfa::Bggr] {
            let mut m = Plane::new(6, 6, 0.0f32);
            for y in 0..6 {
                for x in 0..6 {
                    m.set(x, y, [0.2, 0.5, 0.8][idx(cfa.channel(x, y))]);
                }
            }
            for p in demosaic(&m, cfa).data {
                assert!(
                    (p[0] - 0.2).abs() < 1e-6
                        && (p[1] - 0.5).abs() < 1e-6
                        && (p[2] - 0.8).abs() < 1e-6
                );
            }
        }
    }

    #[test]
    fn demosaic_is_exact_on_a_grey_ramp_and_beats_bilinear_on_fine_detail() {
        let (w, h) = (16, 12);
        for cfa in [Cfa::Rggb, Cfa::Grbg, Cfa::Gbrg, Cfa::Bggr] {
            // A grey ramp: every channel equal, linear in x and y; its Laplacian is zero.
            let ramp = Plane::from_vec(
                w,
                h,
                (0..w * h)
                    .map(|i| 0.1 + 0.01 * (i % w) as f32 + 0.02 * (i / w) as f32)
                    .collect(),
            );
            let out = demosaic(&ramp, cfa);
            for y in 2..h - 2 {
                for x in 2..w - 2 {
                    let t = ramp.get(x, y);
                    assert!(
                        out.get(x, y).iter().all(|v| (v - t).abs() < 1e-5),
                        "{cfa:?} ({x},{y})"
                    );
                }
            }
            // Fine grey detail (period 5 px in x and y): bilinear smears it, MHC keeps more.
            let step = Plane::from_vec(
                w,
                h,
                (0..w * h)
                    .map(|i| {
                        let (x, y) = ((i % w) as f32, (i / w) as f32);
                        0.5 + 0.2 * (x * std::f32::consts::TAU / 5.0).sin()
                            + 0.2 * (y * std::f32::consts::TAU / 5.0).sin()
                    })
                    .collect(),
            );
            let mhc = demosaic(&step, cfa);
            let err = |f: &dyn Fn(usize, usize) -> [f32; 3]| -> f32 {
                (2..h - 2)
                    .flat_map(|y| (2..w - 2).map(move |x| (x, y)))
                    .map(|(x, y)| {
                        f(x, y)
                            .iter()
                            .map(|v| (v - step.get(x, y)).abs())
                            .sum::<f32>()
                    })
                    .sum()
            };
            let (e_mhc, e_bil) = (
                err(&|x, y| mhc.get(x, y)),
                err(&|x, y| demosaic_pixel(&step, cfa, x, y)),
            );
            assert!(
                e_mhc < 0.6 * e_bil,
                "{cfa:?}: MHC {e_mhc} vs bilinear {e_bil}"
            );
        }
    }

    #[test]
    fn lut_encoding_matches_the_exact_curve() {
        let lut = srgb_lut();
        let worst = (0..=100_000)
            .map(|i| i as f32 / 100_000.0)
            .map(|v| ((srgb_encode_fast(lut, v) - srgb_encode(v)) * 65535.0).abs())
            .fold(0.0f32, f32::max);
        assert!(worst < 1.5, "worst error {worst} code values");
    }

    #[test]
    fn white_stays_white_after_wb_and_ccm() {
        let cm: Mat3 = [
            0.667, -0.159, -0.086, -0.574, 1.39, 0.143, -0.138, 0.265, 0.604,
        ];
        let neutral = [0.566, 1.0, 0.704];
        let out = Colour::new(neutral, &cm).apply(&neutral);
        for v in out {
            assert!((v - 1.0).abs() < 1e-4, "{out:?}");
        }
    }

    #[test]
    fn mat_inv_inverts() {
        let m: Mat3 = [2., 1., 0., 0., 1., 3., 1., 0., 1.];
        let p = mat_mul(&m, &mat_inv(&m).unwrap());
        for (i, v) in p.iter().enumerate() {
            assert!((v - if i % 4 == 0 { 1.0 } else { 0.0 }).abs() < 1e-5);
        }
    }

    #[test]
    fn srgb_encode_endpoints() {
        assert_eq!(srgb_encode(0.0), 0.0);
        assert!((srgb_encode(1.0) - 1.0).abs() < 1e-6);
        assert!((srgb_encode(0.18) - 0.4613).abs() < 1e-3);
    }

    fn synthetic() -> (RgbF32Image, Colour) {
        let (w, h) = (64, 16);
        let data = (0..w * h)
            .map(|i| {
                let (x, y) = ((i % w) as f32, (i / w) as f32);
                [x / 64.0, y / 16.0, ((x + y) % 7.0) / 7.0 * 1.3]
            })
            .collect();
        let colour = Colour::new([0.6, 1.0, 0.8], &mat_inv(&SRGB_TO_XYZ).unwrap());
        (Plane::from_vec(w, h, data), colour)
    }

    fn fnv(data: &[[u16; 3]]) -> u64 {
        data.iter()
            .flatten()
            .fold(0xcbf2_9ce4_8422_2325u64, |h, &v| {
                (h ^ u64::from(v)).wrapping_mul(0x0100_0000_01b3)
            })
    }

    #[test]
    fn portrait_none_is_bit_identical() {
        // Hashes of the outputs before the portrait parameter existed.
        let (img, colour) = synthetic();
        let (m, _) = finish_srgb16_measured(&img, &colour, 1.7, None, None, None);
        let (h, _, _) = finish_srgb16_hdr(&img, &colour, 1.7, None, None, None);
        assert_eq!(fnv(&m.data), 0xff21_bcab_f343_2feb);
        assert_eq!(fnv(&h.data), 0xff21_bcab_f343_2feb);
    }

    fn layer(mask_w: usize, mask: Vec<f32>) -> portrait::Layer {
        portrait::Layer {
            mask: Plane::from_vec(mask_w, mask.len() / mask_w, mask),
            blurred: Plane::new(mask_w, 1, [0.2f32; 3]),
            radius_px: 4.0,
            coverage: 0.5,
            tone: None,
        }
    }

    #[test]
    fn person_pixels_unchanged_where_mask_is_sure() {
        let (img, colour) = synthetic();
        let (w, h) = (img.width, img.height);
        let mut l = layer(2, vec![1.0, 0.0, 1.0, 0.0]);
        l.blurred = Plane::new(2, 2, [0.2f32; 3]);
        let (plain, _) = finish_srgb16_measured(&img, &colour, 1.7, None, None, None);
        let (out, _) = finish_srgb16_measured(&img, &colour, 1.7, None, None, Some(&l));
        let row = |p: &Rgb16Image, y: usize, x: std::ops::Range<usize>| {
            p.data[y * w + x.start..y * w + x.end].to_vec()
        };
        for y in 0..h {
            assert_eq!(row(&out, y, 0..w / 4), row(&plain, y, 0..w / 4));
            assert_ne!(row(&out, y, 3 * w / 4..w), row(&plain, y, 3 * w / 4..w));
        }
    }

    #[test]
    fn blend_samples_mask_over_a_wide_image() {
        let (img, colour) = synthetic();
        let w = img.width;
        let mut mask = vec![0.0f32; 64];
        for y in 0..8 {
            mask[y * 8] = 1.0;
        }
        let mut l = layer(8, mask);
        l.blurred = Plane::new(8, 8, [0.2f32; 3]);
        let (plain, _) = finish_srgb16_measured(&img, &colour, 1.7, None, None, None);
        let (out, _) = finish_srgb16_measured(&img, &colour, 1.7, None, None, Some(&l));
        let changed: Vec<usize> = (0..w)
            .filter(|&x| (0..img.height).any(|y| out.data[y * w + x] != plain.data[y * w + x]))
            .collect();
        assert_eq!(*changed.last().unwrap(), w - 1);
        // The mask cell is 8 pixels wide and its value holds up to its centre, pixel 3.5.
        assert!(changed[0] >= w / 16, "left cell stays: {changed:?}");
        assert!(changed.len() >= w * 7 / 8, "{} columns", changed.len());
    }

    /// A window beside a dark wall, all background, blurred to a smooth slope: the slope's
    /// brightness only falls (#78). Evaluating the tone map's sharp fit on the blurred pixels
    /// drew a thin dark line along the window's outline (seen on the phone, 2026-12-16).
    #[test]
    fn blurred_background_slope_has_no_tone_line() {
        let (w, h) = (256usize, 128usize);
        let colour = Colour::new([1.0; 3], &mat_inv(&SRGB_TO_XYZ).unwrap());
        let edge = |x: usize| if x < w / 2 { 0.9f32 } else { 0.004 };
        let sharp = Plane::from_vec(w, h, (0..w * h).map(|i| [edge(i % w); 3]).collect());
        let ltm = ltm::gain_map(&sharp, &colour, 1.0).expect("dark wall needs lifting");
        // The background, blurred: a straight slope (in linear light) 96 px wide.
        let slope = |x: usize| {
            let t = ((x as f32 - 80.0) / 96.0).clamp(0.0, 1.0);
            0.9 + (0.004 - 0.9) * t
        };
        let mut l = layer(4, vec![0.0; 16]);
        l.blurred = Plane::from_vec(w, h, (0..w * h).map(|i| [slope(i % w); 3]).collect());
        l.radius_px = 48.0;
        l.tone = Some(ltm.background_log_gain(l.radius_px));
        let out = finish_srgb16_local(&sharp, &colour, 1.0, None, Some(&ltm), Some(&l));
        let y = h / 2;
        let rise = (1..w)
            .map(|x| f32::from(out.data[y * w + x][1]) - f32::from(out.data[y * w + x - 1][1]))
            .fold(0.0f32, f32::max);
        // The smooth background gain may rise gently into the dark wall (measured 37); the line
        // rose by 268. A quarter of an 8-bit level is invisible.
        assert!(
            rise <= 64.0,
            "brightness rises by {rise} (16-bit) along the slope"
        );
    }
}
