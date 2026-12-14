// SPDX-License-Identifier: Apache-2.0
//! Robust multi-frame merge of aligned Bayer frames.
//!
//! Each frame's four CFA site planes are warped onto the reference with the per-pixel motion
//! field from `calotype-align`, then averaged with weights that fall to zero where the local
//! difference to the reference exceeds what noise explains (ghost rejection), times a per-tile
//! weight for how sharp the frame is there relative to the reference ([`sharpness_weights`]),
//! so an aligned but blurred tile counts less (#101).
//!
//! ponytail: spatial-domain robust weights. The Wiener (frequency-domain) merge of
//! Hasinoff et al. is the upgrade path if goldens show residual noise at edges.

pub mod hot_pixels;

use calotype_align::TileOffsets;
use calotype_image::bayer::{join_sites, sample_bilinear, split_sites};
use calotype_image::{BayerPlane, Plane};
use rayon::prelude::*;
use std::borrow::Cow;

#[derive(Clone, Debug)]
pub struct MergeParams {
    /// Noise model on normalised samples: variance = `noise[0] * x + noise[1]`.
    pub noise: [f32; 2],
    /// Normalised local difference (1.0 = pure noise) below which a frame gets full weight.
    pub full_weight_below: f32,
    /// ... and above which it gets zero weight.
    pub zero_weight_above: f32,
    /// Exponent on a frame's per-tile sharpness ratio (see [`sharpness_weights`]); 0 = off.
    pub sharpness_power: f32,
}

impl MergeParams {
    pub fn with_noise(noise: [f32; 2]) -> Self {
        Self {
            noise,
            full_weight_below: 2.0,
            zero_weight_above: 4.0,
            sharpness_power: SHARPNESS_POWER,
        }
    }
}

/// Chosen on real handheld bursts (docs/tests/sharp-tile-merge.md).
pub const SHARPNESS_POWER: f32 = 2.0;

pub struct MergedRaw {
    pub data: BayerPlane<f32>,
    /// Mean total weight per pixel: 1.0 = reference only, N = every frame fully used.
    pub effective_frames: f32,
}

/// Merges a burst of `offsets.len()` normalised mosaics (same size) onto frame `reference`.
/// `frame(i)` yields frame `i`; it is called once per frame, so callers can produce frames
/// on demand and only one is held at a time. `offsets[i]` maps reference half-resolution
/// pixels into frame `i`; the reference's own entry is ignored. `sharp[i]` holds frame `i`'s
/// per-tile weight on the grid of `offsets[i]` ([`sharpness_weights`]).
pub fn merge<'a>(
    frame: &dyn Fn(usize) -> Cow<'a, BayerPlane<f32>>,
    reference: usize,
    offsets: &[TileOffsets],
    sharp: &[Vec<f32>],
    params: &MergeParams,
) -> MergedRaw {
    assert_eq!(
        sharp.len(),
        offsets.len(),
        "one set of sharpness weights per frame"
    );
    let ref_sites = split_sites(&frame(reference));
    let (w, h) = (ref_sites[0].width, ref_sites[0].height);
    let ref_luma = luma(&ref_sites);

    let mut acc: [Plane<f32>; 4] = ref_sites.clone();
    let mut wsum = Plane::new(w, h, 1.0f32);

    for (i, off) in offsets.iter().enumerate() {
        if i == reference {
            continue;
        }
        let sites = split_sites(&frame(i));
        // Warp the frame's sites onto the reference grid.
        let warped: [Plane<f32>; 4] = std::array::from_fn(|s| {
            let data = (0..w * h)
                .into_par_iter()
                .map(|k| {
                    let (x, y) = ((k % w) as f32, (k / w) as f32);
                    let o = off.at(x, y);
                    sample_bilinear(&sites[s], x + o[0], y + o[1])
                })
                .collect();
            Plane::from_vec(w, h, data)
        });
        let wl = luma(&warped);
        let weights = robust_weights(&ref_luma, &wl, off, &sharp[i], params);
        for s in 0..4 {
            acc[s]
                .data
                .par_iter_mut()
                .zip(&warped[s].data)
                .zip(&weights.data)
                .for_each(|((a, v), wt)| *a += wt * v);
        }
        wsum.data
            .par_iter_mut()
            .zip(&weights.data)
            .for_each(|(a, wt)| *a += wt);
    }

    for p in acc.iter_mut() {
        p.data
            .par_iter_mut()
            .zip(&wsum.data)
            .for_each(|(a, ws)| *a /= ws);
    }
    let effective_frames =
        wsum.data.iter().map(|&v| v as f64).sum::<f64>() / wsum.data.len().max(1) as f64;
    MergedRaw {
        data: join_sites(&acc),
        effective_frames: effective_frames as f32,
    }
}

