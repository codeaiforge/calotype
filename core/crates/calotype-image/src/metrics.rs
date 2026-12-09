// SPDX-License-Identifier: Apache-2.0
//! Image comparison metrics on 0..=1 planes.

use crate::Plane;

/// Peak signal-to-noise ratio in dB for signals in 0..=1. `f32::INFINITY` when identical.
pub fn psnr(a: &Plane<f32>, b: &Plane<f32>) -> f32 {
    assert_eq!((a.width, a.height), (b.width, b.height), "size mismatch");
    let mse: f64 = a
        .data
        .iter()
        .zip(&b.data)
        .map(|(x, y)| ((x - y) as f64).powi(2))
        .sum::<f64>()
        / a.data.len() as f64;
    if mse == 0.0 {
        f32::INFINITY
    } else {
        (10.0 * (1.0 / mse).log10()) as f32
    }
}

/// Mean SSIM (Wang et al. 2004) over 8×8 windows with stride 4, constants for range 1.
pub fn ssim(a: &Plane<f32>, b: &Plane<f32>) -> f32 {
    assert_eq!((a.width, a.height), (b.width, b.height), "size mismatch");
    const C1: f64 = 0.01 * 0.01;
    const C2: f64 = 0.03 * 0.03;
    let (win, stride) = (8usize.min(a.width).min(a.height), 4usize);
    let (mut total, mut n) = (0.0f64, 0usize);
    let mut y = 0;
    while y + win <= a.height {
        let mut x = 0;
        while x + win <= a.width {
            let (mut sa, mut sb, mut saa, mut sbb, mut sab) = (0.0f64, 0.0, 0.0, 0.0, 0.0);
            for j in y..y + win {
                for i in x..x + win {
                    let (p, q) = (a.get(i, j) as f64, b.get(i, j) as f64);
                    sa += p;
                    sb += q;
                    saa += p * p;
                    sbb += q * q;
                    sab += p * q;
                }
            }
            let k = (win * win) as f64;
            let (ma, mb) = (sa / k, sb / k);
            let (va, vb, cov) = (saa / k - ma * ma, sbb / k - mb * mb, sab / k - ma * mb);
            total += ((2.0 * ma * mb + C1) * (2.0 * cov + C2))
                / ((ma * ma + mb * mb + C1) * (va + vb + C2));
            n += 1;
            x += stride;
        }
        y += stride;
    }
    if n == 0 {
        1.0
    } else {
        (total / n as f64) as f32
    }
}

/// Luma (Rec. 709 weights) of an RGB plane, for comparing colour images.
pub fn luma(img: &Plane<[f32; 3]>) -> Plane<f32> {
    img.map(|p| 0.2126 * p[0] + 0.7152 * p[1] + 0.0722 * p[2])
}

/// Root-mean-square difference.
pub fn rms_diff(a: &Plane<f32>, b: &Plane<f32>) -> f32 {
    let s: f64 = a
        .data
        .iter()
        .zip(&b.data)
        .map(|(x, y)| ((x - y) as f64).powi(2))
        .sum();
    (s / a.data.len() as f64).sqrt() as f32
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identical_images_score_perfectly() {
        let a = Plane::from_vec(16, 16, (0..256).map(|v| v as f32 / 255.0).collect());
        assert_eq!(psnr(&a, &a), f32::INFINITY);
        assert!((ssim(&a, &a) - 1.0).abs() < 1e-6);
    }

    #[test]
    fn noise_lowers_both_scores() {
        let a = Plane::from_vec(16, 16, (0..256).map(|v| v as f32 / 255.0).collect());
        let b = Plane::from_vec(
            16,
            16,
            a.data
                .iter()
                .enumerate()
                .map(|(i, v)| v + if i % 2 == 0 { 0.05 } else { -0.05 })
                .collect(),
        );
        assert!((psnr(&a, &b) - 26.02).abs() < 0.1);
        assert!(ssim(&a, &b) < 0.95);
    }
}
