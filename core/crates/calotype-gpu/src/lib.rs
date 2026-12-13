// SPDX-License-Identifier: Apache-2.0
//! Compute backends behind one trait (ADR-0004).
//!
//! [`CpuBackend`] is the reference implementation (Rayon). [`WgpuBackend`] runs align and merge
//! on the GPU (RAW16 uploaded and normalised there) and is only used after a start-up
//! self-test shows its merge matches the CPU; it aligns on the GPU too ([`ALIGN_ON_GPU`]) when a
//! second self-test shows its alignment matches the CPU's (ADR-0033).
//!
//! NEON intrinsics are not hand-written: the CPU code relies on auto-vectorisation, so `unsafe`
//! stays forbidden.

use std::borrow::Cow;
use std::fmt;

use calotype_align::{AlignParams, TileOffsets};
use calotype_image::{Plane, RawFrame};
use calotype_merge::{MergeParams, MergedRaw};

mod wgpu_backend;
pub use wgpu_backend::WgpuBackend;

/// An alignment, with what ran it.
#[derive(Clone, Debug)]
pub struct AlignRun {
    pub offsets: Vec<TileOffsets>,
    /// Which backend aligned ("cpu", "wgpu/Vulkan/<adapter>"): a GPU backend can align on the
    /// CPU (see [`WgpuBackend`]).
    pub backend: String,
    /// Parts of the time, in ms, for the processing record (empty on the CPU).
    pub timings_ms: Vec<(&'static str, f64)>,
}

/// The compute kernels the pipeline needs.
pub trait Backend: Send + Sync {
    /// Short name for the processing record ("cpu", "wgpu/Vulkan/<adapter>").
    fn name(&self) -> String;
    /// Aligns every luma plane of a burst to `lumas[reference]` (see
    /// [`calotype_align::align_burst`]).
    fn align(&self, lumas: &[Plane<f32>], reference: usize, params: &AlignParams) -> AlignRun;
    /// [`Backend::align`]'s offsets.
    fn align_burst(
        &self,
        lumas: &[Plane<f32>],
        reference: usize,
        params: &AlignParams,
    ) -> Vec<TileOffsets> {
        self.align(lumas, reference, params).offsets
    }
    /// See [`calotype_merge::merge`], on [`RawFrame::normalized`] frames. By reference, so a
    /// caller can merge a subset of a burst without copying it.
    fn merge(
        &self,
        frames: &[&RawFrame],
        reference: usize,
        offsets: &[TileOffsets],
        sharp: &[Vec<f32>],
        params: &MergeParams,
    ) -> MergedRaw;
    /// [`Backend::merge`], asking for each frame's offsets and sharpness weights (`next(i)`)
    /// just before it merges frame `i`: the reference first, then the others in order. A GPU
    /// backend merges frame `i` while `next` works out the following frame on the CPU
    /// (ADR-0042). This default asks for all of them first.
    fn merge_streamed(
        &self,
        frames: &[&RawFrame],
        reference: usize,
        next: &mut dyn FnMut(usize) -> (TileOffsets, Vec<f32>),
        params: &MergeParams,
    ) -> MergedRaw {
        let (offsets, sharp): (Vec<_>, Vec<_>) = (0..frames.len()).map(next).unzip();
        self.merge(frames, reference, &offsets, &sharp, params)
    }
    /// Whether [`Backend::align`] would align these frames on the CPU, so the caller can align
    /// them one by one during [`Backend::merge_streamed`] instead.
    fn aligns_on_cpu(&self, _params: &AlignParams, _frames: usize) -> bool {
        true
    }
}

/// Reference implementation on the CPU.
pub struct CpuBackend;

impl Backend for CpuBackend {
    fn name(&self) -> String {
        "cpu".into()
    }
    fn align(&self, lumas: &[Plane<f32>], reference: usize, params: &AlignParams) -> AlignRun {
        AlignRun {
            offsets: calotype_align::align_burst(lumas, reference, params),
            backend: self.name(),
            timings_ms: Vec::new(),
        }
    }
    fn merge(
        &self,
        frames: &[&RawFrame],
        reference: usize,
        offsets: &[TileOffsets],
        sharp: &[Vec<f32>],
        params: &MergeParams,
    ) -> MergedRaw {
        // One normalised frame at a time.
        let frame = |i: usize| Cow::Owned(frames[i].normalized());
        calotype_merge::merge(&frame, reference, offsets, sharp, params)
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
    /// Why the GPU, or alignment on the GPU, is not used, when it is not.
    pub reason: Option<String>,
    /// Whether alignment runs on the GPU too.
    pub align_on_gpu: bool,
    /// Largest offset difference GPU vs CPU in the alignment self-test, px.
    pub align_max_diff_px: Option<f32>,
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
        let align = if self.align_on_gpu { "GPU" } else { "CPU" };
        write!(f, ", align on the {align}")?;
        if let Some(d) = self.align_max_diff_px {
            write!(f, " (self-test {d:.1e} px)")?;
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

/// Test threshold for alignment parity in the photo: a burst merged with the GPU's offsets
/// against the same burst merged with the CPU's, PSNR in dB.
pub const MIN_ALIGN_PARITY_PSNR_DB: f32 = 60.0;

/// Largest per-tile offset difference between two alignments of the same burst.
pub fn max_offset_diff(a: &[TileOffsets], b: &[TileOffsets]) -> f32 {
    a.iter()
        .zip(b)
        .flat_map(|(x, y)| x.offsets.iter().zip(&y.offsets))
        .fold(0.0f32, |m, (p, q)| {
            m.max((p[0] - q[0]).abs()).max((p[1] - q[1]).abs())
        })
}

/// Whether a GPU backend aligns on the GPU (after its alignment self-test passes). The
/// environment variable `CALOTYPE_ALIGN` (`cpu` or `gpu`) overrides it, for A/B timing on a
/// device. ADR-0033: off. On the Redmi Note 14 5G (PowerVR BXM-8-256) GPU align took 6.1-7.5 s
/// for 12 frames against 1.5-1.7 s on the CPU.
pub const ALIGN_ON_GPU: bool = false;

/// Picks the GPU when it initialises and passes the self-test, otherwise the CPU. The GPU
/// aligns too when [`ALIGN_ON_GPU`] (or `CALOTYPE_ALIGN`) asks for it and its alignment matches
/// the CPU's on the self-test burst.
pub fn select() -> (Box<dyn Backend>, GpuReport) {
    match WgpuBackend::new() {
        Ok(mut gpu) => match gpu.self_test() {
            Ok(err) => {
                let wanted = match std::env::var("CALOTYPE_ALIGN").as_deref() {
                    Ok("cpu") => false,
                    Ok("gpu") => true,
                    _ => ALIGN_ON_GPU,
                };
                let (align_on_gpu, diff, why) = match gpu.align_self_test() {
                    Ok(px) if !wanted => {
                        (false, Some(px), Some("alignment kept on the CPU".into()))
                    }
                    Ok(px) => (true, Some(px), None),
                    Err((px, why)) => (false, px, Some(why)),
                };
                gpu.align_on_gpu = align_on_gpu;
                let report = GpuReport {
                    backend: gpu.name(),
                    adapter: Some(gpu.adapter_name().to_string()),
                    self_test_passed: true,
                    max_rel_error: Some(err),
                    reason: why,
                    align_on_gpu,
                    align_max_diff_px: diff,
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
                    align_on_gpu: false,
                    align_max_diff_px: None,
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
                align_on_gpu: false,
                align_max_diff_px: None,
            },
        ),
    }
}

/// A small fixed burst used by the self-test and the parity test.
pub struct SelfTestBurst {
    pub frames: Vec<RawFrame>,
    pub offsets: Vec<TileOffsets>,
    /// Per-tile sharpness weights; one frame is blurred so they are not all 1.
    pub sharp: Vec<Vec<f32>>,
    pub params: MergeParams,
}

/// See [`SelfTestBurst`].
pub fn self_test_burst() -> SelfTestBurst {
    use calotype_image::Cfa;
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
    let (mut frames, _) = synth::burst(&Waves::new(4), &spec);
    blur_box3(&mut frames[2]);
    let lumas: Vec<_> = frames.iter().map(RawFrame::luma_half).collect();
    let offsets = calotype_align::align_burst(&lumas, 0, &AlignParams::default());
    let params = MergeParams::with_noise(spec.noise);
    let sharp = calotype_merge::sharpness_weights(&lumas, 0, &offsets, &params);
    SelfTestBurst {
        frames,
        offsets,
        sharp,
        params,
    }
}

/// Softens a frame (3×3 box over same-colour sites), standing in for a blurred burst frame.
fn blur_box3(f: &mut RawFrame) {
    let src = f.data.clone();
    for y in 0..src.height {
        for x in 0..src.width {
            let mut s = 0u32;
            for j in [-2isize, 0, 2] {
                for i in [-2isize, 0, 2] {
                    s += u32::from(src.get_clamped(x as isize + i, y as isize + j));
                }
            }
            f.data.data[y * src.width + x] = (s / 9) as u16;
        }
    }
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
        let b = self_test_burst();
        assert!(
            b.sharp[2].iter().any(|&w| w < 0.9),
            "the blurred frame should lose weight somewhere"
        );
        let cpu = CpuBackend.merge(
            &b.frames.iter().collect::<Vec<_>>(),
            0,
            &b.offsets,
            &b.sharp,
            &b.params,
        );
        let g = gpu.merge(
            &b.frames.iter().collect::<Vec<_>>(),
            0,
            &b.offsets,
            &b.sharp,
            &b.params,
        );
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
        let b = self_test_burst();
        let cpu = b.offsets;
        let lumas: Vec<_> = b.frames.iter().map(RawFrame::luma_half).collect();
        let g = gpu.align_burst(&lumas, 0, &AlignParams::default());
        let px = max_offset_diff(&g, &cpu);
        eprintln!("{}: max offset difference {px:.2e} px", gpu.name());
        assert!(px <= MAX_ALIGN_DIFF_PX, "GPU alignment differs by {px} px");
    }

    /// #111 parity on a larger handheld burst (hand shake, a moving square, noise; four pyramid
    /// levels, border tiles, both search paths): the GPU's offsets match the CPU's within
    /// [`MAX_ALIGN_DIFF_PX`], and the photo merged with them matches the CPU-aligned one.
    #[test]
    fn gpu_align_parity_on_a_burst() {
        use calotype_image::synth::{self, BurstSpec, Waves};
        use calotype_image::{Cfa, metrics};
        let Ok(gpu) = WgpuBackend::new() else {
            eprintln!("SKIPPED: no GPU adapter");
            return;
        };
        let spec = BurstSpec {
            width: 1000,
            height: 760,
            frames: 6,
            cfa: Cfa::Rggb,
            max_shift: 10.0,
            exposure: 0.6,
            noise: [0.002, 0.0004],
            seed: 7,
            moving_square: true,
        };
        let (frames, _) = synth::burst(&Waves::new(11), &spec);
        let lumas: Vec<_> = frames.iter().map(RawFrame::luma_half).collect();
        let params = AlignParams::default();
        let reference = 2;
        let cpu = CpuBackend.align(&lumas, reference, &params);
        let g = gpu.align(&lumas, reference, &params);
        assert_eq!(g.backend, gpu.name(), "aligned on the GPU");
        let px = max_offset_diff(&g.offsets, &cpu.offsets);
        let mp = MergeParams::with_noise(spec.noise);
        let merged = |o: &[TileOffsets]| {
            let sharp = calotype_merge::sharpness_weights(&lumas, reference, o, &mp);
            CpuBackend.merge(
                &frames.iter().collect::<Vec<_>>(),
                reference,
                o,
                &sharp,
                &mp,
            )
        };
        let db = metrics::psnr(&merged(&g.offsets).data, &merged(&cpu.offsets).data);
        eprintln!(
            "{}: max offset difference {px:.2e} px, merged PSNR {db:.1} dB",
            gpu.name()
        );
        assert!(px <= MAX_ALIGN_DIFF_PX, "GPU alignment differs by {px} px");
        assert!(db >= MIN_ALIGN_PARITY_PSNR_DB, "merged PSNR {db} dB");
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