fn luma(sites: &[Plane<f32>; 4]) -> Plane<f32> {
    let data = (0..sites[0].data.len())
        .map(|k| 0.25 * (sites[0].data[k] + sites[1].data[k] + sites[2].data[k] + sites[3].data[k]))
        .collect();
    Plane::from_vec(sites[0].width, sites[0].height, data)
}

/// Per-pixel weight from the mean squared difference over a 3×3 window, normalised by the
/// noise variance expected for the difference of two noisy luma samples, times the frame's
/// sharpness weight interpolated between tile centres.
fn robust_weights(
    reference: &Plane<f32>,
    frame: &Plane<f32>,
    off: &TileOffsets,
    sharp: &[f32],
    p: &MergeParams,
) -> Plane<f32> {
    let (w, h) = (reference.width, reference.height);
    let data = (0..w * h)
        .into_par_iter()
        .map(|k| {
            let (x, y) = ((k % w) as isize, (k / w) as isize);
            let mut sq = 0.0;
            for j in -1..=1 {
                for i in -1..=1 {
                    let d = reference.get_clamped(x + i, y + j) - frame.get_clamped(x + i, y + j);
                    sq += d * d;
                }
            }
            let level = reference.get(x as usize, y as usize).max(0.0);
            // Luma averages 4 sites: variance / 4. Difference of two frames: × 2.
            let var = ((p.noise[0] * level + p.noise[1]) * 0.5).max(1e-10);
            let r = sq / 9.0 / var;
            let robust = ((p.zero_weight_above - r) / (p.zero_weight_above - p.full_weight_below))
                .clamp(0.0, 1.0);
            robust * tile_value_at(off, sharp, x as f32, y as f32)
        })
        .collect();
    Plane::from_vec(w, h, data)
}

/// A per-tile value at pixel (x, y), bilinearly interpolated between tile centres exactly as
/// [`TileOffsets::at`] interpolates offsets (and as merge.wgsl does).
fn tile_value_at(off: &TileOffsets, v: &[f32], x: f32, y: f32) -> f32 {
    let at = |tx: isize, ty: isize| {
        let tx = tx.clamp(0, off.tiles_x as isize - 1) as usize;
        let ty = ty.clamp(0, off.tiles_y as isize - 1) as usize;
        v[ty * off.tiles_x + tx]
    };
    let t = off.tile as f32;
    let (gx, gy) = ((x + 0.5) / t - 0.5, (y + 0.5) / t - 0.5);
    let (x0, y0) = (gx.floor(), gy.floor());
    let (fx, fy) = (gx - x0, gy - y0);
    let (x0, y0) = (x0 as isize, y0 as isize);
    let (a, b) = (at(x0, y0), at(x0 + 1, y0));
    let (c, d) = (at(x0, y0 + 1), at(x0 + 1, y0 + 1));
    (a * (1.0 - fx) + b * fx) * (1.0 - fy) + (c * (1.0 - fx) + d * fx) * fy
}

/// Per frame, per tile of its `offsets`: how much the frame counts for its sharpness relative
/// to the reference (#101). On the half-resolution lumas the alignment used, each tile's
/// gradient energy (central differences, as `calotype_align::sharpness`) is taken in the
/// reference and in the frame at the tile's rounded offset, and the energy that noise alone
/// explains (the variance model in `params`) is subtracted from both. With `r` = frame ÷
/// reference (at most 1) and `c` = reference signal ÷ (signal + noise), the weight is
/// `1 − c · (1 − r^power)`: a blurred tile counts less where there is detail to lose, while
/// flat tiles, where blur costs nothing and the ratio is mostly noise, keep their weight.
/// The reference's own weights are 1.
pub fn sharpness_weights(
    lumas: &[Plane<f32>],
    reference: usize,
    offsets: &[TileOffsets],
    params: &MergeParams,
) -> Vec<Vec<f32>> {
    let sharp = SharpnessRef::new(&lumas[reference], &offsets[reference], params);
    lumas
        .iter()
        .zip(offsets)
        .enumerate()
        .map(|(i, (l, off))| {
            if i == reference {
                vec![1.0; off.offsets.len()]
            } else {
                sharp.weights(l, off)
            }
        })
        .collect()
}

