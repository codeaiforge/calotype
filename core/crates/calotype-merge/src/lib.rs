// SPDX-License-Identifier: Apache-2.0
//! Robust multi-frame merge of aligned Bayer frames.
//!
//! Each frame's four CFA site planes are warped onto the reference with the per-pixel motion
//! field from `calotype-align`, then averaged with weights that fall to zero where the local
//! difference to the reference exceeds what noise explains (ghost rejection).
//!
//! ponytail: spatial-domain robust weights. The Wiener (frequency-domain) merge of
//! Hasinoff et al. is the upgrade path if goldens show residual noise at edges.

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
}

impl MergeParams {
    pub fn with_noise(noise: [f32; 2]) -> Self {
        Self {
            noise,
            full_weight_below: 2.0,
            zero_weight_above: 4.0,
        }
    }
}

pub struct MergedRaw {
    pub data: BayerPlane<f32>,
    /// Mean total weight per pixel: 1.0 = reference only, N = every frame fully used.
    pub effective_frames: f32,
}

/// Merges a burst of `offsets.len()` normalised mosaics (same size) onto frame `reference`.
/// `frame(i)` yields frame `i`; it is called once per frame, so callers can produce frames
/// on demand and only one is held at a time. `offsets[i]` maps reference half-resolution
/// pixels into frame `i`; the reference's own entry is ignored.
pub fn merge<'a>(
    frame: &dyn Fn(usize) -> Cow<'a, BayerPlane<f32>>,
    reference: usize,
    offsets: &[TileOffsets],
    params: &MergeParams,
) -> MergedRaw {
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
        let weights = robust_weights(&ref_luma, &wl, params);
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
/// noise variance expected for the difference of two noisy luma samples.
fn robust_weights(reference: &Plane<f32>, frame: &Plane<f32>, p: &MergeParams) -> Plane<f32> {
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
            ((p.zero_weight_above - r) / (p.zero_weight_above - p.full_weight_below))
                .clamp(0.0, 1.0)
        })
        .collect();
    Plane::from_vec(w, h, data)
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
        merge(
            &|i| Cow::Borrowed(&mosaics[i]),
            0,
            &offsets,
            &MergeParams::with_noise(noise),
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
