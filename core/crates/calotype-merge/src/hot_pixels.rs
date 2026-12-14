// SPDX-License-Identifier: Apache-2.0
//! Hot pixels in long exposures (#76, docs/superpowers/specs/2026-12-14-night-mode-design.md).
//!
//! A phone has no shutter to take a dark frame, so hot pixels are found across the burst: a
//! site far above its four nearest same-colour neighbours in every frame, with the sites next to
//! it not raised, is the sensor, not the scene (a star moves between frames; a lamp is wider
//! than one site). Only the merged
//! mosaic is fixed, with the median of those neighbours; the frames are read, never changed.

use calotype_image::{BayerPlane, RawFrame};
use rayon::prelude::*;

/// How far above its neighbours' median a site must be, in that level's noise σ.
pub const HOT_SIGMA: f32 = 8.0;
/// A next site (another colour) this far above its own neighbours means real light, not one hot site.
pub const SPREAD_SIGMA: f32 = 3.0;
/// Hot pixels are looked for only when the frames are at least this long.
pub const HOT_MIN_EXPOSURE_NS: u64 = 250_000_000;

/// Median of the same-colour neighbours two sites away (up to four; fewer at the edges).
fn neighbour_median(
    at: impl Fn(usize, usize) -> f32,
    w: usize,
    h: usize,
    x: usize,
    y: usize,
) -> f32 {
    let mut v = [0.0f32; 4];
    let mut n = 0;
    for (dx, dy) in [(-2isize, 0isize), (2, 0), (0, -2), (0, 2)] {
        let (nx, ny) = (x as isize + dx, y as isize + dy);
        if nx >= 0 && ny >= 0 && (nx as usize) < w && (ny as usize) < h {
            v[n] = at(nx as usize, ny as usize);
            n += 1;
        }
    }
    let v = &mut v[..n];
    v.sort_by(f32::total_cmp);
    if n % 2 == 1 {
        v[n / 2]
    } else {
        (v[n / 2 - 1] + v[n / 2]) / 2.0
    }
}

/// Sites (x, y) of the sensor that are hot in every frame of `burst`, sorted; `noise` is the
/// variance model on normalised samples (`noise[0] * x + noise[1]`).
pub fn find_hot_pixels(burst: &[&RawFrame], noise: [f32; 2]) -> Vec<(u32, u32)> {
    let Some(&first) = burst.first() else {
        return Vec::new();
    };
    let (w, h) = (first.data.width, first.data.height);
    let hot_in = |f: &RawFrame, x: usize, y: usize| {
        // As `RawFrame::normalized`.
        let at = |x: usize, y: usize| {
            let b = f.black[calotype_image::Cfa::site(x, y)];
            (f32::from(f.data.get(x, y)) - b) / (f.white - b)
        };
        let above = |x: usize, y: usize, k: f32| {
            let m = neighbour_median(at, w, h, x, y);
            at(x, y) > m + k * (noise[0] * m.max(0.0) + noise[1]).max(0.0).sqrt()
        };
        // A hot pixel is one site; a lamp or a lit window on a tripod also brightens the sites
        // next to it (other colours), each judged against its own colour.
        let spread = || {
            [(-1isize, 0isize), (1, 0), (0, -1), (0, 1)]
                .iter()
                .any(|&(dx, dy)| {
                    let (nx, ny) = (x as isize + dx, y as isize + dy);
                    nx >= 0
                        && ny >= 0
                        && (nx as usize) < w
                        && (ny as usize) < h
                        && above(nx as usize, ny as usize, SPREAD_SIGMA)
                })
        };
        above(x, y, HOT_SIGMA) && !spread()
    };
    let mut sites: Vec<(u32, u32)> = (0..w * h)
        .into_par_iter()
        .filter(|&i| hot_in(first, i % w, i / w))
        .map(|i| ((i % w) as u32, (i / w) as u32))
        .collect();
    for &f in &burst[1..] {
        sites.retain(|&(x, y)| hot_in(f, x as usize, y as usize));
    }
    sites.sort_unstable();
    sites
}