/// [`sharpness_weights`] one frame at a time: the reference's tile energy is computed once
/// (ADR-0042, merging each frame while the next is aligned).
pub struct SharpnessRef {
    energy: Vec<f32>,
    level: Vec<f32>,
    noise: [f32; 2],
    power: f32,
}

impl SharpnessRef {
    pub fn new(reference: &Plane<f32>, offsets: &TileOffsets, params: &MergeParams) -> Self {
        let (energy, level) = tile_energy(reference, offsets, false);
        Self {
            energy,
            level,
            noise: params.noise,
            power: params.sharpness_power,
        }
    }

    /// One frame's weight per tile, from its luma and offsets.
    pub fn weights(&self, luma: &Plane<f32>, offsets: &TileOffsets) -> Vec<f32> {
        if self.power <= 0.0 {
            return vec![1.0; offsets.offsets.len()];
        }
        let (energy, _) = tile_energy(luma, offsets, true);
        energy
            .iter()
            .zip(&self.energy)
            .zip(&self.level)
            .map(|((&ef, &er), &lv)| {
                // Luma noise variance is model / 4; gx² + gy² of central differences
                // carries four times that.
                let n = (self.noise[0] * lv.max(0.0) + self.noise[1]).max(1e-12);
                let (sr, sf) = ((er - n).max(0.0), (ef - n).max(0.0));
                if sr <= 0.0 {
                    return 1.0;
                }
                let ratio = (sf / sr).min(1.0);
                let c = sr / (sr + n);
                1.0 - c * (1.0 - ratio.powf(self.power))
            })
            .collect()
    }
}

/// Weights of 1 everywhere: the merge without sharpness weighting.
pub fn uniform_weights(offsets: &[TileOffsets]) -> Vec<Vec<f32>> {
    offsets.iter().map(|o| vec![1.0; o.offsets.len()]).collect()
}

/// Mean gradient energy and mean level per tile of `grid`; with `shifted`, the plane is read
/// at each tile's rounded offset (clamped to the plane) and the level is not needed (0). Every
/// other row is read.
fn tile_energy(p: &Plane<f32>, grid: &TileOffsets, shifted: bool) -> (Vec<f32>, Vec<f32>) {
    let (w, h) = (p.width as isize, p.height as isize);
    let row = |y: isize| &p.data[y.clamp(0, h - 1) as usize * p.width..][..p.width];
    let t = grid.tile as isize;
    (0..grid.tiles_x * grid.tiles_y)
        .into_par_iter()
        .map(|k| {
            let (tx, ty) = ((k % grid.tiles_x) as isize, (k / grid.tiles_x) as isize);
            let [dx, dy] = if shifted { grid.offsets[k] } else { [0.0; 2] };
            let (dx, dy) = (dx.round() as isize, dy.round() as isize);
            let (x0, x1) = (tx * t, ((tx + 1) * t).min(w));
            let (y0, y1) = (ty * t, ((ty + 1) * t).min(h));
            // Columns of the (shifted) tile, and whether they and their neighbours are inside.
            let (sx0, sx1) = (x0 + dx, x1 + dx);
            let inside = sx0 >= 1 && sx1 < w;
            let (mut e, mut s) = (0.0f32, 0.0f32);
            // Every other row: half the reads, and still 128 samples per 16 px tile.
            for y in (y0 + dy..y1 + dy).step_by(2) {
                let (up, mid, down) = (row(y - 1), row(y), row(y + 1));
                if inside {
                    // Central differences on slices, which vectorise.
                    let r = sx0 as usize..sx1 as usize;
                    let (left, right) =
                        (&mid[r.start - 1..r.end - 1], &mid[r.start + 1..r.end + 1]);
                    e += left
                        .iter()
                        .zip(right)
                        .zip(up[r.clone()].iter().zip(&down[r.clone()]))
                        .map(|((l, r), (u, d))| (r - l) * (r - l) + (d - u) * (d - u))
                        .sum::<f32>();
                    if !shifted {
                        s += mid[r].iter().sum::<f32>();
                    }
                } else {
                    let at = |r: &[f32], x: isize| r[x.clamp(0, w - 1) as usize];
                    for x in sx0..sx1 {
                        let gx = at(mid, x + 1) - at(mid, x - 1);
                        let gy = at(down, x) - at(up, x);
                        e += gx * gx + gy * gy;
                        s += at(mid, x);
                    }
                }
            }
            let n = ((x1 - x0) * ((y1 - y0 + 1) / 2)).max(1) as f32;
            (e / n, s / n)
        })
        .unzip()
}

