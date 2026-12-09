// SPDX-License-Identifier: Apache-2.0
//! Bayer helpers: half-resolution luma and per-site planes.

use rayon::prelude::*;

use crate::{BayerPlane, Plane};

/// Mean of each 2×2 quad: a half-resolution luma-like plane, independent of the CFA.
pub fn luma_half(m: &BayerPlane<f32>) -> Plane<f32> {
    let (w, h) = (m.width / 2, m.height / 2);
    let mut out = Plane::new(w, h, 0.0);
    out.data
        .par_chunks_mut(w.max(1))
        .enumerate()
        .for_each(|(y, row)| {
            for (x, o) in row.iter_mut().enumerate() {
                let s = m.get(2 * x, 2 * y)
                    + m.get(2 * x + 1, 2 * y)
                    + m.get(2 * x, 2 * y + 1)
                    + m.get(2 * x + 1, 2 * y + 1);
                *o = s * 0.25;
            }
        });
    out
}

/// Splits a mosaic into its four half-resolution site planes, in [`crate::Cfa::site`] order.
pub fn split_sites(m: &BayerPlane<f32>) -> [Plane<f32>; 4] {
    let (w, h) = (m.width / 2, m.height / 2);
    std::array::from_fn(|s| {
        let (ox, oy) = (s & 1, s >> 1);
        let mut p = Plane::new(w, h, 0.0);
        p.data
            .par_chunks_mut(w.max(1))
            .enumerate()
            .for_each(|(y, row)| {
                for (x, o) in row.iter_mut().enumerate() {
                    *o = m.get(2 * x + ox, 2 * y + oy);
                }
            });
        p
    })
}

/// Inverse of [`split_sites`].
pub fn join_sites(sites: &[Plane<f32>; 4]) -> BayerPlane<f32> {
    let (w, h) = (sites[0].width, sites[0].height);
    let mut m = Plane::new(w * 2, h * 2, 0.0);
    for (s, p) in sites.iter().enumerate() {
        let (ox, oy) = (s & 1, s >> 1);
        for y in 0..h {
            for x in 0..w {
                m.set(2 * x + ox, 2 * y + oy, p.get(x, y));
            }
        }
    }
    m
}

/// Bilinear sample with clamped edges.
#[inline]
pub fn sample_bilinear(p: &Plane<f32>, x: f32, y: f32) -> f32 {
    let (x0, y0) = (x.floor(), y.floor());
    let (fx, fy) = (x - x0, y - y0);
    let (x0, y0) = (x0 as isize, y0 as isize);
    let a = p.get_clamped(x0, y0);
    let b = p.get_clamped(x0 + 1, y0);
    let c = p.get_clamped(x0, y0 + 1);
    let d = p.get_clamped(x0 + 1, y0 + 1);
    (a * (1.0 - fx) + b * fx) * (1.0 - fy) + (c * (1.0 - fx) + d * fx) * fy
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn split_then_join_is_identity() {
        let m = Plane::from_vec(4, 4, (0..16).map(|v| v as f32).collect());
        assert_eq!(join_sites(&split_sites(&m)), m);
    }

    #[test]
    fn bilinear_interpolates_between_samples() {
        let p = Plane::from_vec(2, 1, vec![0.0, 1.0]);
        assert_eq!(sample_bilinear(&p, 0.25, 0.0), 0.25);
        assert_eq!(sample_bilinear(&p, -3.0, 0.0), 0.0);
        assert_eq!(sample_bilinear(&p, 5.0, 0.0), 1.0);
    }
}
