// SPDX-License-Identifier: Apache-2.0
//! Stages after the merge: demosaic, white balance + colour matrix, tone, output encoding.

use calotype_image::{BayerPlane, Cfa, Channel, Plane, Rgb16Image, RgbF32Image};
use rayon::prelude::*;

pub type Mat3 = [f32; 9];

/// Bilinear demosaic: each missing colour is the mean of the same-colour sites in the 3×3
/// neighbourhood (for a Bayer pattern that is exactly bilinear interpolation).
///
/// ponytail: bilinear is the reference implementation; a better kernel replaces it behind
/// the same signature when the golden tests show the gain.
pub fn demosaic(mosaic: &BayerPlane<f32>, cfa: Cfa) -> RgbF32Image {
    let (w, h) = (mosaic.width, mosaic.height);
    let mut out = vec![[0.0f32; 3]; w * h];
    out.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, px) in row.iter_mut().enumerate() {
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
            for c in 0..3 {
                px[c] = if c == own {
                    mosaic.get(x, y)
                } else {
                    sum[c] / n[c].max(1) as f32
                };
            }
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
const SRGB_TO_XYZ: Mat3 = [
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

/// White balance (divide by the illuminant's camera-space neutral) then convert to linear sRGB.
/// Returns the image and the WB gains used, for the processing record.
pub fn apply_wb_ccm(
    img: &RgbF32Image,
    neutral: [f32; 3],
    color_matrix: &Mat3,
) -> (RgbF32Image, [f32; 3]) {
    let g = neutral[1].max(1e-6);
    let gains = neutral.map(|n| g / n.max(1e-6));
    let m = camera_to_srgb(color_matrix);
    let data = img
        .data
        .par_iter()
        .map(|p| {
            let c = [p[0] * gains[0], p[1] * gains[1], p[2] * gains[2]];
            std::array::from_fn(|r| m[r * 3] * c[0] + m[r * 3 + 1] * c[1] + m[r * 3 + 2] * c[2])
        })
        .collect();
    (Plane::from_vec(img.width, img.height, data), gains)
}

/// Global exposure + tone curve on linear sRGB. The gain brings the 99th-percentile luminance
/// to 0.95 (never darkens, at most 16×); highlights roll off smoothly instead of clipping.
/// Returns the image and the gain, for the processing record.
///
/// ponytail: global curve for M1; segmentation-aware local tone mapping replaces it later.
pub fn tone_global(img: &RgbF32Image) -> (RgbF32Image, f32) {
    let luma = |p: &[f32; 3]| 0.2126 * p[0] + 0.7152 * p[1] + 0.0722 * p[2];
    let mut ys: Vec<f32> = img.data.iter().step_by(7).map(luma).collect();
    let k = (ys.len() * 99 / 100).min(ys.len().saturating_sub(1));
    let p99 = if ys.is_empty() {
        1.0
    } else {
        *ys.select_nth_unstable_by(k, f32::total_cmp).1
    };
    let gain = (0.95 / p99.max(1e-6)).clamp(1.0, 16.0);
    // Reinhard-style shoulder above 0.8, identity below.
    let curve = |v: f32| {
        let v = (v * gain).max(0.0);
        if v <= 0.8 {
            v
        } else {
            0.8 + 0.2 * (1.0 - (-(v - 0.8) / 0.2).exp())
        }
    };
    let data = img.data.par_iter().map(|p| p.map(curve)).collect();
    (Plane::from_vec(img.width, img.height, data), gain)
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

/// Linear sRGB → sRGB-encoded 16-bit.
pub fn encode_srgb16(img: &RgbF32Image) -> Rgb16Image {
    let data = img
        .data
        .par_iter()
        .map(|p| p.map(|v| (srgb_encode(v) * 65535.0).round() as u16))
        .collect();
    Plane::from_vec(img.width, img.height, data)
}

#[cfg(test)]
mod tests {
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
    fn white_stays_white_after_wb_and_ccm() {
        let cm: Mat3 = [
            0.667, -0.159, -0.086, -0.574, 1.39, 0.143, -0.138, 0.265, 0.604,
        ];
        let neutral = [0.566, 1.0, 0.704];
        let img = Plane::new(1, 1, neutral);
        let (out, _) = apply_wb_ccm(&img, neutral, &cm);
        for v in out.data[0] {
            assert!((v - 1.0).abs() < 1e-4, "{:?}", out.data[0]);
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
}
