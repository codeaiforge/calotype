// SPDX-License-Identifier: Apache-2.0
//! Lens distortion: a radial model fitted by the in-app calibration (calotype-calib) and the
//! correction that straightens a photo with it (`lens_correct`).
//!
//! Model, in coordinates centred on the image and divided by the half diagonal: a straight-line
//! (undistorted) point `u` is seen at `d = u · (1 + k1·r² + k2·r⁴)`, `r = |u|`. Barrel distortion,
//! as on wide lenses, has `k1 < 0`.
//!
//! ponytail: centre fixed at the image centre and no tangential terms; add them if a fitted
//! profile leaves curved lines near one side.

use calotype_image::{Plane, Rgb16Image};
use rayon::prelude::*;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct LensProfile {
    pub k1: f32,
    pub k2: f32,
}

impl LensProfile {
    pub const NONE: Self = Self { k1: 0.0, k2: 0.0 };

    #[inline]
    fn factor(&self, r2: f32) -> f32 {
        1.0 + self.k1 * r2 + self.k2 * r2 * r2
    }

    /// Undistorted → distorted, normalised coordinates.
    #[inline]
    pub fn distort(&self, u: [f32; 2]) -> [f32; 2] {
        let f = self.factor(u[0] * u[0] + u[1] * u[1]);
        [u[0] * f, u[1] * f]
    }

    /// Distorted → undistorted, normalised coordinates (fixed-point iteration; converges for the
    /// mild-to-strong distortion of phone lenses).
    pub fn undistort(&self, d: [f32; 2]) -> [f32; 2] {
        let mut u = d;
        for _ in 0..20 {
            let f = self.factor(u[0] * u[0] + u[1] * u[1]);
            u = [d[0] / f, d[1] / f];
        }
        u
    }
}

/// Pixel ↔ normalised coordinates of a `w` × `h` image: centred, divided by the half diagonal.
#[derive(Clone, Copy, Debug)]
pub struct Frame {
    cx: f32,
    cy: f32,
    norm: f32,
}

impl Frame {
    pub fn new(w: usize, h: usize) -> Self {
        let (cx, cy) = (w as f32 / 2.0, h as f32 / 2.0);
        Self {
            cx,
            cy,
            norm: (cx * cx + cy * cy).sqrt(),
        }
    }

    #[inline]
    pub fn to_norm(&self, p: [f32; 2]) -> [f32; 2] {
        [(p[0] - self.cx) / self.norm, (p[1] - self.cy) / self.norm]
    }

    #[inline]
    pub fn to_px(&self, n: [f32; 2]) -> [f32; 2] {
        [n[0] * self.norm + self.cx, n[1] * self.norm + self.cy]
    }
}

/// The largest zoom-out `s` (output point `u` samples the source at `distort(u · s)`) for which
/// every output pixel lands inside the source: no empty corners after straightening.
fn fill_scale(profile: &LensProfile, frame: &Frame, w: usize, h: usize) -> f32 {
    // Pixel centres on the border, and the range their samples must stay in.
    let (xe, ye) = (w as f32 - 0.5, h as f32 - 0.5);
    let edge: Vec<[f32; 2]> = (0..=64)
        .flat_map(|i| {
            let t = i as f32 / 64.0;
            let (x, y) = (0.5 + t * (xe - 0.5), 0.5 + t * (ye - 0.5));
            [[x, 0.5], [x, ye], [0.5, y], [xe, y]]
        })
        .map(|p| frame.to_norm(p))
        .collect();
    let inside = |s: f32| {
        edge.iter().all(|&u| {
            let p = frame.to_px(profile.distort([u[0] * s, u[1] * s]));
            (0.5 - 1e-3..=xe + 1e-3).contains(&p[0]) && (0.5 - 1e-3..=ye + 1e-3).contains(&p[1])
        })
    };
    let (mut lo, mut hi) = (0.25f32, 2.0f32);
    for _ in 0..30 {
        let mid = (lo + hi) / 2.0;
        if inside(mid) {
            lo = mid;
        } else {
            hi = mid;
        }
    }
    lo
}

/// Straightens `img` with `profile`: same size, bilinear resampling, zoomed just enough that no
/// output pixel falls outside the source. Returns the image and that zoom (1 = none).
pub fn lens_correct(img: &Rgb16Image, profile: &LensProfile) -> (Rgb16Image, f32) {
    let (w, h) = (img.width, img.height);
    let frame = Frame::new(w, h);
    let s = fill_scale(profile, &frame, w, h);
    let data = (0..w * h)
        .into_par_iter()
        .map(|i| {
            let u = frame.to_norm([(i % w) as f32 + 0.5, (i / w) as f32 + 0.5]);
            let p = frame.to_px(profile.distort([u[0] * s, u[1] * s]));
            bilinear(img, p[0] - 0.5, p[1] - 0.5)
        })
        .collect();
    (Plane::from_vec(w, h, data), s)
}

#[inline]
fn bilinear(img: &Rgb16Image, x: f32, y: f32) -> [u16; 3] {
    let (w, h) = (img.width, img.height);
    let x = x.clamp(0.0, (w - 1) as f32);
    let y = y.clamp(0.0, (h - 1) as f32);
    let (x0, y0) = (x as usize, y as usize);
    let (x1, y1) = ((x0 + 1).min(w - 1), (y0 + 1).min(h - 1));
    let (ax, ay) = (x - x0 as f32, y - y0 as f32);
    let px = |xx, yy| img.get(xx, yy).map(f32::from);
    let (a, b, c, d) = (px(x0, y0), px(x1, y0), px(x0, y1), px(x1, y1));
    std::array::from_fn(|k| {
        let top = a[k] + (b[k] - a[k]) * ax;
        let bot = c[k] + (d[k] - c[k]) * ax;
        (top + (bot - top) * ay).round() as u16
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn undistort_inverts_distort() {
        let p = LensProfile {
            k1: -0.25,
            k2: 0.05,
        };
        for u in [[0.0, 0.0], [0.3, -0.2], [0.6, 0.45], [-0.7, 0.1]] {
            let back = p.undistort(p.distort(u));
            assert!(
                (back[0] - u[0]).abs() < 1e-5 && (back[1] - u[1]).abs() < 1e-5,
                "{u:?} → {back:?}"
            );
        }
    }

    #[test]
    fn no_profile_is_the_identity_and_barrel_correction_fills_the_frame() {
        let img = Plane::from_vec(40, 30, (0..1200).map(|i| [i as u16; 3]).collect());
        let (same, s) = lens_correct(&img, &LensProfile::NONE);
        assert!((s - 1.0).abs() < 1e-3);
        assert_eq!(same.data, img.data);
        // Barrel: the source is pulled inwards, so the output can show a little more (s > 1)
        // while every pixel still comes from inside the source.
        let (_, s) = lens_correct(&img, &LensProfile { k1: -0.2, k2: 0.0 });
        assert!(s > 1.0, "{s}");
    }
}
