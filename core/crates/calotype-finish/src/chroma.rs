// SPDX-License-Identifier: Apache-2.0
//! Colour noise in dim scenes (#122, ADR-0045): the blotches of purple and green a room under a
//! lamp leaves in skin and walls once brightened. Only colour is smoothed; luma, where the detail
//! is, is left exactly as it was.

use calotype_image::{Plane, Rgb16Image};
use rayon::prelude::*;

use crate::{local, look::box_mean, luma};

/// The colour is fitted at 1/`SCALE` of the size: each block's mean already averages 16 pixels'
/// noise away, and a 12 MP photo's planes stay under 3 MB each.
pub const SCALE: usize = 4;
/// The fit's window radius there (so 4 × 2 = 8 px at full size, beyond JPEG's own colour blur).
pub const RADIUS: usize = 2;
/// Regulariser (16-bit luma², about 2 % of white): where luma varies less than this, colour is
/// taken as flat and averaged; across a real edge it follows the luma, so the edge stays.
pub const EPS: f32 = (0.02 * 65_535.0) * (0.02 * 65_535.0);

/// Colour (B − Y, R − Y) smoothed with a guided filter (He et al. 2010) whose guide is the luma:
/// in each window colour is fitted as `a · Y + b`, so it follows luma edges and is averaged where
/// luma is flat. `strength` (0..1) blends the result in: 0 leaves the image exactly as it was.
/// Luma is kept: G is solved from it.
pub fn denoise(img: &mut Rgb16Image, strength: f32) {
    let (w, h) = (img.width, img.height);
    if strength <= 0.0 || w < SCALE * (2 * RADIUS + 1) || h < SCALE * (2 * RADIUS + 1) {
        return;
    }
    let (sw, sh) = (w.div_ceil(SCALE), h.div_ceil(SCALE));
    // Block means of luma and the two colour differences.
    let blocks: Vec<[f32; 3]> = (0..sw * sh)
        .into_par_iter()
        .map(|i| {
            let (bx, by) = (i % sw * SCALE, i / sw * SCALE);
            let mut sum = [0.0f32; 3];
            let mut n = 0.0;
            for y in by..(by + SCALE).min(h) {
                for x in bx..(bx + SCALE).min(w) {
                    let p = img.data[y * w + x].map(f32::from);
                    let l = luma(p);
                    sum[0] += l;
                    sum[1] += p[2] - l;
                    sum[2] += p[0] - l;
                    n += 1.0;
                }
            }
            sum.map(|v| v / n)
        })
        .collect();
    let plane = |k: usize| Plane::from_vec(sw, sh, blocks.iter().map(|b| b[k]).collect());
    let y = plane(0);
    let fit = |p: &Plane<f32>| -> (Plane<f32>, Plane<f32>) {
        let my = box_mean(&y, RADIUS);
        let mp = box_mean(p, RADIUS);
        let yp = box_mean(
            &Plane::from_vec(
                sw,
                sh,
                y.data.iter().zip(&p.data).map(|(a, b)| a * b).collect(),
            ),
            RADIUS,
        );
        let yy = box_mean(&y.map(|v| v * v), RADIUS);
        let (a, b): (Vec<f32>, Vec<f32>) = (0..sw * sh)
            .map(|i| {
                let var = yy.data[i] - my.data[i] * my.data[i];
                let a = (yp.data[i] - my.data[i] * mp.data[i]) / (var + EPS);
                (a, mp.data[i] - a * my.data[i])
            })
            .unzip();
        (
            box_mean(&Plane::from_vec(sw, sh, a), RADIUS),
            box_mean(&Plane::from_vec(sw, sh, b), RADIUS),
        )
    };
    let (ab, bb) = fit(&plane(1));
    let (ar, br) = fit(&plane(2));
    let s = strength.min(1.0);
    // Each small row is interpolated once per image row, each pixel then costs two multiply-adds
    // per plane (as the look's samplers, #93).
    let sampler = local::RowSampler::new(sw, w, h);
    let planes = [&ab, &bb, &ar, &br];
    img.data.par_chunks_mut(w).enumerate().for_each_init(
        || std::array::from_fn::<Vec<f32>, 4, _>(|_| Vec::with_capacity(sw)),
        |rows, (yy, row)| {
            for (r, p) in rows.iter_mut().zip(planes) {
                sampler.row(p, yy, r);
            }
            for (x, px) in row.iter_mut().enumerate() {
                let p = px.map(f32::from);
                let l = luma(p);
                let at = |k: usize| sampler.at(&rows[k], x);
                let (cb, cr) = (p[2] - l, p[0] - l);
                let cb = cb + s * (at(0) * l + at(1) - cb);
                let cr = cr + s * (at(2) * l + at(3) - cr);
                let (r, b) = (l + cr, l + cb);
                let g = (l - 0.2126 * r - 0.0722 * b) / 0.7152;
                *px = [r, g, b].map(|v| v.round().clamp(0.0, 65_535.0) as u16);
            }
        },
    );
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::{Plane, synth::Rng};

    const LUMA: [f32; 3] = [0.2126, 0.7152, 0.0722];

    fn luma(p: [u16; 3]) -> f32 {
        (0..3).map(|c| LUMA[c] * f32::from(p[c])).sum()
    }

    /// Mid-grey with colour noise only: red and blue moved apart, green balancing them so the
    /// luma stays the same.
    fn colour_noise(w: usize, h: usize, sigma: f32) -> Rgb16Image {
        let mut rng = Rng::new(3);
        Plane::from_vec(
            w,
            h,
            (0..w * h)
                .map(|_| {
                    let (r, b) = (sigma * rng.normal(), sigma * rng.normal());
                    let g = -(LUMA[0] * r + LUMA[2] * b) / LUMA[1];
                    [30_000.0 + r, 30_000.0 + g, 30_000.0 + b].map(|v| v.round() as u16)
                })
                .collect(),
        )
    }

    fn chroma_sd(img: &Rgb16Image) -> f32 {
        let d: Vec<f32> = img
            .data
            .iter()
            .map(|p| f32::from(p[0]) - f32::from(p[2]))
            .collect();
        let m = d.iter().sum::<f32>() / d.len() as f32;
        (d.iter().map(|v| (v - m) * (v - m)).sum::<f32>() / d.len() as f32).sqrt()
    }

    #[test]
    fn colour_noise_in_a_dim_room_drops_and_luma_stays() {
        let before = colour_noise(256, 256, 800.0);
        let mut after = before.clone();
        denoise(&mut after, 1.0);
        let (sd0, sd1) = (chroma_sd(&before), chroma_sd(&after));
        assert!(sd1 < sd0 / 3.0, "colour noise {sd0} → {sd1}");
        for (a, b) in before.data.iter().zip(&after.data) {
            assert!((luma(*a) - luma(*b)).abs() <= 1.0, "luma {a:?} → {b:?}");
        }
    }

    #[test]
    fn a_colour_edge_stays_sharp() {
        // Dark red | light blue, as a sweater against a wall.
        let img = Plane::from_vec(
            128,
            64,
            (0..128 * 64)
                .map(|i| {
                    if i % 128 < 64 {
                        [20_000, 6_000, 6_000]
                    } else {
                        [40_000, 45_000, 60_000]
                    }
                })
                .collect(),
        );
        let mut out = img.clone();
        denoise(&mut out, 1.0);
        for y in 0..64 {
            for x in (0..61).chain(67..128) {
                let (a, b) = (img.data[y * 128 + x], out.data[y * 128 + x]);
                for c in 0..3 {
                    assert!(
                        (i32::from(a[c]) - i32::from(b[c])).abs() < 300,
                        "({x}, {y}): {a:?} → {b:?}"
                    );
                }
            }
        }
    }

    #[test]
    fn a_bright_scene_is_left_alone() {
        let before = colour_noise(64, 64, 800.0);
        let mut after = before.clone();
        denoise(&mut after, 0.0);
        assert_eq!(before.data, after.data);
    }
}
