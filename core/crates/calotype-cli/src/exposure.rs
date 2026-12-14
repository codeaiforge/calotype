// SPDX-License-Identifier: Apache-2.0
//! `calotype exposure`: what a longer or shorter exposure per frame would have given a real burst
//! (#97, docs/tests/burst-exposure.md). A frame k times longer at 1/k the ISO collects the light of
//! k consecutive frames: their unaligned mean is that frame, with the blur the hand (and OIS)
//! really left over k frame times.

use anyhow::{Context, Result, bail};
use calotype_image::{Plane, RawFrame};
use calotype_pipeline::burst_exposure::{self, Scene};

/// Gradient energy that is not noise: mean (gx² + gy²) of central differences, less what the
/// noise model predicts for it (S·x + O per pixel, ÷ `frames` averaged).
fn signal_energy(p: &Plane<f32>, noise: [f32; 2], frames: usize) -> f64 {
    let (mut g, mut n) = (0.0f64, 0.0f64);
    for y in 1..p.height - 1 {
        for x in 1..p.width - 1 {
            let gx = p.get(x + 1, y) - p.get(x - 1, y);
            let gy = p.get(x, y + 1) - p.get(x, y - 1);
            g += f64::from(gx * gx + gy * gy);
            n += f64::from(noise[0] * p.get(x, y).max(0.0) + noise[1]);
        }
    }
    let px = ((p.width - 2) * (p.height - 2)) as f64;
    (g - n / frames as f64) / px
}

/// Measured ÷ modelled noise: median over pixels of (a − b)² ÷ 2v, v = the luma's model variance,
/// over the median of χ²(1) (0.455). Two consecutive frames: the scene cancels, motion is an outlier.
fn noise_check(a: &Plane<f32>, b: &Plane<f32>, noise: [f32; 2]) -> f32 {
    let mut r: Vec<f32> = a
        .data
        .iter()
        .zip(&b.data)
        .step_by(5)
        .map(|(&x, &y)| {
            let v = (noise[0] * x.max(0.0) + noise[1]) / 4.0;
            (x - y) * (x - y) / (2.0 * v.max(1e-12))
        })
        .collect();
    let m = r.len() / 2;
    *r.select_nth_unstable_by(m, f32::total_cmp).1 / 0.455
}

/// Share of 2×2 sites whose brightest sample reaches 98 % of the white level.
fn clipped(frame: &RawFrame) -> f32 {
    let p = &frame.data;
    let at = frame.black[0] + 0.98 * (frame.white - frame.black[0]);
    let (w, h) = (p.width / 2, p.height / 2);
    let mut c = 0usize;
    for y in 0..h {
        for x in 0..w {
            let m = [(0, 0), (1, 0), (0, 1), (1, 1)]
                .iter()
                .map(|&(dx, dy)| p.get(2 * x + dx, 2 * y + dy))
                .max()
                .unwrap_or(0);
            c += usize::from(f32::from(m) >= at);
        }
    }
    c as f32 / (w * h).max(1) as f32
}

fn mean(p: &[&Plane<f32>]) -> Plane<f32> {
    let mut out = Plane::new(p[0].width, p[0].height, 0.0f32);
    for q in p {
        for (o, v) in out.data.iter_mut().zip(&q.data) {
            *o += v / p.len() as f32;
        }
    }
    out
}

pub fn run(inputs: &[std::path::PathBuf], motion_deg_s: f32, ois: bool) -> Result<()> {
    let burst = inputs
        .iter()
        .map(|p| calotype_dng::read_dng(p).with_context(|| format!("reading {}", p.display())))
        .collect::<Result<Vec<_>>>()?;
    let first = &burst[0];
    let Some(noise) = first.noise else {
        bail!("no noise profile in the DNG")
    };
    let lumas: Vec<Plane<f32>> = burst.iter().map(RawFrame::luma_half).collect();
    let t0 = first.exposure_ns as f32 / 1e6;
    let checks: Vec<f32> = lumas
        .windows(2)
        .map(|w| noise_check(&w[0], &w[1], noise))
        .collect();
    let mut clip: Vec<f32> = burst.iter().map(clipped).collect();
    clip.sort_by(f32::total_cmp);
    println!(
        "burst: {} frames, ISO {}, {t0:.1} ms, noise S {:.3e} O {:.3e}; measured/model noise {:.2}; clipped share {:.4} %",
        burst.len(),
        first.iso,
        noise[0],
        noise[1],
        median(&checks),
        clip[clip.len() / 2] * 100.0
    );
    // Measured: the mean of k consecutive frames is one frame k × as long at 1/k the ISO.
    let e1 = lumas
        .iter()
        .map(|l| signal_energy(l, noise, 1))
        .sum::<f64>()
        / lumas.len() as f64;
    for k in 1..=(burst.len() / 2).min(6) {
        let groups: Vec<f64> = (0..burst.len() / k)
            .map(|g| {
                let m = mean(&lumas[g * k..(g + 1) * k].iter().collect::<Vec<_>>());
                signal_energy(&m, noise, k)
            })
            .collect();
        let e = groups.iter().sum::<f64>() / groups.len() as f64;
        let one =
            calotype_pipeline::shadow_noise(&lumas[0], first, [noise[0] / k as f32, noise[1]]);
        println!(
            "measured {:>5.0} ms (k={k}): detail {:.3} of one frame; one-frame shadow noise {one:.2}",
            t0 * k as f32,
            e / e1
        );
    }
    // Modelled: the rule's prediction at each exposure, same brightness (ISO × exposure kept).
    let scene = Scene {
        ae_exposure_ns: first.exposure_ns,
        ae_iso: first.iso,
        frame_time_ns: first.exposure_ns,
        motion_deg_s: Some(motion_deg_s),
        ois_on: ois,
        focal_px: burst_exposure::FOCAL_PX_REDMI_MAIN,
        iso_min: 50,
        exposure_max_ns: 400_000_000,
        mode: burst_exposure::Mode::Photo,
    };
    for ms in [70u64, 100, 150, 250, 400] {
        let t = ms * 1_000_000;
        let s = noise[0] * first.exposure_ns as f32 / t as f32;
        let one = calotype_pipeline::shadow_noise(&lumas[0], first, [s, noise[1]]);
        let n = burst_exposure::frames_in(t);
        println!(
            "model {ms:>4} ms: ISO {:>5.0}, blur {:.1} px, one-frame shadow noise {one:.2}, {n} frames in {:.2} s: {:.2} merged",
            first.iso as f32 * first.exposure_ns as f32 / t as f32,
            burst_exposure::blur_px(&scene, t),
            n as f32 * ms as f32 / 1e3,
            one / (n as f32).sqrt()
        );
    }
    let plan = burst_exposure::plan(&scene);
    println!("rule: {plan:?}");
    Ok(())
}

fn median(v: &[f32]) -> f32 {
    let mut v = v.to_vec();
    v.sort_by(f32::total_cmp);
    v.get(v.len() / 2).copied().unwrap_or(f32::NAN)
}