/// Mean weight of each frame over its tiles, for the processing record.
pub fn mean_weights(sharp: &[Vec<f32>]) -> Vec<f32> {
    sharp
        .iter()
        .map(|w| w.iter().sum::<f32>() / w.len().max(1) as f32)
        .collect()
}

/// Estimates a signal-independent noise model from one mosaic, for files without a
/// `NoiseProfile`: robust (MAD) spread of differences between neighbouring same-site samples.
pub fn estimate_noise(mosaic: &BayerPlane<f32>) -> [f32; 2] {
    let mut d: Vec<f32> = Vec::new();
    for y in (0..mosaic.height).step_by(3) {
        for x in (0..mosaic.width.saturating_sub(2)).step_by(3) {
            d.push((mosaic.get(x, y) - mosaic.get(x + 2, y)).abs());
        }
    }
    if d.is_empty() {
        return [0.0, 1e-6];
    }
    let mid = d.len() / 2;
    let mad = *d.select_nth_unstable_by(mid, f32::total_cmp).1;
    // |a - b| of two N(0, σ²) has median 0.6745·√2·σ.
    let sigma = mad / (0.6745 * std::f32::consts::SQRT_2);
    [0.0, (sigma * sigma).max(1e-10)]
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_align::{AlignParams, align};
    use calotype_image::bayer::luma_half;
    use calotype_image::metrics::rms_diff;
    use calotype_image::synth::{self, BurstSpec, Waves};
    use calotype_image::{Cfa, RawFrame};

    fn spec(moving_square: bool) -> BurstSpec {
        BurstSpec {
            width: 256,
            height: 192,
            frames: 8,
            cfa: Cfa::Rggb,
            max_shift: 6.0,
            exposure: 0.6,
            noise: [0.002, 0.0004],
            seed: 7,
            moving_square,
        }
    }

    fn run(frames: &[RawFrame], noise: [f32; 2]) -> MergedRaw {
        let mosaics: Vec<_> = frames.iter().map(RawFrame::normalized).collect();
        let lumas: Vec<_> = mosaics.iter().map(luma_half).collect();
        let offsets: Vec<_> = lumas
            .iter()
            .map(|l| align(&lumas[0], l, &AlignParams::default()))
            .collect();
        let params = MergeParams::with_noise(noise);
        let sharp = sharpness_weights(&lumas, 0, &offsets, &params);
        merge(
            &|i| Cow::Borrowed(&mosaics[i]),
            0,
            &offsets,
            &sharp,
            &params,
        )
    }

    /// Crop away borders, where shifted content falls outside the frame.
    fn crop(p: &Plane<f32>, m: usize) -> Plane<f32> {
        let (w, h) = (p.width - 2 * m, p.height - 2 * m);
        Plane::from_vec(
            w,
            h,
            (0..w * h).map(|k| p.get(k % w + m, k / w + m)).collect(),
        )
    }

    /// Milestone M2 acceptance: merged noise ≥ 2.5× lower than a single frame.
    #[test]
    fn merge_lowers_noise_at_least_2_5x() {
        let scene = Waves::new(3);
        let s = spec(false);
        let (frames, _) = synth::burst(&scene, &s);
        let clean = synth::render(&scene, &s, [0.0, 0.0], 0);
        let merged = run(&frames, s.noise);
        let single = crop(&frames[0].normalized(), 16);
        let merged_c = crop(&merged.data, 16);
        let clean_c = crop(&clean, 16);
        let (n1, n8) = (rms_diff(&single, &clean_c), rms_diff(&merged_c, &clean_c));
        let ratio = n1 / n8;
        eprintln!(
            "single {n1:.5}, merged {n8:.5}, ratio {ratio:.2}, effective frames {:.2}",
            merged.effective_frames
        );
        assert!(ratio >= 2.5, "noise reduction {ratio:.2}× < 2.5×");
    }

    /// A square moving between frames must not leave ghosts: the merged result there
    /// stays close to the reference frame.
    #[test]
    fn rejects_moving_objects() {
        let scene = Waves::new(5);
        let s = spec(true);
        let (frames, _) = synth::burst(&scene, &s);
        let merged = run(&frames, s.noise);
        let reference_clean = synth::render(&scene, &s, [0.0, 0.0], 0);
        // The reference's square: x from 0.2·w, y from 0.3·h, size 0.15·min(w, h).
        let (x0, y0, sz) = (
            (256.0 * 0.2) as usize,
            (192.0 * 0.3) as usize,
            (192.0 * 0.15) as usize,
        );
        let (mut sum, mut n) = (0.0f32, 0);
        for y in y0 + 2..y0 + sz - 2 {
            for x in x0 + 2..x0 + sz - 2 {
                sum += (merged.data.get(x, y) - reference_clean.get(x, y)).abs();
                n += 1;
            }
        }
        let err = sum / n as f32;
        // Pure noise (σ ≈ 0.04 here) gives a mean |error| ≈ 0.03; blending in the
        // background, which differs by ≥ 0.2, would raise it well above 0.06.
        assert!(
            err < 0.06,
            "ghost: mean error {err:.3} inside the moving square"
        );
    }

    /// Same-site box blur of a mosaic (radius 2 sites = 4 Bayer pixels): a shaken frame.
    fn blur(m: &BayerPlane<f32>) -> BayerPlane<f32> {
        let data = (0..m.data.len())
            .map(|k| {
                let (x, y) = ((k % m.width) as isize, (k / m.width) as isize);
                let mut s = 0.0;
                for j in -2..=2 {
                    for i in -2..=2 {
                        s += m.get_clamped(x + 2 * i, y + 2 * j);
                    }
                }
                s / 25.0
            })
            .collect();
        Plane::from_vec(m.width, m.height, data)
    }

    /// #101: half the frames blurred. The sharpness weights give them less weight than the
    /// sharp ones, and the merge lands closer to the clean scene than without the weights.
    #[test]
    fn blurred_frames_count_less() {
        let scene = Waves::new(3);
        let s = spec(false);
        let (frames, _) = synth::burst(&scene, &s);
        let clean = crop(&synth::render(&scene, &s, [0.0, 0.0], 0), 16);
        let mosaics: Vec<_> = frames
            .iter()
            .enumerate()
            .map(|(i, f)| {
                let m = f.normalized();
                if i % 2 == 1 { blur(&m) } else { m }
            })
            .collect();
        let lumas: Vec<_> = mosaics.iter().map(luma_half).collect();
        let offsets = calotype_align::align_burst(&lumas, 0, &AlignParams::default());
        let params = MergeParams::with_noise(s.noise);
        let sharp = sharpness_weights(&lumas, 0, &offsets, &params);
        let means = mean_weights(&sharp);
        eprintln!("mean weights {means:.2?}");
        assert_eq!(means[0], 1.0);
        let (sharp_min, blurred_max) = (
            (2..8).step_by(2).map(|i| means[i]).fold(1.0f32, f32::min),
            (1..8).step_by(2).map(|i| means[i]).fold(0.0f32, f32::max),
        );
        assert!(
            blurred_max < sharp_min - 0.2,
            "blurred frames {blurred_max:.2} vs sharp {sharp_min:.2}"
        );
        let err = |w: &[Vec<f32>]| {
            let m = merge(&|i| Cow::Borrowed(&mosaics[i]), 0, &offsets, w, &params);
            rms_diff(&crop(&m.data, 16), &clean)
        };
        let (with, without) = (err(&sharp), err(&uniform_weights(&offsets)));
        eprintln!("rms error with sharpness weights {with:.5}, without {without:.5}");
        assert!(with < without, "{with:.5} ≥ {without:.5}");
    }

    #[test]
    fn single_frame_merge_is_identity() {
        let (frames, _) = synth::burst(
            &Waves::new(1),
            &BurstSpec {
                frames: 1,
                ..spec(false)
            },
        );
        let m = run(&frames, [0.002, 0.0004]);
        assert_eq!(m.data, frames[0].normalized());
        assert_eq!(m.effective_frames, 1.0);
    }

    #[test]
    fn estimates_flat_field_noise() {
        let mut rng = synth::Rng::new(9);
        let sigma = 0.02;
        let p = Plane::from_vec(
            200,
            200,
            (0..40_000).map(|_| 0.5 + sigma * rng.normal()).collect(),
        );
        let est = estimate_noise(&p)[1].sqrt();
        assert!((est - sigma).abs() < 0.002, "estimated σ {est}");
    }
}
