// SPDX-License-Identifier: Apache-2.0
//! Compute backends behind one trait (ADR-0004).
//!
//! [`CpuBackend`] is the reference implementation (Rayon). [`WgpuBackend`] runs the merge on
//! the GPU and is only used after a start-up self-test shows it matches the CPU.
//!
//! ponytail: alignment stays on the CPU in both backends; the GPU merge is where the pixels
//! are. Move align to WGSL when on-device profiling shows it dominates. NEON intrinsics are
//! not hand-written yet: the CPU code relies on auto-vectorisation, so `unsafe` stays forbidden.

use std::borrow::Cow;
use std::fmt;

use calotype_align::{AlignParams, TileOffsets};
use calotype_image::{BayerPlane, Plane};
use calotype_merge::{MergeParams, MergedRaw};

mod wgpu_backend;
pub use wgpu_backend::WgpuBackend;

/// The compute kernels the pipeline needs.
pub trait Backend: Send + Sync {
    /// Short name for the processing record ("cpu", "wgpu/Vulkan/<adapter>").
    fn name(&self) -> String;
    /// Aligns every luma plane of a burst to `lumas[reference]` (see [`calotype_align::align`]).
    fn align_burst(
        &self,
        lumas: &[Plane<f32>],
        reference: usize,
        params: &AlignParams,
    ) -> Vec<TileOffsets>;
    /// See [`calotype_merge::merge`]: frames come from `frame(i)`, one at a time.
    fn merge<'a>(
        &self,
        frame: &dyn Fn(usize) -> Cow<'a, BayerPlane<f32>>,
        reference: usize,
        offsets: &[TileOffsets],
        params: &MergeParams,
    ) -> MergedRaw;
}

/// Reference implementation on the CPU.
pub struct CpuBackend;

impl Backend for CpuBackend {
    fn name(&self) -> String {
        "cpu".into()
    }
    fn align_burst(
        &self,
        lumas: &[Plane<f32>],
        reference: usize,
        params: &AlignParams,
    ) -> Vec<TileOffsets> {
        lumas
            .iter()
            .map(|l| calotype_align::align(&lumas[reference], l, params))
            .collect()
    }
    fn merge<'a>(
        &self,
        frame: &dyn Fn(usize) -> Cow<'a, BayerPlane<f32>>,
        reference: usize,
        offsets: &[TileOffsets],
        params: &MergeParams,
    ) -> MergedRaw {
        calotype_merge::merge(frame, reference, offsets, params)
    }
}

/// What the device offers and which backend was chosen. Shown in the app's diagnostics.
#[derive(Clone, Debug, PartialEq, serde::Serialize)]
pub struct GpuReport {
    pub backend: String,
    pub adapter: Option<String>,
    pub self_test_passed: bool,
    /// Largest relative difference GPU vs CPU in the self-test.
    pub max_rel_error: Option<f32>,
    /// Why the GPU is not used, when it is not.
    pub reason: Option<String>,
}

impl fmt::Display for GpuReport {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "backend {}", self.backend)?;
        if let Some(a) = &self.adapter {
            write!(f, ", adapter {a}")?;
        }
        if let Some(e) = self.max_rel_error {
            write!(f, ", self-test max rel. error {e:.2e}")?;
        }
        if let Some(r) = &self.reason {
            write!(f, " ({r})")?;
        }
        Ok(())
    }
}

/// Self-test threshold (milestone M3): GPU output must match the CPU within this.
pub const MAX_REL_ERROR: f32 = 1e-3;

/// Largest |a − b| relative to the largest |b| (the signal range), so near-black pixels do
/// not inflate the figure.
pub fn max_rel_error(a: &[f32], b: &[f32]) -> f32 {
    let range = b.iter().fold(0.0f32, |m, v| m.max(v.abs())).max(1e-6);
    a.iter()
        .zip(b)
        .fold(0.0f32, |m, (x, y)| m.max((x - y).abs()))
        / range
}

/// Test threshold for alignment: GPU offsets must match the CPU's within this many pixels
/// (sums are reduced in a different order, so they can differ by float rounding).
pub const MAX_ALIGN_DIFF_PX: f32 = 0.05;

/// Largest per-tile offset difference between two alignments of the same burst.
pub fn max_offset_diff(a: &[TileOffsets], b: &[TileOffsets]) -> f32 {
    a.iter()
        .zip(b)
        .flat_map(|(x, y)| x.offsets.iter().zip(&y.offsets))
        .fold(0.0f32, |m, (p, q)| {
            m.max((p[0] - q[0]).abs()).max((p[1] - q[1]).abs())
        })
}

/// Picks the GPU when it initialises and passes the self-test, otherwise the CPU.
pub fn select() -> (Box<dyn Backend>, GpuReport) {
    match WgpuBackend::new() {
        Ok(gpu) => match gpu.self_test() {
            Ok(err) => {
                let report = GpuReport {
                    backend: gpu.name(),
                    adapter: Some(gpu.adapter_name().to_string()),
                    self_test_passed: true,
                    max_rel_error: Some(err),
                    reason: None,
                };
                (Box::new(gpu), report)
            }
            Err((err, why)) => {
                let report = GpuReport {
                    backend: "cpu".into(),
                    adapter: Some(gpu.adapter_name().to_string()),
                    self_test_passed: false,
                    max_rel_error: err,
                    reason: Some(why),
                };
                (Box::new(CpuBackend), report)
            }
        },
        Err(why) => (
            Box::new(CpuBackend),
            GpuReport {
                backend: "cpu".into(),
                adapter: None,
                self_test_passed: false,
                max_rel_error: None,
                reason: Some(why),
            },
        ),
    }
}

