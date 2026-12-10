// SPDX-License-Identifier: Apache-2.0
//! Pipeline orchestration. Every stage appends one [`Step`] to the [`ProcessingRecord`];
//! the app shows only what the record says (ADR-0008, ADR-0010).

use std::time::Instant;

use std::sync::OnceLock;

use calotype_align::AlignParams;
use calotype_gpu::{Backend, CpuBackend, GpuReport};
use calotype_image::{RawFrame, Rgb16Image};
use calotype_merge::MergeParams;
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};

/// Pipeline version written into every record. `CALOTYPE_GIT_HASH` may be set at build time.
pub fn pipeline_version() -> String {
    match option_env!("CALOTYPE_GIT_HASH") {
        Some(h) if !h.is_empty() => format!("{}+git.{h}", env!("CARGO_PKG_VERSION")),
        _ => env!("CARGO_PKG_VERSION").to_string(),
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Step {
    pub name: String,
    pub params: Map<String, Value>,
    pub duration_ms: f64,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ModelUse {
    pub name: String,
    pub version: String,
    /// "segmentation", "wb" or "faces".
    pub purpose: String,
}

/// What was done to a photo. Single source of truth for the UI's record sheet and C2PA.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ProcessingRecord {
    pub pipeline_version: String,
    pub frames_captured: u8,
    pub frames_merged: u8,
    pub exposure_ns: u64,
    pub iso: u32,
    pub steps: Vec<Step>,
    pub ml_models: Vec<ModelUse>,
    /// MUST be false: the pipeline never generates image content (ADR-0008).
    pub generative: bool,
    pub device: String,
}

impl ProcessingRecord {
    /// Runs `f`, timing it, and appends a step with the params it returns.
    fn step<T>(&mut self, name: &str, f: impl FnOnce() -> (T, Value)) -> T {
        let t = Instant::now();
        let (out, params) = f();
        let params = match params {
            Value::Object(m) => m,
            Value::Null => Map::new(),
            v => Map::from_iter([("value".to_string(), v)]),
        };
        self.steps.push(Step {
            name: name.into(),
            params,
            duration_ms: t.elapsed().as_secs_f64() * 1e3,
        });
        out
    }
}

/// Inputs computed outside the core (on-device ML). Empty on desktop.
#[derive(Clone, Debug, Default)]
pub struct AuxInputs {
    /// Camera-space illuminant from the WB model; overrides the DNG `AsShotNeutral`.
    pub illuminant: Option<[f32; 3]>,
    pub models: Vec<ModelUse>,
}

/// Which compute backend runs align and merge.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum BackendChoice {
    /// GPU when it passes its self-test, otherwise CPU (ADR-0004).
    #[default]
    Auto,
    Cpu,
    /// GPU or fail; for benchmarks and tests.
    Gpu,
}

#[derive(Clone, Debug, Default)]
pub struct Settings {
    pub backend: BackendChoice,
    /// Clockwise rotation (0, 90, 180, 270) that makes the photo upright; lossless.
    pub rotation_degrees: u16,
}

static AUTO: OnceLock<(Box<dyn Backend>, GpuReport)> = OnceLock::new();

/// The backend `Auto` resolves to, with its report. Selected (and self-tested) once per process.
pub fn gpu_report() -> &'static GpuReport {
    &AUTO.get_or_init(calotype_gpu::select).1
}

fn backend(choice: BackendChoice) -> Result<&'static dyn Backend, DevelopError> {
    static CPU: CpuBackend = CpuBackend;
    let (auto, report) = AUTO.get_or_init(calotype_gpu::select);
    match choice {
        BackendChoice::Cpu => Ok(&CPU),
        BackendChoice::Auto => Ok(auto.as_ref()),
        BackendChoice::Gpu if report.self_test_passed => Ok(auto.as_ref()),
        BackendChoice::Gpu => Err(DevelopError::GpuUnavailable(report.to_string())),
    }
}

pub struct Developed {
    /// sRGB-encoded, 16 bits per channel.
    pub image: Rgb16Image,
    pub record: ProcessingRecord,
}