/// Replaces each of `sites` in the merged mosaic with the median of its same-colour neighbours.
pub fn fix_hot_pixels(mosaic: &mut BayerPlane<f32>, sites: &[(u32, u32)]) {
    let (w, h) = (mosaic.width, mosaic.height);
    for &(x, y) in sites {
        let (x, y) = (x as usize, y as usize);
        let m = neighbour_median(|nx, ny| mosaic.get(nx, ny), w, h, x, y);
        mosaic.set(x, y, m);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::{Cfa, Plane};

    const W: usize = 64;
    const NOISE: [f32; 2] = [5e-4, 1e-5];
    const LEVEL: f32 = 0.2;

    /// Deterministic Gaussian noise (Box–Muller on an LCG).
    struct Rng(u64);
    impl Rng {
        fn uniform(&mut self) -> f32 {
            self.0 = self
                .0
                .wrapping_mul(6364136223846793005)
                .wrapping_add(1442695040888963407);
            ((self.0 >> 40) as f32 + 0.5) / (1u64 << 24) as f32
        }
        fn gauss(&mut self) -> f32 {
            let (a, b) = (self.uniform(), self.uniform());
            (-2.0 * a.ln()).sqrt() * (std::f32::consts::TAU * b).cos()
        }
    }

    fn sigma() -> f32 {
        (NOISE[0] * LEVEL + NOISE[1]).sqrt()
    }

    /// 12 flat frames with noise; `bright(frame, x, y)` adds that many σ.
    fn burst(bright: impl Fn(usize, usize, usize) -> f32) -> Vec<RawFrame> {
        let mut rng = Rng(7);
        (0..12)
            .map(|f| {
                let data = (0..W * W)
                    .map(|i| {
                        let (x, y) = (i % W, i / W);
                        let v = LEVEL + sigma() * (rng.gauss() + bright(f, x, y));
                        (64.0 + v.clamp(0.0, 1.0) * (1023.0 - 64.0)).round() as u16
                    })
                    .collect();
                RawFrame {
                    data: Plane::from_vec(W, W, data),
                    cfa: Cfa::Rggb,
                    black: [64.0; 4],
                    white: 1023.0,
                    exposure_ns: 1_000_000_000,
                    iso: 100,
                    timestamp_ns: f as u64,
                    color_matrix: [1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0],
                    as_shot_neutral: [1.0; 3],
                    device: String::new(),
                    noise: Some(NOISE),
                    focus_position: None,
                    ois_on: None,
                    exposure_compensation_ev: None,
                    metering_point: None,
                    predicted_blur_px: None,
                }
            })
            .collect()
    }

    #[test]
    fn fixed_bright_site_in_every_frame_is_hot() {
        let b = burst(|_, x, y| if (x, y) == (20, 30) { 20.0 } else { 0.0 });
        assert_eq!(
            find_hot_pixels(&b.iter().collect::<Vec<_>>(), NOISE),
            vec![(20, 30)]
        );
    }

    #[test]
    fn bright_in_one_frame_only_is_not_hot() {
        let b = burst(|f, x, y| {
            if f == 5 && (x, y) == (20, 30) {
                20.0
            } else {
                0.0
            }
        });
        assert_eq!(
            find_hot_pixels(&b.iter().collect::<Vec<_>>(), NOISE),
            Vec::<(u32, u32)>::new()
        );
    }

    #[test]
    fn moving_point_is_not_hot() {
        // A star: 1 px further every 4 frames, 3 px over the burst.
        let b = burst(|f, x, y| {
            if (x, y) == (20 + f / 4, 30) {
                20.0
            } else {
                0.0
            }
        });
        assert_eq!(
            find_hot_pixels(&b.iter().collect::<Vec<_>>(), NOISE),
            Vec::<(u32, u32)>::new()
        );
    }

    #[test]
    fn static_point_light_is_not_hot() {
        // A street lamp on a tripod: still in every frame, but wider than one site, so the
        // sites next to its centre (other colours) are bright too.
        let b = burst(|_, x, y| {
            if (19..=21).contains(&x) && (29..=31).contains(&y) {
                20.0
            } else {
                0.0
            }
        });
        assert_eq!(
            find_hot_pixels(&b.iter().collect::<Vec<_>>(), NOISE),
            Vec::<(u32, u32)>::new()
        );
    }

    #[test]
    fn fix_replaces_with_same_colour_median() {
        let mut m = Plane::new(W, W, LEVEL);
        for (x, y, v) in [(18, 30, 0.1), (22, 30, 0.2), (20, 28, 0.3), (20, 32, 0.4)] {
            m.set(x, y, v);
        }
        m.set(20, 30, 0.9);
        fix_hot_pixels(&mut m, &[(20, 30)]);
        assert!((m.get(20, 30) - 0.25).abs() < 1e-6, "{}", m.get(20, 30));
    }

    #[test]
    fn edges_are_safe() {
        let b = burst(|_, x, y| {
            if (x, y) == (0, 0) || (x, y) == (63, 63) {
                20.0
            } else {
                0.0
            }
        });
        let sites = find_hot_pixels(&b.iter().collect::<Vec<_>>(), NOISE);
        assert_eq!(sites, vec![(0, 0), (63, 63)]);
        let mut m = Plane::new(W, W, LEVEL);
        m.set(0, 0, 0.9);
        m.set(63, 63, 0.9);
        fix_hot_pixels(&mut m, &sites);
        assert!((m.get(0, 0) - LEVEL).abs() < 1e-6 && (m.get(63, 63) - LEVEL).abs() < 1e-6);
    }
}