/// A small fixed burst used by the self-test and the parity test.
pub fn self_test_burst() -> (Vec<BayerPlane<f32>>, Vec<TileOffsets>, MergeParams) {
    use calotype_image::Cfa;
    use calotype_image::bayer::luma_half;
    use calotype_image::synth::{self, BurstSpec, Waves};
    let spec = BurstSpec {
        width: 128,
        height: 96,
        frames: 4,
        cfa: Cfa::Rggb,
        max_shift: 4.0,
        exposure: 0.6,
        noise: [0.002, 0.0004],
        seed: 42,
        moving_square: true,
    };
    let (frames, _) = synth::burst(&Waves::new(4), &spec);
    let mosaics: Vec<_> = frames.iter().map(|f| f.normalized()).collect();
    let lumas: Vec<_> = mosaics.iter().map(luma_half).collect();
    let offsets = lumas
        .iter()
        .map(|l| calotype_align::align(&lumas[0], l, &AlignParams::default()))
        .collect();
    (mosaics, offsets, MergeParams::with_noise(spec.noise))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rel_error_is_relative_to_signal_range() {
        assert_eq!(max_rel_error(&[1.0, 0.5], &[1.0, 0.5]), 0.0);
        assert!((max_rel_error(&[1.0, 0.501], &[1.0, 0.5]) - 0.001).abs() < 1e-6);
    }

    /// Milestone M3 acceptance: GPU output matches the CPU (max relative error < 1e-3).
    /// Skips (passes with a note) when the machine has no usable adapter; CI installs a
    /// software Vulkan driver (lavapipe) so it runs there.
    #[test]
    fn gpu_merge_matches_cpu() {
        let gpu = match WgpuBackend::new() {
            Ok(g) => g,
            Err(why) => {
                eprintln!("SKIPPED: no GPU adapter ({why})");
                return;
            }
        };
        let (burst, offsets, params) = self_test_burst();
        let cpu = CpuBackend.merge(&|i| Cow::Borrowed(&burst[i]), 0, &offsets, &params);
        let g = gpu.merge(&|i| Cow::Borrowed(&burst[i]), 0, &offsets, &params);
        let err = max_rel_error(&g.data.data, &cpu.data.data);
        eprintln!("{}: max rel. error {err:.2e}", gpu.name());
        assert!(err < MAX_REL_ERROR, "GPU differs from CPU: {err:.2e}");
        assert!((g.effective_frames - cpu.effective_frames).abs() < 1e-3);
    }

    /// Milestone M6.1 (#52): GPU alignment matches the CPU on the self-test burst.
    #[test]
    fn gpu_align_matches_cpu() {
        let Ok(gpu) = WgpuBackend::new() else {
            eprintln!("SKIPPED: no GPU adapter");
            return;
        };
        let (burst, cpu, _) = self_test_burst();
        let lumas: Vec<_> = burst.iter().map(calotype_image::bayer::luma_half).collect();
        let g = gpu.align_burst(&lumas, 0, &AlignParams::default());
        let px = max_offset_diff(&g, &cpu);
        eprintln!("{}: max offset difference {px:.2e} px", gpu.name());
        assert!(px <= MAX_ALIGN_DIFF_PX, "GPU alignment differs by {px} px");
    }
}

#[cfg(test)]
mod align_props {
    use super::*;
    use calotype_image::synth::{Scene, Waves};
    use proptest::prelude::*;
    use std::sync::OnceLock;

    fn gpu() -> Option<&'static WgpuBackend> {
        static GPU: OnceLock<Option<WgpuBackend>> = OnceLock::new();
        GPU.get_or_init(|| WgpuBackend::new().ok()).as_ref()
    }

    fn render(scene: &Waves, w: usize, h: usize, shift: [f32; 2]) -> Plane<f32> {
        let data = (0..w * h)
            .map(|i| scene.rgb((i % w) as f32 + shift[0], (i / w) as f32 + shift[1])[1])
            .collect();
        Plane::from_vec(w, h, data)
    }

    proptest! {
        #![proptest_config(ProptestConfig::with_cases(48))]

        /// calotype-align's M2 property, on the GPU: known shifts recovered within ±0.25 px.
        #[test]
        fn gpu_recovers_known_shift(dx in -12.0f32..12.0, dy in -12.0f32..12.0, seed in 0u64..1000) {
            let Some(gpu) = gpu() else { return Ok(()) };
            let scene = Waves::new(seed);
            let (w, h) = (384, 320);
            let lumas = [render(&scene, w, h, [0.0, 0.0]), render(&scene, w, h, [dx, dy])];
            let off = &gpu.align_burst(&lumas, 0, &AlignParams::default())[1];
            let expect = [-dx, -dy];
            for ty in 1..off.tiles_y - 1 {
                for tx in 1..off.tiles_x - 1 {
                    let o = off.offsets[ty * off.tiles_x + tx];
                    prop_assert!((o[0] - expect[0]).abs() <= 0.25 && (o[1] - expect[1]).abs() <= 0.25,
                        "tile ({tx},{ty}): got {o:?}, expected {expect:?}");
                }
            }
        }
    }
}