#[derive(Debug, thiserror::Error)]
pub enum DevelopError {
    #[error("empty burst")]
    EmptyBurst,
    #[error("frames differ in size or CFA layout")]
    MismatchedFrames,
    #[error("GPU backend requested but unavailable: {0}")]
    GpuUnavailable(String),
}

/// Develops a burst into one photo.
pub fn develop(
    burst: &[RawFrame],
    aux: &AuxInputs,
    settings: &Settings,
) -> Result<Developed, DevelopError> {
    let first = burst.first().ok_or(DevelopError::EmptyBurst)?;
    if burst.iter().any(|f| {
        f.data.width != first.data.width || f.data.height != first.data.height || f.cfa != first.cfa
    }) {
        return Err(DevelopError::MismatchedFrames);
    }

    let mut rec = ProcessingRecord {
        pipeline_version: pipeline_version(),
        frames_captured: burst.len().min(u8::MAX as usize) as u8,
        frames_merged: 1,
        exposure_ns: first.exposure_ns,
        iso: first.iso,
        steps: Vec::new(),
        ml_models: aux.models.clone(),
        generative: false,
        device: first.device.clone(),
    };

    // Bursts keep only the half-resolution lumas here. Merge takes the RAW16 frames: the CPU
    // normalises one at a time as it consumes them, the GPU normalises after the upload.
    let normalized = rec.step("normalize", || {
        let n = if burst.len() == 1 {
            Ok(first.normalized())
        } else {
            Err(burst.iter().map(RawFrame::luma_half).collect::<Vec<_>>())
        };
        (n, json!({ "black": first.black, "white": first.white }))
    });

    let be = backend(settings.backend)?;
    let (mosaic, reference) = match normalized {
        Ok(single) => (single, first),
        Err(lumas) => {
            let r = rec.step("reference_selection", || {
                let scores: Vec<f32> = lumas.iter().map(calotype_align::sharpness).collect();
                let r = (0..scores.len())
                    .max_by(|&a, &b| scores[a].total_cmp(&scores[b]))
                    .expect("non-empty");
                (
                    r,
                    json!({ "method": "gradient energy", "reference_index": r }),
                )
            });
            let params = AlignParams::default();
            // ponytail: align stays on the CPU; the GPU kernels are ~4× slower on the PowerVR
            // BXM-8-256 (load-bound). Route through `be` once a GPU kernel beats the CPU.
            let offsets: Vec<_> = rec.step("align", || {
                let o = CpuBackend.align_burst(&lumas, r, &params);
                (
                    o,
                    json!({
                        "levels": params.levels,
                        "tile_px": params.tile * 2,
                        "domain": "half-resolution luma",
                        "backend": CpuBackend.name(),
                    }),
                )
            });
            // Only alignment needs the lumas; free them before merge allocates.
            drop(lumas);
            let noise = burst[r]
                .noise
                .unwrap_or_else(|| calotype_merge::estimate_noise(&burst[r].normalized()));
            let merged = rec.step("merge", || {
                let m = be.merge(burst, r, &offsets, &MergeParams::with_noise(noise));
                let p = json!({
                    "method": "robust spatial weights",
                    "backend": be.name(),
                    "noise_model": noise,
                    "noise_source": if burst[r].noise.is_some() { "dng_noise_profile" } else { "estimated" },
                    "effective_frames": m.effective_frames,
                });
                (m, p)
            });
            rec.frames_merged = burst.len().min(u8::MAX as usize) as u8;
            rec.exposure_ns = burst[r].exposure_ns;
            rec.iso = burst[r].iso;
            (merged.data, &burst[r])
        }
    };

    // `move`: each finishing step consumes its input, so only two images are alive at once.
    let rgb = rec.step("demosaic", move || {
        (
            calotype_finish::demosaic(&mosaic, reference.cfa),
            json!({ "method": "bilinear", "cfa": reference.cfa }),
        )
    });
    let neutral = aux.illuminant.unwrap_or(reference.as_shot_neutral);
    // WB + CCM, tone and encode run as one pass over the image in "encode"; the earlier steps
    // decide their parameters, so each keeps its record entry.
    let colour = rec.step("white_balance_ccm", || {
        let c = calotype_finish::Colour::new(neutral, &reference.color_matrix);
        let source = if aux.illuminant.is_some() {
            "ml"
        } else {
            "as_shot_neutral"
        };
        (
            c,
            json!({ "illuminant_source": source, "gains": c.gains, "output": "linear sRGB D65" }),
        )
    });
    let gain = rec.step("tone_global", || {
        let gain = calotype_finish::tone_gain(&rgb, &colour);
        (
            gain,
            json!({ "exposure_gain": gain, "curve": "linear + highlight shoulder above 0.8" }),
        )
    });
    let image = rec.step("encode", move || {
        (
            calotype_finish::finish_srgb16(&rgb, &colour, gain),
            json!({
                "transfer": "sRGB",
                "bits": 16,
                "applies": ["white_balance_ccm", "tone_global"],
            }),
        )
    });

    let image = if settings.rotation_degrees.is_multiple_of(360) {
        image
    } else {
        rec.step("orient", move || {
            (
                image.rotated(settings.rotation_degrees),
                json!({ "rotation_degrees": settings.rotation_degrees % 360, "lossless": true }),
            )
        })
    };

    debug_assert!(!rec.generative);
    Ok(Developed { image, record: rec })
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::{Cfa, Plane};

    fn frame(v: u16) -> RawFrame {
        RawFrame {
            data: Plane::new(16, 12, v),
            cfa: Cfa::Rggb,
            black: [64.0; 4],
            white: 1023.0,
            exposure_ns: 10_000_000,
            iso: 100,
            timestamp_ns: 0,
            color_matrix: [1., 0., 0., 0., 1., 0., 0., 0., 1.],
            as_shot_neutral: [1.0; 3],
            device: "Test Cam".into(),
            noise: None,
        }
    }

    /// ADR-0008: no code path may mark output as generated. Covers every public entry point.
    #[test]
    fn record_is_never_generative() {
        let aux = AuxInputs {
            illuminant: Some([0.5, 1.0, 0.7]),
            ..Default::default()
        };
        for burst in [vec![frame(300)], vec![frame(300), frame(310), frame(290)]] {
            for aux in [AuxInputs::default(), aux.clone()] {
                let d = develop(&burst, &aux, &Settings::default()).unwrap();
                assert!(!d.record.generative);
                let json = serde_json::to_value(&d.record).unwrap();
                assert_eq!(json["generative"], Value::Bool(false));
            }
        }
    }

    #[test]
    fn record_lists_every_stage_in_order() {
        let d = develop(&[frame(500)], &AuxInputs::default(), &Settings::default()).unwrap();
        let names: Vec<_> = d.record.steps.iter().map(|s| s.name.as_str()).collect();
        assert_eq!(
            names,
            [
                "normalize",
                "demosaic",
                "white_balance_ccm",
                "tone_global",
                "encode"
            ]
        );
        assert_eq!(d.record.frames_captured, 1);
        assert_eq!(d.record.device, "Test Cam");
        assert_eq!((d.image.width, d.image.height), (16, 12));
    }

    #[test]
    fn burst_records_selection_alignment_and_merge() {
        let d = develop(
            &[frame(500), frame(510), frame(490)],
            &AuxInputs::default(),
            &Settings::default(),
        )
        .unwrap();
        let names: Vec<_> = d.record.steps.iter().map(|s| s.name.as_str()).collect();
        assert_eq!(
            names,
            [
                "normalize",
                "reference_selection",
                "align",
                "merge",
                "demosaic",
                "white_balance_ccm",
                "tone_global",
                "encode"
            ]
        );
        assert_eq!(d.record.frames_merged, 3);
    }

    #[test]
    fn rejects_empty_and_mismatched_bursts() {
        assert!(matches!(
            develop(&[], &AuxInputs::default(), &Settings::default()),
            Err(DevelopError::EmptyBurst)
        ));
        let mut odd = frame(300);
        odd.cfa = Cfa::Bggr;
        assert!(matches!(
            develop(
                &[frame(300), odd],
                &AuxInputs::default(),
                &Settings::default()
            ),
            Err(DevelopError::MismatchedFrames)
        ));
    }
}
