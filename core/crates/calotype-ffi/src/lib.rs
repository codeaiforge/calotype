// SPDX-License-Identifier: Apache-2.0
//! UniFFI bindings for Android (ADR-0003, ADR-0005).
//!
//! RAW frames cross from Kotlin as `HardwareBuffer`s: a JNI function turns each into a native
//! `AHardwareBuffer` handle (no copy of the pixels through the JVM), and [`ingest_hardware_buffers`]
//! locks each buffer and copies it into Rust memory for [`CopiedFrames::develop`]. Control data (metadata, results) goes through UniFFI.

uniffi::setup_scaffolding!();

use calotype_finish::lens::LensProfile;
use calotype_image::{Cfa, Plane, RawFrame};
use calotype_pipeline::{
    AuxInputs, FaceBox, FrameFaces, ModelUse, PixelFormat, Pixels, PortraitLook, Settings,
};
use std::sync::Arc;

mod hardware_jpeg;
pub use hardware_jpeg::{JpegEncoder, JpegOutcome, YuvImage};

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("invalid input: {msg}")]
    InvalidInput { msg: String },
    #[error("buffer: {msg}")]
    Buffer { msg: String },
    #[error("develop failed: {msg}")]
    Develop { msg: String },
    #[error("signing failed: {msg}")]
    Signing { msg: String },
}

fn invalid(msg: impl Into<String>) -> FfiError {
    FfiError::InvalidInput { msg: msg.into() }
}

/// Pipeline version, as written into every processing record.
#[uniffi::export]
pub fn version() -> String {
    calotype_pipeline::pipeline_version()
}

/// What this pipeline version changes, for the re-develop screen.
#[uniffi::export]
pub fn what_changed() -> String {
    calotype_pipeline::WHAT_CHANGED.to_string()
}

/// Which compute backend the pipeline will use on this device, and why.
#[derive(Debug, Clone, uniffi::Record)]
pub struct GpuReport {
    pub backend: String,
    pub adapter: Option<String>,
    pub self_test_passed: bool,
    pub max_rel_error: Option<f32>,
    pub reason: Option<String>,
}

/// Runs the GPU self-test on first call (ADR-0004).
#[uniffi::export]
pub fn capabilities() -> GpuReport {
    let r = calotype_pipeline::gpu_report();
    GpuReport {
        backend: r.backend.clone(),
        adapter: r.adapter.clone(),
        self_test_passed: r.self_test_passed,
        max_rel_error: r.max_rel_error,
        reason: r.reason.clone(),
    }
}

/// Camera2 metadata for one RAW frame (CameraCharacteristics + its CaptureResult).
#[derive(Debug, Clone, uniffi::Record)]
pub struct FrameMeta {
    pub width: u32,
    pub height: u32,
    /// "RGGB", "GRBG", "GBRG" or "BGGR" (SENSOR_INFO_COLOR_FILTER_ARRANGEMENT).
    pub cfa: String,
    /// Per 2×2 site, in row-major quad order (SENSOR_DYNAMIC_BLACK_LEVEL).
    pub black: Vec<f32>,
    pub white: f32,
    pub exposure_ns: u64,
    pub iso: u32,
    pub timestamp_ns: u64,
    /// XYZ (D65) → camera, row-major 3×3 (SENSOR_COLOR_TRANSFORM for the D65 illuminant).
    pub color_matrix: Vec<f32>,
    /// SENSOR_NEUTRAL_COLOR_POINT.
    pub as_shot_neutral: Vec<f32>,
    /// SENSOR_NOISE_PROFILE averaged over the planes as (scale, offset), if known.
    pub noise: Option<Vec<f32>>,
    /// LENS_FOCUS_DISTANCE / LENS_INFO_MINIMUM_FOCUS_DISTANCE: 0 = infinity, 1 = closest focus.
    pub focus_position: Option<f32>,
    /// LENS_OPTICAL_STABILIZATION_MODE in the capture result is ON.
    pub ois_on: Option<bool>,
    /// CONTROL_AE_EXPOSURE_COMPENSATION × CONTROL_AE_COMPENSATION_STEP, in EV.
    pub exposure_compensation_ev: Option<f32>,
    /// Centre of the tapped AF / AE region as (x, y) shares of the active array, top-left origin.
    pub metering_point: Option<Vec<f32>>,
    /// With no tap, the AE region was the face the camera detected, biased by this many EV
    /// (#126); None when it was not.
    pub face_metering_ev: Option<f32>,
    /// Motion blur the gyroscope predicts for the frame, in sensor pixels (#100); None when
    /// unknown. Finite and not negative.
    pub predicted_blur_px: Option<f32>,
    /// The lens shading map (STATISTICS_LENS_SHADING_CORRECTION_MAP, #125); None when the camera
    /// gave none.
    pub shading: Option<ShadingMeta>,
}

/// A lens shading map as Camera2 gives it: `width` × `height` points, row-major, four gains each
/// (R, G on even rows, G on odd rows, B). Gains are finite and positive.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ShadingMeta {
    pub width: u32,
    pub height: u32,
    pub gains: Vec<f32>,
}

/// The phone's thermal state just before a develop, for the record (#109).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ThermalReading {
    /// `PowerManager.getThermalHeadroom(forecast_s)`; None or NaN when the phone does not say.
    pub headroom: Option<f32>,
    pub forecast_s: u8,
    /// `PowerManager.getCurrentThermalStatus` by name: "none", "light", "moderate", …
    pub status: String,
    /// Whether a performance hint session covers the develop threads (ADR-0028).
    pub hint_session: bool,
}

/// The camera's state just before the shutter, for [`plan_burst_exposure`] (#97).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ExposureScene {
    /// The camera's auto-exposure for the newest frame.
    pub ae_exposure_ns: u64,
    pub ae_iso: u32,
    /// The preview's frame time (`SENSOR_FRAME_DURATION`).
    pub frame_time_ns: u64,
    /// The phone's mean angular speed over the last ~0.5 s, deg/s; None without a gyroscope.
    pub motion_deg_s: Option<f32>,
    pub ois_on: bool,
    /// Focal length in RAW pixels.
    pub focal_px: f32,
    pub iso_min: u32,
    pub exposure_max_ns: u64,
    /// Night mode (#76): the Night rule, with the motion of the last 1 s.
    pub night: bool,
}

/// The burst's exposure the rule chose (ADR-0035): also what the record keeps of it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct BurstExposurePlan {
    /// True: a manual sequence after the press ("Hold still"); false: the zero-shutter-lag ring.
    pub after_press: bool,
    pub exposure_ns: u64,
    pub iso: u32,
    pub frames: u8,
    /// The camera's own exposure the rule started from.
    pub ae_exposure_ns: u64,
    pub ae_iso: u32,
    pub motion_deg_s: Option<f32>,
    pub ois_on: bool,
    pub predicted_blur_px: f32,
    /// Shadow noise of the merge relative to 12 ring frames at the camera's exposure.
    pub predicted_noise_ratio: f32,
    pub rule: String,
    /// Night: the phone was still enough for tripod frames.
    pub tripod: bool,
    /// Night: the user stopped the exposure after this many frames; set by the app.
    pub stopped_after: Option<u8>,
}

/// Each burst frame's exposure for the merge (#97, `calotype_pipeline::burst_exposure`).
/// Night's tripod limit (#76, ADR-0044), deg/s: at or under it the phone is still. The app's
/// settle wait uses the same number.
#[uniffi::export]
pub fn night_tripod_deg_s() -> f32 {
    calotype_pipeline::burst_exposure::NIGHT_TRIPOD_DEG_S
}

#[uniffi::export]
pub fn plan_burst_exposure(scene: ExposureScene) -> BurstExposurePlan {
    use calotype_pipeline::burst_exposure::{Scene, Source, plan};
    let motion = scene.motion_deg_s.filter(|m| m.is_finite() && *m >= 0.0);
    let p = plan(&Scene {
        ae_exposure_ns: scene.ae_exposure_ns,
        ae_iso: scene.ae_iso,
        frame_time_ns: scene.frame_time_ns,
        motion_deg_s: motion,
        ois_on: scene.ois_on,
        focal_px: scene.focal_px,
        iso_min: scene.iso_min,
        exposure_max_ns: scene.exposure_max_ns,
        mode: if scene.night {
            calotype_pipeline::burst_exposure::Mode::Night
        } else {
            calotype_pipeline::burst_exposure::Mode::Photo
        },
    });
    BurstExposurePlan {
        after_press: p.source == Source::AfterPress,
        exposure_ns: p.exposure_ns,
        iso: p.iso,
        frames: p.frames,
        ae_exposure_ns: scene.ae_exposure_ns,
        ae_iso: scene.ae_iso,
        motion_deg_s: motion,
        ois_on: scene.ois_on,
        predicted_blur_px: p.predicted_blur_px,
        predicted_noise_ratio: p.predicted_noise_ratio,
        rule: p.rule.to_string(),
        tripod: p.tripod,
        stopped_after: None,
    }
}

impl BurstExposurePlan {
    fn recorded(self) -> calotype_pipeline::burst_exposure::BurstExposure {
        use calotype_pipeline::burst_exposure::Source;
        calotype_pipeline::burst_exposure::BurstExposure {
            source: if self.after_press {
                Source::AfterPress
            } else {
                Source::Ring
            },
            exposure_ns: self.exposure_ns,
            iso: self.iso,
            ae_exposure_ns: self.ae_exposure_ns,
            ae_iso: self.ae_iso,
            motion_deg_s: self.motion_deg_s.filter(|m| m.is_finite()),
            ois_on: self.ois_on,
            predicted_blur_px: self.predicted_blur_px,
            predicted_noise_ratio: self.predicted_noise_ratio,
            rule: self.rule,
            tripod: self.tripod.then_some(true),
            stopped_after: self.stopped_after,
        }
    }
}

/// What the app measured around the develop, written into the record as is.
#[derive(Default)]
struct Measured {
    thermal: Option<ThermalReading>,
    exposure: Option<BurstExposurePlan>,
}

/// Kernel thread ids of the threads that develop runs on (rayon's pool), for Android's
/// performance hint session (ADR-0028). Read from `/proc/thread-self`; empty where it is missing.
#[uniffi::export]
pub fn develop_thread_ids() -> Vec<i32> {
    let mut ids: Vec<i32> = rayon::broadcast(|_| {
        std::fs::read_link("/proc/thread-self")
            .ok()
            .and_then(|p| p.file_name()?.to_str()?.parse().ok())
    })
    .into_iter()
    .flatten()
    .collect();
    ids.sort_unstable();
    ids.dedup();
    ids
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DevelopResult {
    /// Upright size: the JPEG's pixels may be stored turned, with an EXIF Orientation tag.
    pub width: u32,
    pub height: u32,
    /// sRGB JPEG, quality 95.
    pub jpeg: Vec<u8>,
    /// The ProcessingRecord as JSON (ADR-0008, ADR-0010).
    pub record_json: String,
    /// Wall time inside the core for this call, ms. Less the record's steps: time between steps;
    /// a caller's own timing less this: the FFI hand-over (#93).
    pub core_ms: f64,
}

/// A small upright sRGB image for the on-device models (8 bits per channel, RGB, row-major).
#[derive(Debug, Clone, uniffi::Record)]
pub struct PreviewImage {
    pub width: u32,
    pub height: u32,
    pub rgb: Vec<u8>,
}

/// A face box in 0..=1 coordinates of the upright preview, with the detector's score.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FaceRect {
    pub x0: f32,
    pub y0: f32,
    pub x1: f32,
    pub y1: f32,
    pub score: f32,
}

/// A model that produced part of [`MlInputs`], as its model card names it (models/).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ModelInfo {
    pub name: String,
    pub version: String,
    /// "segmentation" or "faces".
    pub purpose: String,
}

/// What the on-device models found in the preview (masks cover the whole upright frame).
#[derive(Debug, Clone, uniffi::Record)]
pub struct MlInputs {
    pub skin_width: u32,
    pub skin_height: u32,
    /// Probability of skin per pixel, row-major, `skin_width * skin_height` values.
    pub skin: Vec<f32>,
    /// Probability of a person per pixel, same size as `skin`; empty when there is none.
    #[uniffi(default = [])]
    pub person: Vec<f32>,
    pub faces: Vec<FaceRect>,
    pub models: Vec<ModelInfo>,
}

/// The burst's main face and how closed its eyes are in each frame (0 open … 1 closed; None
/// where the eye models did not see it): the reference frame prefers open eyes (#129).
#[derive(Debug, Clone, uniffi::Record)]
pub struct FrameFaceScores {
    /// In the upright photo, as shares.
    pub face: FaceRect,
    pub eyes_closed: Vec<Option<f32>>,
}

/// The core's [`FrameFaces`]; a score that is not a number from 0 to 1 counts as unknown.
fn faces_from(f: FrameFaceScores) -> FrameFaces {
    FrameFaces {
        face: FaceBox {
            x0: f.face.x0,
            y0: f.face.y0,
            x1: f.face.x1,
            y1: f.face.y1,
            score: f.face.score,
        },
        eyes_closed: f
            .eyes_closed
            .into_iter()
            .map(|c| c.filter(|c| (0.0..=1.0).contains(c)))
            .collect(),
    }
}

fn aux_from(ml: MlInputs) -> Result<AuxInputs, FfiError> {
    let (w, h) = (ml.skin_width as usize, ml.skin_height as usize);
    let skin = if ml.skin.is_empty() {
        None
    } else if ml.skin.len() == w * h {
        Some(Plane::from_vec(w, h, ml.skin))
    } else {
        return Err(invalid(format!(
            "{} skin values for a {w}x{h} mask",
            ml.skin.len()
        )));
    };
    let person = if ml.person.is_empty() {
        None
    } else if ml.person.len() == w * h {
        Some(Plane::from_vec(w, h, ml.person))
    } else {
        return Err(invalid(format!(
            "{} person values for a {w}x{h} mask",
            ml.person.len()
        )));
    };
    Ok(AuxInputs {
        illuminant: None,
        skin,
        person,
        faces: ml
            .faces
            .into_iter()
            .map(|f| FaceBox {
                x0: f.x0,
                y0: f.y0,
                x1: f.x1,
                y1: f.y1,
                score: f.score,
            })
            .collect(),
        models: ml
            .models
            .into_iter()
            .map(|m| ModelUse {
                name: m.name,
                version: m.version,
                purpose: m.purpose,
            })
            .collect(),
        lens: None,
        frame_faces: None,
    })
}

/// Builds a [`RawFrame`] from metadata and the frame's samples (row-major, no padding).
fn frame_from_parts(meta: &FrameMeta, data: Vec<u16>, device: &str) -> Result<RawFrame, FfiError> {
    let (w, h) = (meta.width as usize, meta.height as usize);
    if data.len() != w * h {
        return Err(invalid(format!(
            "{} samples for a {w}x{h} frame",
            data.len()
        )));
    }
    let cfa = match meta.cfa.as_str() {
        "RGGB" => Cfa::Rggb,
        "GRBG" => Cfa::Grbg,
        "GBRG" => Cfa::Gbrg,
        "BGGR" => Cfa::Bggr,
        other => return Err(invalid(format!("unsupported CFA {other:?}"))),
    };
    let arr = |v: &[f32], n: usize, what: &str| -> Result<Vec<f32>, FfiError> {
        if v.len() == n {
            Ok(v.to_vec())
        } else {
            Err(invalid(format!("{what}: {} values, expected {n}", v.len())))
        }
    };
    let black = arr(&meta.black, 4, "black")?;
    let cm = arr(&meta.color_matrix, 9, "color_matrix")?;
    let neutral = arr(&meta.as_shot_neutral, 3, "as_shot_neutral")?;
    let noise = match &meta.noise {
        Some(n) => Some(arr(n, 2, "noise")?),
        None => None,
    };
    Ok(RawFrame {
        data: Plane::from_vec(w, h, data),
        cfa,
        black: std::array::from_fn(|i| black[i]),
        white: meta.white,
        exposure_ns: meta.exposure_ns,
        iso: meta.iso,
        timestamp_ns: meta.timestamp_ns,
        color_matrix: std::array::from_fn(|i| cm[i]),
        as_shot_neutral: std::array::from_fn(|i| neutral[i]),
        device: device.to_string(),
        noise: noise.map(|n| [n[0], n[1]]),
        focus_position: meta.focus_position,
        ois_on: meta.ois_on,
        exposure_compensation_ev: meta.exposure_compensation_ev,
        metering_point: match &meta.metering_point {
            Some(p) => {
                let p = arr(p, 2, "metering_point")?;
                Some([p[0], p[1]])
            }
            None => None,
        },
        face_metering_ev: meta.face_metering_ev.filter(|e| e.is_finite()),
        predicted_blur_px: meta
            .predicted_blur_px
            .filter(|b| b.is_finite() && *b >= 0.0),
        shading: match &meta.shading {
            Some(m) => Some(shading_map(m)?),
            None => None,
        },
    })
}

/// The core's shading map from Camera2's, or an error when its size or gains are wrong.
fn shading_map(m: &ShadingMeta) -> Result<calotype_image::ShadingMap, FfiError> {
    let (w, h) = (m.width as usize, m.height as usize);
    if w == 0 || h == 0 || m.gains.len() != w * h * 4 {
        return Err(invalid(format!(
            "shading: {} gains for a {w}x{h} map",
            m.gains.len()
        )));
    }
    if !m.gains.iter().all(|g| g.is_finite() && *g > 0.0) {
        return Err(invalid("shading: gains must be finite and positive"));
    }
    Ok(calotype_image::ShadingMap {
        width: w,
        height: h,
        gains: m.gains.as_chunks::<4>().0.to_vec(),
    })
}

/// Develops already-built frames and encodes the result, box-downscaled by a whole factor to fit
/// `max_side` when given (a preview: then a plain JPEG, otherwise an Ultra HDR JPEG when the
/// photo has highlights, #110); shared by the Android entry points and tests.
fn develop_frames(
    burst: &[RawFrame],
    aux: &AuxInputs,
    rotation_degrees: u16,
    crop_zoom: f32,
    max_side: Option<u32>,
    aspect: Option<PhotoAspect>,
) -> Result<DevelopResult, FfiError> {
    develop_frames_late(
        Burst::together(burst),
        || aux.frame_faces.clone(),
        || Ok(aux.clone()),
        rotation_degrees,
        crop_zoom,
        max_side,
        aspect,
        Measured::default(),
        None,
        None,
    )
}

/// The frames to develop, and whether to merge them or keep only the sharpest (#83).
struct Burst<'a> {
    frames: &'a [RawFrame],
    /// Why the frames could not be developed together: then only the sharpest is developed.
    fallback: Option<&'a str>,
}

impl<'a> Burst<'a> {
    fn together(frames: &'a [RawFrame]) -> Self {
        Self {
            frames,
            fallback: None,
        }
    }
}

/// [`develop_frames`] with the models' findings asked for after merge; a full-size photo goes
/// through `hardware` when given (#112), the software encoder otherwise or if it declines.
#[allow(clippy::too_many_arguments)] // each is a separate fact the app passes through
fn develop_frames_late(
    burst: Burst<'_>,
    faces: impl FnOnce() -> Option<FrameFaces>,
    aux: impl FnOnce() -> Result<AuxInputs, FfiError>,
    rotation_degrees: u16,
    crop_zoom: f32,
    max_side: Option<u32>,
    aspect: Option<PhotoAspect>,
    measured: Measured,
    hardware: Option<Arc<dyn JpegEncoder>>,
    portrait: Option<f32>,
) -> Result<DevelopResult, FfiError> {
    let entered = std::time::Instant::now();
    // The core clamps the f-number to its range; a NaN or infinity is not a number to clamp.
    if let Some(f) = portrait.filter(|f| !f.is_finite()) {
        return Err(invalid(format!("portrait f-number {f} is not finite")));
    }
    let settings = Settings {
        portrait: portrait.map(|f_number| PortraitLook { f_number }),
        rotation_degrees,
        crop_zoom,
        aspect: aspect.map(PhotoAspect::checked).transpose()?,
        exif_orientation: true,
        hdr_gain_map: max_side.is_none(),
        // The 8 bits the JPEG encoder takes, written by the last finishing pass itself (#93);
        // a downscaled develop averages the 16-bit pixels first.
        output: if max_side.is_some() {
            PixelFormat::Rgb16
        } else if cfg!(target_os = "android") {
            PixelFormat::Rgba8
        } else {
            PixelFormat::Rgb8
        },
        ..Settings::default()
    };
    // A malformed mask from the app is an error; it is reported after the develop.
    let mut late_error = None;
    let dev = match burst.fallback {
        None => calotype_pipeline::develop_late(
            burst.frames,
            faces,
            || {
                aux().unwrap_or_else(|e| {
                    late_error = Some(e);
                    AuxInputs::default()
                })
            },
            &settings,
        ),
        Some(reason) => {
            calotype_pipeline::develop_sharpest(burst.frames, &aux()?, &settings, reason)
        }
    };
    let mut dev = dev.map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    if let Some(e) = late_error {
        return Err(e);
    }
    dev.record.burst_exposure = measured.exposure.map(BurstExposurePlan::recorded);
    dev.record.thermal = measured.thermal.map(|t| calotype_pipeline::Thermal {
        headroom: t.headroom.filter(|h| h.is_finite()),
        forecast_s: t.forecast_s,
        status: t.status,
        hint_session: t.hint_session,
    });
    // Downscaling and JPEG encoding are a step too: the record's times add up to the develop.
    let started = std::time::Instant::now();
    let longer = dev.image.width().max(dev.image.height());
    let factor = max_side.map_or(1, |m| longer.div_ceil(m.max(1) as usize));
    let image = match &dev.image {
        Pixels::Rgb16(img) if factor > 1 => Pixels::Rgb16(box_downscale(img, factor)),
        _ => dev.image,
    };
    // The camera's encoder when the app gives one (#112, ADR-0041); the record names which one
    // made the photo, and why the camera's did not when it declined.
    let mut hw_params = serde_json::Map::new();
    let hardware = hardware.filter(|_| max_side.is_none());
    let hw = hardware.as_deref().map(|encoder| {
        let rgba = rgba_pixels(&image);
        let (w, h) = (image.width(), image.height());
        hardware_jpeg::encode(encoder, &rgba, w, h, JPEG_QUALITY, &mut hw_params)
    });
    let (jpeg, encoder, w, h, hw_bits) = match hw {
        Some(Ok((bits, name))) => {
            let (w, h) = (image.width() as u32, image.height() as u32);
            (
                bits.clone(),
                std::borrow::Cow::Owned(name),
                w,
                h,
                Some(bits),
            )
        }
        other => {
            if let Some(Err(reason)) = other {
                hw_params.insert("declined".into(), reason.into());
            }
            let (j, e, w, h) = encode_jpeg(&image, JPEG_QUALITY)?;
            (j, std::borrow::Cow::Borrowed(e), w, h, None)
        }
    };
    // The pixels are in the sensor's orientation; the tag turns them upright (the record's
    // "orient" step). It is written before the place and the Content Credentials, so the
    // signature covers it.
    let orientation = exif_orientation(dev.orientation_degrees);
    let jpeg = with_orientation(jpeg, orientation);
    // The gain map goes in last, after the orientation tag: the photo's own bytes stay as the
    // encoder made them, and the MPF offsets count from the MPF segment, so the place and the
    // Content Credentials can still go in before it (ADR-0034).
    let (jpeg, ultra_hdr) = match &dev.gain_map {
        Some(m) => {
            let gm = calotype_finish::ultra_hdr::encode_gain_map(m)
                .map_err(|e| FfiError::Develop { msg: e.to_string() })?;
            match calotype_finish::ultra_hdr::assemble(&jpeg, &gm, m.max_log2) {
                Some(file) => (
                    file,
                    serde_json::json!({
                        "format": "Ultra HDR (Adobe gain map 1.0 XMP, MPF)",
                        "gain_map_px": [m.image.width, m.image.height],
                        "gain_map_bytes": gm.len(),
                        "gain_map_quality": calotype_finish::ultra_hdr::GAIN_MAP_QUALITY,
                        "max_boost": (f64::from(m.max_log2.exp2()) * 1000.0).round() / 1000.0,
                    }),
                ),
                None => (jpeg, serde_json::Value::Null),
            }
        }
        None => (jpeg, serde_json::Value::Null),
    };
    let (w, h) = if dev.orientation_degrees % 180 == 90 {
        (h, w)
    } else {
        (w, h)
    };
    let mut params = serde_json::Map::new();
    params.insert("quality".into(), JPEG_QUALITY.into());
    params.insert("encoder".into(), encoder.into());
    params.insert("pixels".into(), format!("{:?}", image.format()).into());
    params.insert("downscale_factor".into(), factor.into());
    params.insert("exif_orientation".into(), orientation.into());
    params.insert("ultra_hdr".into(), ultra_hdr);
    if hardware.is_some() {
        params.insert("hardware".into(), hw_params.into());
    }
    dev.record.steps.push(calotype_pipeline::Step {
        name: "jpeg".into(),
        params,
        duration_ms: started.elapsed().as_secs_f64() * 1e3,
    });
    let record_json =
        serde_json::to_string(&dev.record).map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    let core_ms = entered.elapsed().as_secs_f64() * 1e3;
    // Debug comparison (docs/tests/hardware-jpeg.md): the same pixels through the software
    // encoder too, after the record is written, so its time is not the photo's.
    if let (Some(encoder), Some(bits)) = (hardware.as_deref(), hw_bits)
        && encoder.compare()
    {
        let started = std::time::Instant::now();
        if let Ok((software, _, _, _)) = encode_jpeg(&image, JPEG_QUALITY) {
            encoder.compared(bits, software, started.elapsed().as_secs_f64() * 1e3);
        }
    }
    Ok(DevelopResult {
        width: w,
        height: h,
        jpeg,
        record_json,
        core_ms,
    })
}

/// EXIF Orientation for a clockwise turn that makes the image upright: 1 (none), 6 (90°),
/// 3 (180°) or 8 (270°).
fn exif_orientation(clockwise_degrees: u16) -> u16 {
    match clockwise_degrees % 360 {
        90 => 6,
        180 => 3,
        270 => 8,
        _ => 1,
    }
}

/// `jpeg` with an EXIF segment holding only the Orientation tag, placed after SOI and the JFIF
/// segment if there is one. Orientation 1 (upright) leaves the bytes as they are.
fn with_orientation(jpeg: Vec<u8>, orientation: u16) -> Vec<u8> {
    if orientation == 1 || jpeg.len() < 4 || jpeg[..2] != [0xFF, 0xD8] {
        return jpeg;
    }
    // APP1: "Exif\0\0", a big-endian TIFF header, IFD0 with one SHORT entry (0x0112), no next IFD.
    let [hi, lo] = orientation.to_be_bytes();
    #[rustfmt::skip]
    let app1: [u8; 36] = [
        0xFF, 0xE1, 0x00, 0x22,
        b'E', b'x', b'i', b'f', 0, 0,
        b'M', b'M', 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
        0x00, 0x01,
        0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, hi, lo, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00,
    ];
    let mut at = 2;
    if jpeg.len() >= 6 && jpeg[2..4] == [0xFF, 0xE0] {
        at += 2 + usize::from(u16::from_be_bytes([jpeg[4], jpeg[5]]));
    }
    let at = at.min(jpeg.len());
    let mut out = Vec::with_capacity(jpeg.len() + app1.len());
    out.extend_from_slice(&jpeg[..at]);
    out.extend_from_slice(&app1);
    out.extend_from_slice(&jpeg[at..]);
    out
}

const JPEG_QUALITY: u8 = 95;

/// The photo as a JPEG, which encoder made it, and its size. On Android: the platform's encoder
/// (`AndroidBitmap_compress`, libjpeg-turbo with NEON, #93), given the RGBA pixels the pipeline
/// wrote; elsewhere, or if that fails: the `image` crate's.
fn encode_jpeg(img: &Pixels, quality: u8) -> Result<(Vec<u8>, &'static str, u32, u32), FfiError> {
    let (w, h) = (img.width(), img.height());
    #[cfg(target_os = "android")]
    {
        let rgba = rgba_pixels(img);
        if let Some(j) = android_jpeg::encode(rgba.as_flattened(), w, h, quality) {
            return Ok((
                j,
                "android platform (AndroidBitmap_compress)",
                w as u32,
                h as u32,
            ));
        }
    }
    let buf =
        image::RgbImage::from_raw(w as u32, h as u32, img.to_rgb8_bytes()).ok_or_else(|| {
            FfiError::Develop {
                msg: "image buffer".into(),
            }
        })?;
    let mut jpeg = Vec::new();
    image::codecs::jpeg::JpegEncoder::new_with_quality(&mut jpeg, quality)
        .encode_image(&buf)
        .map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    Ok((jpeg, "image crate", w as u32, h as u32))
}

/// The photo's 8-bit RGBA pixels: as the pipeline wrote them (Android) or converted.
fn rgba_pixels(img: &Pixels) -> std::borrow::Cow<'_, [[u8; 4]]> {
    match img {
        Pixels::Rgba8(p) => std::borrow::Cow::Borrowed(&p.data),
        _ => std::borrow::Cow::Owned(rgba8(img)),
    }
}

/// 8-bit RGBA pixels of a photo developed in another format (a downscaled one).
fn rgba8(img: &Pixels) -> Vec<[u8; 4]> {
    img.to_rgb8_bytes()
        .as_chunks::<3>()
        .0
        .iter()
        .map(|&[r, g, b]| [r, g, b, 255])
        .collect()
}

#[cfg(target_os = "android")]
mod android_jpeg {
    use ndk_sys::{
        ADataSpace, ANDROID_BITMAP_FLAGS_ALPHA_OPAQUE, AndroidBitmap_compress,
        AndroidBitmapCompressFormat, AndroidBitmapFormat, AndroidBitmapInfo,
    };
    use std::os::raw::c_void;

    unsafe extern "C" fn write(ctx: *mut c_void, data: *const c_void, size: usize) -> bool {
        // SAFETY: `ctx` is the `&mut Vec<u8>` passed to AndroidBitmap_compress below, alive and
        // not otherwise borrowed for the whole call.
        let out = unsafe { &mut *(ctx as *mut Vec<u8>) };
        // SAFETY: `data` points to `size` readable bytes for the duration of this callback
        // (bitmap.h, AndroidBitmap_CompressWriteFunc).
        let bytes = unsafe { std::slice::from_raw_parts(data as *const u8, size) };
        out.extend_from_slice(bytes);
        true
    }

    /// `None` if the platform encoder fails; the caller falls back to the Rust encoder.
    pub fn encode(rgba: &[u8], width: usize, height: usize, quality: u8) -> Option<Vec<u8>> {
        let info = AndroidBitmapInfo {
            width: width as u32,
            height: height as u32,
            stride: width as u32 * 4,
            format: AndroidBitmapFormat::ANDROID_BITMAP_FORMAT_RGBA_8888.0 as i32,
            flags: ANDROID_BITMAP_FLAGS_ALPHA_OPAQUE,
        };
        let mut out: Vec<u8> = Vec::with_capacity(width * height / 2);
        // SAFETY: `info` describes `rgba` exactly (width × height RGBA_8888, stride width × 4,
        // `rgba.len()` = stride × height); `rgba` and `out` outlive the call; `write` only
        // appends to `out` through the context pointer.
        let r = unsafe {
            AndroidBitmap_compress(
                &info,
                ADataSpace::ADATASPACE_SRGB.0,
                rgba.as_ptr() as *const c_void,
                AndroidBitmapCompressFormat::ANDROID_BITMAP_COMPRESS_FORMAT_JPEG.0 as i32,
                i32::from(quality),
                &mut out as *mut Vec<u8> as *mut c_void,
                Some(write),
            )
        };
        (r == 0 && !out.is_empty()).then_some(out)
    }
}

/// Averages `k`×`k` blocks (edge pixels that do not fill a block are dropped).
fn box_downscale(img: &calotype_image::Rgb16Image, k: usize) -> calotype_image::Rgb16Image {
    if k <= 1 {
        return img.clone();
    }
    let (w, h) = (img.width / k, img.height / k);
    let data = (0..w * h)
        .map(|i| {
            let (x0, y0) = ((i % w) * k, (i / w) * k);
            let mut sum = [0u64; 3];
            for y in y0..y0 + k {
                for p in &img.data[y * img.width + x0..][..k] {
                    for c in 0..3 {
                        sum[c] += p[c] as u64;
                    }
                }
            }
            sum.map(|v| (v / (k * k) as u64) as u16)
        })
        .collect();
    Plane::from_vec(w, h, data)
}

/// RAW frames copied out of their HardwareBuffers into Rust memory, ready to develop. Copying
/// first lets the camera have its buffers back within a few hundred milliseconds instead of
/// waiting for the whole develop.
#[derive(uniffi::Object)]
pub struct CopiedFrames {
    frames: Vec<RawFrame>,
}

#[uniffi::export]
impl CopiedFrames {
    pub fn count(&self) -> u32 {
        self.frames.len() as u32
    }

    /// Aligns, merges and finishes the frames into a JPEG plus its processing record, rotated
    /// clockwise by `rotation_degrees` to be upright.
    /// `ml` gives what the on-device models found in [`Self::preview`], or None to develop
    /// without it; it is called after merge, so the models can run while the frames are aligned.
    /// `lens` straightens the photo with the camera's calibration (#36); None leaves it as drawn.
    /// `crop_zoom` is the viewfinder's zoom on this camera: above 1 the photo is the centre
    /// 1/`crop_zoom` of the frame at its own pixel count (never upscaled), recorded as "crop".
    /// Re-developing passes the zoom the photo's record names.
    /// `aspect` crops the upright photo to the user's shape (#73); None keeps the sensor's.
    /// `thermal` is the phone's thermal state, written into the record as is (#109).
    /// `exposure` is the burst's exposure plan (#97), recorded as is.
    /// `jpeg` is the camera's encoder (#112, ADR-0041); None, or a refusal, encodes in software.
    /// `portrait` is the f-number of the portrait look (#78), blurring the background around the
    /// person mask; None develops without it. It must be finite; the core clamps it to its range.
    #[uniffi::method(default(aspect = None, thermal = None, exposure = None, jpeg = None, portrait = None))]
    #[allow(clippy::too_many_arguments)] // each is a separate fact the app passes through
    pub fn develop(
        &self,
        rotation_degrees: u16,
        ml: Arc<dyn MlSource>,
        lens: Option<LensCorrection>,
        crop_zoom: f32,
        aspect: Option<PhotoAspect>,
        thermal: Option<ThermalReading>,
        exposure: Option<BurstExposurePlan>,
        jpeg: Option<Arc<dyn JpegEncoder>>,
        portrait: Option<f32>,
    ) -> Result<DevelopResult, FfiError> {
        let lens = lens.map(|l| LensProfile { k1: l.k1, k2: l.k2 });
        develop_frames_late(
            Burst::together(&self.frames),
            || ml.frame_faces().map(faces_from),
            || {
                let mut aux = ml.get().map(aux_from).transpose()?.unwrap_or_default();
                aux.lens = lens;
                Ok(aux)
            },
            rotation_degrees,
            crop_zoom,
            None,
            aspect,
            Measured { thermal, exposure },
            jpeg,
            portrait,
        )
    }

    /// When [`Self::develop`] failed with `reason` (#83, ADR-0037): the sharpest frame developed
    /// on its own, full size, so the shot still gives a photo. Without the models' findings (they
    /// may be what failed); the record's "merge_fallback" step says why it was not merged.
    /// `exposure` is the burst's exposure plan (#97), recorded as is; `jpeg` as in [`Self::develop`].
    #[uniffi::method(default(aspect = None, thermal = None, exposure = None, jpeg = None))]
    #[allow(clippy::too_many_arguments)] // each is a separate fact the app passes through
    pub fn develop_fallback(
        &self,
        reason: String,
        rotation_degrees: u16,
        lens: Option<LensCorrection>,
        crop_zoom: f32,
        aspect: Option<PhotoAspect>,
        thermal: Option<ThermalReading>,
        exposure: Option<BurstExposurePlan>,
        jpeg: Option<Arc<dyn JpegEncoder>>,
    ) -> Result<DevelopResult, FfiError> {
        let aux = AuxInputs {
            lens: lens.map(|l| LensProfile { k1: l.k1, k2: l.k2 }),
            ..AuxInputs::default()
        };
        develop_frames_late(
            Burst {
                frames: &self.frames,
                fallback: Some(&reason),
            },
            || None,
            || Ok(aux),
            rotation_degrees,
            crop_zoom,
            None,
            aspect,
            Measured { thermal, exposure },
            jpeg,
            None,
        )
    }

    /// The calibration checkerboard (9 × 6 inner corners) in the newest frame, or None. Found in
    /// the half-resolution luma, in sensor orientation.
    pub fn find_board(&self) -> Option<BoardCorners> {
        let frame = self.frames.last()?;
        let mut luma = frame.luma_half();
        // Linear RAW is dark; stretch so the board's white is near 1 (the detector's scale).
        let mut sample: Vec<f32> = luma.data.iter().step_by(13).copied().collect();
        let k = (sample.len() * 99 / 100).min(sample.len().saturating_sub(1));
        let p99 = *sample.select_nth_unstable_by(k, f32::total_cmp).1;
        let gain = 1.0 / p99.max(1e-4);
        luma.data.iter_mut().for_each(|v| *v = (*v * gain).min(1.0));
        let grid = calotype_calib::detect(
            &luma,
            calotype_calib::BOARD_COLS,
            calotype_calib::BOARD_ROWS,
        )?;
        Some(BoardCorners {
            width: luma.width as u32,
            height: luma.height as u32,
            points: grid.points.iter().flatten().copied().collect(),
        })
    }

    /// The first frame as a small upright sRGB image, for the on-device models. The masks they
    /// return line up with the merged photo to within the alignment shift, far below a mask pixel.
    pub fn preview(&self, max_side: u32, rotation_degrees: u16) -> PreviewImage {
        let img = calotype_pipeline::preview(&self.frames[0], max_side as usize, rotation_degrees);
        PreviewImage {
            width: img.width as u32,
            height: img.height as u32,
            rgb: img.data.iter().flatten().copied().collect(),
        }
    }

    /// A small upright sRGB crop of `region` (shares of the upright photo) from every frame, for
    /// the eye models (#129); only the region's pixels are read, the frames in parallel. Only
    /// the steadiest frames are cropped (`calotype_pipeline::EYE_FRAMES`); the others are None.
    pub fn face_previews(
        &self,
        region: FaceRect,
        max_side: u32,
        rotation_degrees: u16,
    ) -> Vec<Option<PreviewImage>> {
        calotype_pipeline::face_previews(
            &self.frames,
            [region.x0, region.y0, region.x1, region.y1],
            max_side as usize,
            rotation_degrees,
        )
        .into_iter()
        .map(|img| {
            img.map(|img| PreviewImage {
                width: img.width as u32,
                height: img.height as u32,
                rgb: img.data.iter().flatten().copied().collect(),
            })
        })
        .collect()
    }

    /// Keeps the burst for re-developing (ADR-0011): every frame as a zstd-compressed DNG
    /// (`00.dng.zst`, …) in `dir`, which must exist. Lossless, about a third of the DNG size.
    /// Returns the bytes written.
    pub fn keep_burst(&self, dir: String) -> Result<u64, FfiError> {
        let mut total = 0;
        for (i, f) in self.frames.iter().enumerate() {
            let packed = zstd::bulk::compress(&calotype_dng::write_dng_bytes(f), KEEP_LEVEL)
                .map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
            std::fs::write(
                std::path::Path::new(&dir).join(format!("{i:02}.dng.zst")),
                &packed,
            )
            .map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
            total += packed.len() as u64;
        }
        Ok(total)
    }

    /// The "before" of the review screen's comparison: frame `reference` developed on its own
    /// (no merge), at most `max_side` pixels on its longer side, cropped like the photo and in
    /// its `aspect`.
    #[uniffi::method(default(aspect))]
    pub fn develop_single(
        &self,
        reference: u32,
        rotation_degrees: u16,
        crop_zoom: f32,
        max_side: u32,
        aspect: Option<PhotoAspect>,
    ) -> Result<DevelopResult, FfiError> {
        let frame = self
            .frames
            .get(reference as usize)
            .ok_or_else(|| invalid(format!("no frame {reference} of {}", self.frames.len())))?;
        develop_frames(
            std::slice::from_ref(frame),
            &AuxInputs::default(),
            rotation_degrees,
            crop_zoom,
            Some(max_side),
            aspect,
        )
    }
}

/// The photo's shape, longer side to shorter (4:3, 16:9, 1:1), chosen in the app (#73).
#[derive(uniffi::Record, Clone, Copy, Debug)]
pub struct PhotoAspect {
    pub long: u32,
    pub short: u32,
}

impl PhotoAspect {
    fn checked(self) -> Result<calotype_pipeline::Aspect, FfiError> {
        calotype_pipeline::Aspect::parse(&format!("{}:{}", self.long, self.short))
            .ok_or_else(|| invalid(format!("aspect {}:{}", self.long, self.short)))
    }
}

/// A lens profile from the in-app calibration: radial, `d = u (1 + k1 r² + k2 r⁴)` (calotype-finish).
#[derive(uniffi::Record, Clone, Copy, Debug)]
pub struct LensCorrection {
    pub k1: f32,
    pub k2: f32,
}

/// The calibration board's inner corners in one frame: x, y pairs, row by row, in a
/// `width` × `height` image (half-resolution, sensor orientation).
#[derive(uniffi::Record, Clone, Debug)]
pub struct BoardCorners {
    pub width: u32,
    pub height: u32,
    pub points: Vec<f32>,
}

/// The fitted profile and how bent the board's lines were before and after (RMS share of line
/// half-length).
#[derive(uniffi::Record, Clone, Copy, Debug)]
pub struct LensFit {
    pub k1: f32,
    pub k2: f32,
    pub bend_before: f32,
    pub bend_after: f32,
}

/// Fits the lens profile from the boards found during calibration; None with fewer than three,
/// or boards of different frame sizes.
#[uniffi::export]
pub fn fit_lens(views: Vec<BoardCorners>) -> Option<LensFit> {
    let first = views.first()?;
    let (w, h) = (first.width, first.height);
    let n = calotype_calib::BOARD_COLS * calotype_calib::BOARD_ROWS;
    let grids: Vec<calotype_calib::Grid> = views
        .iter()
        .filter(|v| (v.width, v.height) == (w, h) && v.points.len() == 2 * n)
        .map(|v| calotype_calib::Grid {
            cols: calotype_calib::BOARD_COLS,
            rows: calotype_calib::BOARD_ROWS,
            points: v.points.as_chunks::<2>().0.to_vec(),
        })
        .collect();
    let f = calotype_calib::fit(&grids, w as usize, h as usize)?;
    Some(LensFit {
        k1: f.profile.k1,
        k2: f.profile.k2,
        bend_before: f.bend_before,
        bend_after: f.bend_after,
    })
}

/// A JPEG decoded upright (its EXIF Orientation applied) and shrunk so its longer side is at most
/// `max_side` (Assist describes saved photos at the size it measures live views).
#[uniffi::export]
pub fn decode_jpeg(jpeg: Vec<u8>, max_side: u32) -> Result<PreviewImage, FfiError> {
    use image::ImageDecoder;
    let mut decoder = image::codecs::jpeg::JpegDecoder::new(std::io::Cursor::new(&jpeg))
        .map_err(|e| invalid(e.to_string()))?;
    let orientation = decoder.orientation().map_err(|e| invalid(e.to_string()))?;
    let mut img = image::DynamicImage::from_decoder(decoder)
        .map_err(|e| invalid(e.to_string()))?
        .thumbnail(max_side, max_side);
    img.apply_orientation(orientation);
    let img = img.into_rgb8();
    Ok(PreviewImage {
        width: img.width(),
        height: img.height(),
        rgb: img.into_raw(),
    })
}

/// What the on-device models found, delivered when develop needs it (after merge): Kotlin starts
/// the models before calling [`CopiedFrames::develop`] and waits for them here.
#[uniffi::export(with_foreign)]
pub trait MlSource: Send + Sync {
    fn get(&self) -> Option<MlInputs>;
    /// The face and each frame's eyes (#129), asked for before alignment: Kotlin runs these
    /// models first, ahead of the segmenter. None develops as before.
    fn frame_faces(&self) -> Option<FrameFaceScores>;
}

/// The key that signs Content Credentials (ADR-0010), implemented in Kotlin over an Android
/// Keystore key: ECDSA P-256, SHA-256.
#[uniffi::export(with_foreign)]
pub trait ClaimSigner: Send + Sync {
    /// X.509 SubjectPublicKeyInfo DER (`PublicKey.getEncoded()`).
    fn public_key(&self) -> Vec<u8>;
    /// A DER signature over `data` (`Signature("SHA256withECDSA")`).
    fn sign(&self, data: Vec<u8>) -> Result<Vec<u8>, FfiError>;
}

struct Keystore(Arc<dyn ClaimSigner>);

impl calotype_c2pa::KeySigner for Keystore {
    fn public_key(&self) -> Vec<u8> {
        self.0.public_key()
    }

    fn sign(&self, data: &[u8]) -> Result<Vec<u8>, String> {
        self.0.sign(data.to_vec()).map_err(|e| e.to_string())
    }
}

fn signing(e: calotype_c2pa::Error) -> FfiError {
    FfiError::Signing { msg: e.to_string() }
}

/// A self-signed certificate (PEM) for the signer's key. Make it once and keep it with the key.
#[uniffi::export]
pub fn c2pa_certificate(signer: Arc<dyn ClaimSigner>) -> Result<String, FfiError> {
    calotype_c2pa::certificate(&Keystore(signer)).map_err(signing)
}

/// `jpeg` with Content Credentials built from the ProcessingRecord, signed by `signer`.
#[uniffi::export]
pub fn sign_jpeg(
    jpeg: Vec<u8>,
    record_json: String,
    cert_pem: String,
    signer: Arc<dyn ClaimSigner>,
) -> Result<Vec<u8>, FfiError> {
    calotype_c2pa::sign_jpeg(&jpeg, &record_json, &cert_pem, Arc::new(Keystore(signer)))
        .map_err(signing)
}

/// zstd level for kept bursts: level 1 is within 6 % of level 3's size at a third of the time.
const KEEP_LEVEL: i32 = 1;

/// A burst kept by [`CopiedFrames::keep_burst`], read back for re-developing. `device` names the
/// camera in the new record, as at capture.
#[uniffi::export]
pub fn load_kept_burst(
    dir: String,
    device: String,
) -> Result<std::sync::Arc<CopiedFrames>, FfiError> {
    let mut paths: Vec<_> = std::fs::read_dir(&dir)
        .map_err(|e| invalid(format!("{dir}: {e}")))?
        .filter_map(|e| e.ok().map(|e| e.path()))
        .filter(|p| p.to_string_lossy().ends_with(".dng.zst"))
        .collect();
    paths.sort();
    if paths.is_empty() {
        return Err(invalid(format!("no kept frames in {dir}")));
    }
    let frames = paths
        .iter()
        .map(|p| {
            let packed = std::fs::read(p).map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
            let dng = zstd::stream::decode_all(packed.as_slice())
                .map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
            let mut f = calotype_dng::read_dng_bytes(&dng).map_err(|e| invalid(e.to_string()))?;
            f.device = device.clone();
            Ok(f)
        })
        .collect::<Result<Vec<_>, FfiError>>()?;
    Ok(std::sync::Arc::new(CopiedFrames { frames }))
}

/// The size of a kept frame (`00.dng.zst`) once unpacked, read from its zstd header, so the
/// share sheet can say how much a DNG adds without unpacking it.
#[uniffi::export]
pub fn kept_frame_size(path: String) -> Result<u64, FfiError> {
    use std::io::Read;
    let mut head = [0u8; 18];
    let n = std::fs::File::open(&path)
        .and_then(|mut f| f.read(&mut head))
        .map_err(|e| invalid(format!("{path}: {e}")))?;
    zstd::zstd_safe::get_frame_content_size(&head[..n])
        .ok()
        .flatten()
        .ok_or_else(|| invalid(format!("{path}: no content size")))
}

/// Unpacks one kept frame (`00.dng.zst`) to a plain DNG at `dst`, for sharing a copy of the RAW.
/// The kept frame stays as it is. Returns the DNG's size.
#[uniffi::export]
pub fn unpack_kept_frame(src: String, dst: String) -> Result<u64, FfiError> {
    let packed = std::fs::read(&src).map_err(|e| invalid(format!("{src}: {e}")))?;
    let dng = zstd::stream::decode_all(packed.as_slice())
        .map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
    std::fs::write(&dst, &dng).map_err(|e| FfiError::Buffer { msg: e.to_string() })?;
    Ok(dng.len() as u64)
}

/// Copies RAW frames handed over as `AHardwareBuffer` handles (from `HardwareBuffers.use` in
/// Kotlin). The caller keeps ownership of the handles and may close the images afterwards.
#[uniffi::export]
pub fn ingest_hardware_buffers(
    handles: Vec<u64>,
    metas: Vec<FrameMeta>,
    device: String,
) -> Result<std::sync::Arc<CopiedFrames>, FfiError> {
    if handles.is_empty() || handles.len() != metas.len() {
        return Err(invalid(format!(
            "{} buffers, {} metadata entries",
            handles.len(),
            metas.len()
        )));
    }
    let frames = handles
        .iter()
        .zip(&metas)
        .map(|(&h, m)| frame_from_parts(m, hwbuf::read_raw16(h, m.width, m.height)?, &device))
        .collect::<Result<Vec<_>, _>>()?;
    Ok(std::sync::Arc::new(CopiedFrames { frames }))
}

/// Releases a handle from `HardwareBuffers.acquire`.
#[uniffi::export]
pub fn release_hardware_buffer(handle: u64) {
    hwbuf::release(handle);
}

#[cfg(target_os = "android")]
mod hwbuf {
    use super::FfiError;
    use ndk_sys::{AHardwareBuffer, AHardwareBuffer_Desc};

    /// RAW16 / RAW_SENSOR (HAL_PIXEL_FORMAT_RAW16).
    const FORMAT_RAW16: u32 = 0x20;

    fn err(msg: impl Into<String>) -> FfiError {
        FfiError::Buffer { msg: msg.into() }
    }

    /// Copies a locked RAW16 buffer into a row-major Vec without stride padding.
    pub fn read_raw16(handle: u64, width: u32, height: u32) -> Result<Vec<u16>, FfiError> {
        let hb = handle as usize as *mut AHardwareBuffer;
        if hb.is_null() {
            return Err(err("null buffer handle"));
        }
        let mut desc: AHardwareBuffer_Desc = AHardwareBuffer_Desc {
            width: 0,
            height: 0,
            layers: 0,
            format: 0,
            usage: 0,
            stride: 0,
            rfu0: 0,
            rfu1: 0,
        };
        // SAFETY: `hb` is a handle acquired by `nativeAcquire` and not yet released (the Kotlin
        // wrapper releases only after this call returns); `desc` is a valid out-parameter.
        unsafe { ndk_sys::AHardwareBuffer_describe(hb, &mut desc) };
        if desc.format != FORMAT_RAW16 || desc.width != width || desc.height != height {
            return Err(err(format!(
                "buffer is format 0x{:x} {}x{}, expected RAW16 {width}x{height}",
                desc.format, desc.width, desc.height
            )));
        }
        let mut ptr: *mut std::ffi::c_void = std::ptr::null_mut();
        let usage = ndk_sys::AHardwareBuffer_UsageFlags::AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN.0;
        // SAFETY: same live handle; fence -1 means no fence; a null rect locks the whole buffer;
        // `ptr` receives the mapping, valid until the matching unlock below.
        let rc =
            unsafe { ndk_sys::AHardwareBuffer_lock(hb, usage, -1, std::ptr::null(), &mut ptr) };
        if rc != 0 || ptr.is_null() {
            return Err(err(format!("lock failed ({rc})")));
        }
        let (w, h, stride) = (width as usize, height as usize, desc.stride as usize);
        let mut out = Vec::with_capacity(w * h);
        for y in 0..h {
            // SAFETY: the locked RAW16 mapping holds `height` rows of `stride` u16 samples, and
            // `stride >= width` for a valid buffer, so each row slice is in bounds and aligned.
            let row = unsafe { std::slice::from_raw_parts((ptr as *const u16).add(y * stride), w) };
            out.extend_from_slice(row);
        }
        // SAFETY: unlocks the lock taken above on the same live handle; no fence requested.
        let rc = unsafe { ndk_sys::AHardwareBuffer_unlock(hb, std::ptr::null_mut()) };
        if rc != 0 {
            return Err(err(format!("unlock failed ({rc})")));
        }
        Ok(out)
    }

    pub fn release(handle: u64) {
        let hb = handle as usize as *mut AHardwareBuffer;
        if !hb.is_null() {
            // SAFETY: releases the reference taken by `nativeAcquire`; the handle is not used after.
            unsafe { ndk_sys::AHardwareBuffer_release(hb) };
        }
    }

    /// JNI: `HardwareBuffers.nativeAcquire(HardwareBuffer): Long` in shared/native. Takes a
    /// reference to the buffer behind a Java `HardwareBuffer`, without copying its memory.
    ///
    /// # Safety
    /// Called by the JVM with a valid `JNIEnv` and a non-null `android.hardware.HardwareBuffer`.
    #[unsafe(no_mangle)]
    pub unsafe extern "system" fn Java_com_codeaiforge_calotype_shared_nativebridge_HardwareBuffers_nativeAcquire(
        env: *mut jni_sys::JNIEnv,
        _class: jni_sys::jclass,
        buffer: jni_sys::jobject,
    ) -> i64 {
        // SAFETY: `env` and `buffer` come from the JVM for this call (see # Safety). The returned
        // pointer is borrowed from the Java object, so we take our own reference before returning.
        unsafe {
            let hb = ndk_sys::AHardwareBuffer_fromHardwareBuffer(env, buffer);
            if hb.is_null() {
                return 0;
            }
            ndk_sys::AHardwareBuffer_acquire(hb);
            hb as usize as i64
        }
    }
}

#[cfg(not(target_os = "android"))]
mod hwbuf {
    use super::FfiError;

    pub fn read_raw16(_handle: u64, _width: u32, _height: u32) -> Result<Vec<u16>, FfiError> {
        Err(FfiError::Buffer {
            msg: "HardwareBuffer is only available on Android".into(),
        })
    }

    pub fn release(_handle: u64) {}
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::synth::{self, BurstSpec, Waves};

    fn meta(f: &RawFrame) -> FrameMeta {
        FrameMeta {
            width: f.data.width as u32,
            height: f.data.height as u32,
            cfa: "RGGB".into(),
            black: f.black.to_vec(),
            white: f.white,
            exposure_ns: f.exposure_ns,
            iso: f.iso,
            timestamp_ns: f.timestamp_ns,
            color_matrix: f.color_matrix.to_vec(),
            as_shot_neutral: f.as_shot_neutral.to_vec(),
            noise: f.noise.map(|n| n.to_vec()),
            focus_position: f.focus_position,
            ois_on: f.ois_on,
            exposure_compensation_ev: f.exposure_compensation_ev,
            metering_point: f.metering_point.map(|p| p.to_vec()),
            face_metering_ev: f.face_metering_ev,
            predicted_blur_px: f.predicted_blur_px,
            shading: None,
        }
    }

    /// The models' findings, ready at once.
    struct Ready(Option<MlInputs>, Option<FrameFaceScores>);

    impl MlSource for Ready {
        fn get(&self) -> Option<MlInputs> {
            self.0.clone()
        }
        fn frame_faces(&self) -> Option<FrameFaceScores> {
            self.1.clone()
        }
    }

    fn ready(ml: Option<MlInputs>) -> Arc<dyn MlSource> {
        Arc::new(Ready(ml, None))
    }

    /// #129: a crop of the face from every frame for the eye models, and their scores reach the
    /// reference choice; scores out of range are dropped, not trusted.
    #[test]
    fn face_crops_and_eye_scores_reach_the_reference_choice() {
        let spec = BurstSpec {
            width: 96,
            height: 64,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 1.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 5,
            moving_square: false,
        };
        let copied = CopiedFrames {
            frames: synth::burst(&Waves::new(3), &spec).0,
        };
        let face = FaceRect {
            x0: 0.25,
            y0: 0.25,
            x1: 0.75,
            y1: 0.75,
            score: 0.9,
        };
        let crops = copied.face_previews(face.clone(), 16, 0);
        assert_eq!(crops.len(), 3);
        assert_eq!(
            crops[0].as_ref().map(|c| (c.width, c.height)).unwrap(),
            (12, 8),
            "24x16 quads / 2"
        );

        let record = |eyes: Vec<Option<f32>>| -> serde_json::Value {
            let faces = FrameFaceScores {
                face: face.clone(),
                eyes_closed: eyes,
            };
            let r = copied
                .develop(
                    0,
                    Arc::new(Ready(None, Some(faces))),
                    None,
                    1.0,
                    None,
                    None,
                    None,
                    None,
                    None,
                )
                .unwrap();
            let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
            rec["steps"]
                .as_array()
                .unwrap()
                .iter()
                .find(|s| s["name"] == "reference_selection")
                .unwrap()["params"]
                .clone()
        };
        let p = record(vec![Some(0.9), Some(0.1), Some(0.9)]);
        assert_eq!(p["reference_index"], 1, "the only open eyes");
        assert_eq!(p["sharpness_region"], "face");
        let p = record(vec![Some(f32::NAN), Some(1.5), Some(0.1)]);
        assert_eq!(p["eyes_closed"], serde_json::json!([null, null, 0.1f32]));
    }

    #[test]
    fn metadata_and_samples_rebuild_the_frame() {
        let spec = BurstSpec {
            width: 64,
            height: 48,
            frames: 1,
            cfa: Cfa::Rggb,
            max_shift: 0.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 1,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(1), &spec);
        let f = &frames[0];
        let g = frame_from_parts(&meta(f), f.data.data.clone(), "Test").unwrap();
        assert_eq!(g.data, f.data);
        assert_eq!(g.cfa, f.cfa);
        assert_eq!(g.noise, f.noise);
    }

    #[test]
    fn shading_map_reaches_the_frame_and_a_wrong_one_is_refused() {
        let spec = BurstSpec {
            width: 8,
            height: 8,
            frames: 1,
            cfa: Cfa::Rggb,
            max_shift: 0.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 1,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(1), &spec);
        let f = &frames[0];
        let mut m = meta(f);
        m.shading = Some(ShadingMeta {
            width: 2,
            height: 2,
            gains: (1..=16).map(|v| v as f32).collect(),
        });
        let g = frame_from_parts(&m, f.data.data.clone(), "Test").unwrap();
        let map = g.shading.expect("a shading map");
        assert_eq!((map.width, map.height), (2, 2));
        assert_eq!(map.gains[1], [5.0, 6.0, 7.0, 8.0]);
        for gains in [vec![1.0; 15], vec![f32::NAN; 16], vec![0.0; 16]] {
            m.shading = Some(ShadingMeta {
                width: 2,
                height: 2,
                gains,
            });
            assert!(frame_from_parts(&m, f.data.data.clone(), "Test").is_err());
        }
    }

    #[test]
    fn rejects_inconsistent_input() {
        let spec = BurstSpec {
            width: 8,
            height: 8,
            frames: 1,
            cfa: Cfa::Rggb,
            max_shift: 0.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 1,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(1), &spec);
        let mut m = meta(&frames[0]);
        assert!(frame_from_parts(&m, vec![0; 10], "x").is_err());
        m.cfa = "XYZW".into();
        assert!(frame_from_parts(&m, frames[0].data.data.clone(), "x").is_err());
        assert!(matches!(
            ingest_hardware_buffers(vec![], vec![], "x".into()),
            Err(FfiError::InvalidInput { .. })
        ));
    }

    #[test]
    fn decodes_a_jpeg_small() {
        let img = image::RgbImage::from_pixel(400, 300, image::Rgb([200, 100, 50]));
        let mut jpeg = Vec::new();
        img.write_to(
            &mut std::io::Cursor::new(&mut jpeg),
            image::ImageFormat::Jpeg,
        )
        .unwrap();
        let small = decode_jpeg(jpeg, 128).unwrap();
        assert_eq!((small.width, small.height), (128, 96));
        assert_eq!(small.rgb.len(), 128 * 96 * 3);
        assert!(decode_jpeg(vec![1, 2, 3], 128).is_err());
    }

    /// A bright block at the stored top-left shows at the top-right once turned 90° clockwise, as
    /// `Plane::rotated(90)` would have put it; every other byte of the JPEG is kept.
    #[test]
    fn orientation_tag_turns_the_photo_clockwise() {
        let img = image::RgbImage::from_fn(48, 32, |x, y| {
            image::Rgb(if x < 16 && y < 16 { [250; 3] } else { [10; 3] })
        });
        let mut jpeg = Vec::new();
        image::codecs::jpeg::JpegEncoder::new_with_quality(&mut jpeg, 95)
            .encode_image(&img)
            .unwrap();
        assert_eq!(with_orientation(jpeg.clone(), 1), jpeg);
        let tagged = with_orientation(jpeg.clone(), exif_orientation(90));
        assert_eq!(tagged.len(), jpeg.len() + 36);
        // At its own size: `thumbnail` also scales up.
        let shown = decode_jpeg(tagged, 48).unwrap();
        assert_eq!((shown.width, shown.height), (32, 48));
        let at = |x: usize, y: usize| shown.rgb[(y * 32 + x) * 3];
        assert!(
            at(28, 4) > 200 && at(4, 4) < 50,
            "top-right bright, top-left dark"
        );
        assert_eq!(
            [180, 270, 0].map(exif_orientation),
            [3, 8, 1],
            "EXIF values"
        );
    }

    #[test]
    fn the_tripod_limit_the_app_waits_for_is_the_rules() {
        let still = night_tripod_deg_s();
        let scene = |m: f32| ExposureScene {
            ae_exposure_ns: 66_000_000,
            ae_iso: 6000,
            frame_time_ns: 66_000_000,
            motion_deg_s: Some(m),
            ois_on: true,
            focal_px: 2770.0,
            iso_min: 50,
            exposure_max_ns: 16_000_000_000,
            night: true,
        };
        assert!(plan_burst_exposure(scene(still)).tripod);
        assert!(!plan_burst_exposure(scene(still + 0.001)).tripod);
    }

    #[test]
    fn night_plan_crosses_the_ffi() {
        let p = plan_burst_exposure(ExposureScene {
            ae_exposure_ns: 60_000_000,
            ae_iso: 3000,
            frame_time_ns: 70_000_000,
            motion_deg_s: Some(0.05),
            ois_on: true,
            focal_px: 2770.0,
            iso_min: 50,
            exposure_max_ns: 16_000_000_000,
            night: true,
        });
        assert!(p.after_press && p.tripod);
        assert_eq!(p.frames, 12);
        assert_eq!(p.stopped_after, None);
        let rec = serde_json::to_value(p.clone().recorded()).unwrap();
        assert_eq!(rec["tripod"], true);
        assert!(rec.get("stopped_after").is_none(), "{rec}");
        let stopped = BurstExposurePlan {
            stopped_after: Some(6),
            ..p
        };
        assert_eq!(
            serde_json::to_value(stopped.recorded()).unwrap()["stopped_after"],
            6
        );
    }

    #[test]
    fn develop_threads_are_named_by_kernel_id() {
        let ids = develop_thread_ids();
        if cfg!(target_os = "linux") {
            assert_eq!(ids.len(), rayon::current_num_threads(), "one per worker");
            assert!(ids.iter().all(|&t| t > 0));
        }
    }

    /// #83: a burst that cannot be merged (the sensor mode changed mid-burst) fails to develop;
    /// the fallback still gives a full photo from one frame, and its record says why.
    #[test]
    fn develop_fallback_keeps_one_frame_and_says_why() {
        let spec = |width| BurstSpec {
            width,
            height: 64,
            frames: 2,
            cfa: Cfa::Rggb,
            max_shift: 2.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 3,
            moving_square: false,
        };
        let (mut frames, _) = synth::burst(&Waves::new(2), &spec(96));
        frames.extend(synth::burst(&Waves::new(2), &spec(128)).0);
        let copied = CopiedFrames { frames };
        let err = copied
            .develop(0, ready(None), None, 1.0, None, None, None, None, None)
            .err();
        let Some(FfiError::Develop { msg }) = err else {
            panic!("mismatched frames must not develop together")
        };
        let r = copied
            .develop_fallback(msg.clone(), 0, None, 1.0, None, None, None, None)
            .unwrap();
        assert_eq!(&r.jpeg[..2], &[0xFF, 0xD8]);
        let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
        assert_eq!(rec["generative"], false);
        assert_eq!(
            (
                rec["frames_captured"].as_u64(),
                rec["frames_merged"].as_u64()
            ),
            (Some(4), Some(1))
        );
        let fallback = &rec["steps"][0];
        assert_eq!(fallback["name"], "merge_fallback");
        assert_eq!(fallback["params"]["reason"], msg);
        let steps = rec["steps"].as_array().unwrap();
        assert_eq!(steps.last().unwrap()["name"], "jpeg");
        assert!(steps.iter().all(|s| s["name"] != "merge"));
    }

    #[test]
    fn develops_to_a_jpeg_and_a_non_generative_record() {
        let spec = BurstSpec {
            width: 96,
            height: 64,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 2.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 3,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(2), &spec);
        let r = develop_frames(&frames, &AuxInputs::default(), 90, 1.0, None, None).unwrap();
        assert_eq!(&r.jpeg[..2], &[0xFF, 0xD8]);
        assert_eq!((r.width, r.height), (64, 96), "upright: portrait");
        let shown = decode_jpeg(r.jpeg.clone(), 96).unwrap();
        assert_eq!((shown.width, shown.height), (64, 96), "the tag turns it");
        let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
        assert_eq!(rec["generative"], false);
        assert_eq!(rec["frames_merged"], 3);
        assert_eq!(
            rec["steps"].as_array().unwrap().last().unwrap()["name"],
            "jpeg"
        );

        // The review's "before": one frame, no merge, fitted into 40 px by a whole factor.
        let copied = CopiedFrames { frames };

        // The models' preview is upright and small; their findings are listed in the record.
        let p = copied.preview(20, 90);
        assert_eq!(
            (p.width, p.height, p.rgb.len()),
            (10, 16, 10 * 16 * 3),
            "48x32 quads / 3 to fit 20 px, rotated"
        );
        let ml = MlInputs {
            skin_width: 2,
            skin_height: 2,
            skin: vec![0.0, 1.0, 0.5, 0.0],
            person: vec![],
            faces: vec![FaceRect {
                x0: 0.1,
                y0: 0.1,
                x1: 0.4,
                y1: 0.5,
                score: 0.9,
            }],
            models: vec![ModelInfo {
                name: "face".into(),
                version: "v1".into(),
                purpose: "faces".into(),
            }],
        };
        let rec: serde_json::Value = serde_json::from_str(
            &copied
                .develop(
                    90,
                    ready(Some(ml.clone())),
                    None,
                    1.0,
                    None,
                    None,
                    None,
                    None,
                    None,
                )
                .unwrap()
                .record_json,
        )
        .unwrap();
        assert_eq!(rec["ml_models"][0]["version"], "v1");
        assert!(rec["thermal"].is_null(), "no reading, none recorded");
        assert!(rec["burst_exposure"].is_null(), "no plan, none recorded");
        let names = |r: &serde_json::Value| -> Vec<String> {
            r["steps"]
                .as_array()
                .unwrap()
                .iter()
                .map(|s| s["name"].as_str().unwrap().to_string())
                .collect()
        };
        assert!(!names(&rec).contains(&"lens_correct".to_string()));
        // A calibrated lens adds the correction, with its profile in the record.
        let lens = Some(LensCorrection { k1: -0.1, k2: 0.0 });
        let straight: serde_json::Value = serde_json::from_str(
            &copied
                .develop(
                    90,
                    ready(Some(ml.clone())),
                    lens,
                    1.0,
                    None,
                    Some(ThermalReading {
                        headroom: Some(f32::NAN),
                        forecast_s: 5,
                        status: "light".into(),
                        hint_session: true,
                    }),
                    Some(plan_burst_exposure(ExposureScene {
                        ae_exposure_ns: 70_000_000,
                        ae_iso: 6000,
                        frame_time_ns: 70_000_000,
                        motion_deg_s: Some(1.0),
                        ois_on: true,
                        focal_px: 2770.0,
                        iso_min: 50,
                        exposure_max_ns: 16_000_000_000,
                        night: false,
                    })),
                    None,
                    None,
                )
                .unwrap()
                .record_json,
        )
        .unwrap();
        let step = straight["steps"]
            .as_array()
            .unwrap()
            .iter()
            .find(|s| s["name"] == "lens_correct")
            .unwrap();
        assert!((step["params"]["k1"].as_f64().unwrap() + 0.1).abs() < 1e-6);
        // The thermal reading is recorded as given; a NaN headroom is recorded as unknown.
        // The exposure plan is recorded as given (#97): a steady dim scene, after the press.
        let exposure = &straight["burst_exposure"];
        assert_eq!(exposure["source"], "after_press");
        assert!(exposure["exposure_ns"].as_u64().unwrap() > 70_000_000);
        assert_eq!(exposure["ae_iso"], 6000);
        let thermal = &straight["thermal"];
        assert!(thermal["headroom"].is_null());
        assert_eq!(
            (
                &thermal["status"],
                &thermal["forecast_s"],
                &thermal["hint_session"]
            ),
            (&"light".into(), &5.into(), &true.into())
        );
        assert_eq!(rec["generative"], false);
        let bad = MlInputs {
            skin: vec![0.0; 3],
            ..ml
        };
        assert!(
            copied
                .develop(
                    90,
                    ready(Some(bad)),
                    None,
                    1.0,
                    None,
                    None,
                    None,
                    None,
                    None
                )
                .is_err()
        );
        let b = copied.develop_single(1, 90, 1.0, 40, None).unwrap();
        assert_eq!((b.width, b.height), (21, 32), "96 px / 3, rotated");
        let rec: serde_json::Value = serde_json::from_str(&b.record_json).unwrap();
        assert_eq!(rec["frames_merged"], 1);
        assert!(copied.develop_single(3, 90, 1.0, 40, None).is_err());
        // Zoom: the JPEG is the centre crop at its own size, and the record says so.
        let full = copied
            .develop(90, ready(None), None, 1.0, None, None, None, None, None)
            .unwrap();
        let zoomed = copied
            .develop(90, ready(None), None, 2.0, None, None, None, None, None)
            .unwrap();
        assert_eq!(
            (zoomed.width * 2, zoomed.height * 2),
            (full.width, full.height)
        );
        let rec: serde_json::Value = serde_json::from_str(&zoomed.record_json).unwrap();
        let crop = rec["steps"]
            .as_array()
            .unwrap()
            .iter()
            .find(|s| s["name"] == "crop")
            .unwrap();
        assert_eq!(crop["params"]["zoom"], 2.0);
        assert_eq!(crop["params"]["upscaled"], false);
        let before = copied.develop_single(1, 90, 2.0, 400, None).unwrap();
        assert_eq!((before.width, before.height), (zoomed.width, zoomed.height));
        // #73: the chosen shape is cropped from the upright photo and recorded; the "before"
        // gets the same shape, so the review's comparison lines up.
        let square = Some(PhotoAspect { long: 1, short: 1 });
        let sq = copied
            .develop(90, ready(None), None, 1.0, square, None, None, None, None)
            .unwrap();
        assert_eq!((sq.width, sq.height), (64, 64));
        let rec: serde_json::Value = serde_json::from_str(&sq.record_json).unwrap();
        let crop = rec["steps"]
            .as_array()
            .unwrap()
            .iter()
            .find(|s| s["name"] == "aspect_crop")
            .unwrap();
        assert_eq!(crop["params"]["aspect"], "1:1");
        assert_eq!(crop["params"]["upscaled"], false);
        let b = copied.develop_single(1, 90, 1.0, 40, square).unwrap();
        assert_eq!((b.width, b.height), (32, 32), "64 × 64 halved to fit 40 px");
        let bad_shape = Some(PhotoAspect { long: 0, short: 9 });
        assert!(
            copied
                .develop(
                    90,
                    ready(None),
                    None,
                    1.0,
                    bad_shape,
                    None,
                    None,
                    None,
                    None
                )
                .is_err()
        );
    }

    /// A photo with highlights past the tone curve's shoulder is an Ultra HDR JPEG (#110): the
    /// SDR photo decodes as before, the gain map is a quarter of its stored size, and the record
    /// says how much it brightens. The "before" preview stays a plain JPEG.
    #[test]
    fn a_photo_with_highlights_carries_a_gain_map() {
        let spec = BurstSpec {
            width: 96,
            height: 64,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 2.0,
            exposure: 0.9,
            noise: [0.002, 0.0004],
            seed: 5,
            moving_square: false,
        };
        let (mut frames, _) = synth::burst(&Waves::new(2), &spec);
        // A small lamp at the sensor's white level: brighter than the tone curve can show.
        for f in &mut frames {
            for y in 20..26 {
                f.data.data[y * 96 + 40..][..6].fill(f.white as u16);
            }
        }
        let r = develop_frames(&frames, &AuxInputs::default(), 90, 1.0, None, None).unwrap();
        let gm = calotype_finish::ultra_hdr::gain_map_of(&r.jpeg).expect("an Ultra HDR JPEG");
        let grey = image::load_from_memory(gm).unwrap();
        assert_eq!(
            (grey.width(), grey.height()),
            (24, 16),
            "1/4, sensor orientation"
        );
        let shown = decode_jpeg(r.jpeg.clone(), 96).unwrap();
        assert_eq!(
            (shown.width, shown.height),
            (64, 96),
            "the SDR photo, upright"
        );
        let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
        let steps = rec["steps"].as_array().unwrap();
        let step = |n: &str| steps.iter().find(|s| s["name"] == n).unwrap()["params"].clone();
        let boost = step("hdr_gain_map")["max_boost"].as_f64().unwrap();
        assert!((1.07..=8.0).contains(&boost), "{boost}");
        assert_eq!(step("hdr_gain_map")["size_px"], serde_json::json!([24, 16]));
        // The encoder's bytes; the file's gain map also holds its XMP.
        let encoded = step("jpeg")["ultra_hdr"]["gain_map_bytes"]
            .as_u64()
            .unwrap() as usize;
        assert!(encoded > 0 && encoded < gm.len());
        assert_eq!(rec["generative"], false);

        let before =
            develop_frames(&frames, &AuxInputs::default(), 90, 1.0, Some(40), None).unwrap();
        assert_eq!(calotype_finish::ultra_hdr::gain_map_of(&before.jpeg), None);
    }

    /// A stand-in for the camera's encoder: a grey JPEG of the Y plane behind a camera-style
    /// EXIF segment, or a refusal, or bytes that are not a JPEG.
    struct FakeCamera {
        answer: &'static str,
        compare: bool,
        seen: std::sync::Mutex<Vec<(u32, u32, usize, usize)>>,
        compared: std::sync::Mutex<Option<(Vec<u8>, Vec<u8>)>>,
    }

    impl FakeCamera {
        fn new(answer: &'static str, compare: bool) -> Arc<Self> {
            Arc::new(Self {
                answer,
                compare,
                seen: Default::default(),
                compared: Default::default(),
            })
        }
    }

    impl JpegEncoder for FakeCamera {
        fn declines(&self, width: u32, _height: u32) -> Option<String> {
            (self.answer == "too small" || width < 8).then(|| "size".to_string())
        }

        fn encode(&self, image: YuvImage, quality: u8) -> JpegOutcome {
            assert_eq!(quality, JPEG_QUALITY);
            self.seen.lock().unwrap().push((
                image.width,
                image.height,
                image.u.len(),
                image.v.len(),
            ));
            match self.answer {
                "decline" => JpegOutcome::Declined {
                    reason: "camera closed".into(),
                },
                "garbage" => JpegOutcome::Encoded {
                    jpeg: vec![1, 2, 3],
                    encoder: "fake".into(),
                },
                _ => {
                    let grey =
                        image::GrayImage::from_raw(image.width, image.height, image.y).unwrap();
                    let mut bits = Vec::new();
                    grey.write_to(
                        &mut std::io::Cursor::new(&mut bits),
                        image::ImageFormat::Jpeg,
                    )
                    .unwrap();
                    let mut jpeg = vec![0xFF, 0xD8, 0xFF, 0xE1, 0x00, 0x08];
                    jpeg.extend_from_slice(b"CAMERA");
                    jpeg.extend_from_slice(&bits[2..]);
                    JpegOutcome::Encoded {
                        jpeg,
                        encoder: "fake camera".into(),
                    }
                }
            }
        }

        fn compare(&self) -> bool {
            self.compare
        }

        fn compared(&self, hardware: Vec<u8>, software: Vec<u8>, _software_ms: f64) {
            *self.compared.lock().unwrap() = Some((hardware, software));
        }
    }

    /// The lamp-lit burst of [`a_photo_with_highlights_carries_a_gain_map`].
    fn lamp_burst() -> Vec<RawFrame> {
        let spec = BurstSpec {
            width: 96,
            height: 64,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 2.0,
            exposure: 0.9,
            noise: [0.002, 0.0004],
            seed: 5,
            moving_square: false,
        };
        let (mut frames, _) = synth::burst(&Waves::new(2), &spec);
        for f in &mut frames {
            for y in 20..26 {
                f.data.data[y * 96 + 40..][..6].fill(f.white as u16);
            }
        }
        frames
    }

    fn develop_with(frames: &[RawFrame], camera: Arc<FakeCamera>) -> DevelopResult {
        develop_frames_late(
            Burst::together(frames),
            || None,
            || Ok(AuxInputs::default()),
            90,
            1.0,
            None,
            None,
            Measured::default(),
            Some(camera),
            None,
        )
        .unwrap()
    }

    fn person_ml(person: Vec<f32>) -> MlInputs {
        MlInputs {
            skin_width: 2,
            skin_height: 2,
            skin: vec![0.0; 4],
            person,
            faces: vec![],
            models: vec![],
        }
    }

    #[test]
    fn person_mask_reaches_aux() {
        let aux = aux_from(person_ml(vec![1.0, 0.0, 1.0, 0.0])).unwrap();
        let person = aux.person.unwrap();
        assert_eq!((person.width, person.height), (2, 2));
        assert_eq!(person.data, vec![1.0, 0.0, 1.0, 0.0]);
        assert!(aux_from(person_ml(vec![])).unwrap().person.is_none());
    }

    #[test]
    fn person_mask_wrong_length_is_an_error() {
        assert!(aux_from(person_ml(vec![1.0; 3])).is_err());
    }

    fn develop_portrait(f_number: Option<f32>) -> Result<DevelopResult, FfiError> {
        let frames = lamp_burst();
        develop_frames_late(
            Burst::together(&frames),
            || None,
            || aux_from(person_ml(vec![1.0, 0.0, 1.0, 0.0])),
            90,
            1.0,
            None,
            None,
            Measured::default(),
            None,
            f_number,
        )
    }

    #[test]
    fn develop_with_portrait_records_the_step() {
        let has_portrait = |r: &DevelopResult| {
            let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
            rec["steps"]
                .as_array()
                .unwrap()
                .iter()
                .any(|s| s["name"] == "portrait")
        };
        assert!(has_portrait(&develop_portrait(Some(2.8)).unwrap()));
        assert!(!has_portrait(&develop_portrait(None).unwrap()));
    }

    #[test]
    fn portrait_f_number_must_be_finite() {
        for bad in [f32::NAN, f32::INFINITY, f32::NEG_INFINITY] {
            assert!(develop_portrait(Some(bad)).is_err(), "{bad}");
        }
        // Finite values outside the look's range are the core's to clamp.
        assert!(develop_portrait(Some(0.5)).is_ok());
        assert!(develop_portrait(Some(64.0)).is_ok());
    }

    fn jpeg_step(r: &DevelopResult) -> serde_json::Value {
        let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
        rec["steps"]
            .as_array()
            .unwrap()
            .iter()
            .find(|s| s["name"] == "jpeg")
            .unwrap()["params"]
            .clone()
    }

    /// The camera's JPEG (#112) goes into the same container as the software one: its own EXIF
    /// dropped, the orientation tag and the Ultra HDR gain map added; the record names it.
    #[test]
    fn the_camera_encoder_makes_the_same_ultra_hdr_container() {
        let frames = lamp_burst();
        let camera = FakeCamera::new("encode", true);
        let r = develop_with(&frames, camera.clone());
        assert_eq!(
            *camera.seen.lock().unwrap(),
            vec![(96, 64, 48 * 32, 48 * 32)],
            "sensor orientation, chroma halved"
        );
        assert!(!r.jpeg.windows(6).any(|w| w == b"CAMERA"));
        assert!(calotype_finish::ultra_hdr::gain_map_of(&r.jpeg).is_some());
        let shown = decode_jpeg(r.jpeg.clone(), 96).unwrap();
        assert_eq!((shown.width, shown.height), (64, 96), "upright by its tag");
        let step = jpeg_step(&r);
        assert_eq!(step["encoder"], "fake camera");
        assert!(step["hardware"]["yuv_ms"].as_f64().is_some());
        assert!(step["hardware"]["encoder_ms"].as_f64().is_some());
        assert!(step["hardware"].get("declined").is_none());
        let (hardware, software) = camera.compared.lock().unwrap().clone().unwrap();
        assert_eq!(hardware[..2], [0xFF, 0xD8]);
        assert!(image::load_from_memory(&software).is_ok());
    }

    /// A refusal or a broken answer falls back to the software encoder; the record says why.
    #[test]
    fn a_declining_or_broken_camera_encoder_falls_back_to_software() {
        let frames = lamp_burst();
        for (answer, reason) in [
            ("decline", "camera closed"),
            ("garbage", "the encoder's output is not a JPEG"),
            ("too small", "size"),
        ] {
            let camera = FakeCamera::new(answer, true);
            let r = develop_with(&frames, camera.clone());
            let step = jpeg_step(&r);
            assert_ne!(step["encoder"], "fake camera");
            assert_eq!(step["hardware"]["declined"], reason);
            assert!(calotype_finish::ultra_hdr::gain_map_of(&r.jpeg).is_some());
            assert!(
                camera.compared.lock().unwrap().is_none(),
                "nothing to compare"
            );
        }
        // Without an encoder the record has no hardware entry.
        let r = develop_frames(&frames, &AuxInputs::default(), 90, 1.0, None, None).unwrap();
        assert!(jpeg_step(&r).get("hardware").is_none());
    }

    #[test]
    fn box_downscale_averages_blocks() {
        let img = Plane::from_vec(
            3,
            2,
            vec![
                [0, 10, 20],
                [4, 10, 20],
                [9, 9, 9],
                [8, 10, 20],
                [12, 10, 20],
                [9, 9, 9],
            ],
        );
        let d = box_downscale(&img, 2);
        assert_eq!((d.width, d.height), (1, 1));
        assert_eq!(d.data[0], [6, 10, 20]);
    }

    #[test]
    fn kept_bursts_load_back_bit_exact_and_smaller() {
        let spec = BurstSpec {
            width: 64,
            height: 48,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 1.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 5,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(4), &spec);
        let dir = std::env::temp_dir().join(format!("calotype-ffi-kept-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.to_string_lossy().into_owned();
        let bytes = CopiedFrames {
            frames: frames.clone(),
        }
        .keep_burst(path.clone())
        .unwrap();
        let raw: usize = frames
            .iter()
            .map(|f| calotype_dng::write_dng_bytes(f).len())
            .sum();
        assert!((bytes as usize) < raw, "{bytes} vs {raw}");
        let back = load_kept_burst(path, "Test · back camera".into()).unwrap();
        assert_eq!(back.count(), 3);
        for (a, b) in back.frames.iter().zip(&frames) {
            assert_eq!(
                (&a.data, a.cfa, a.exposure_ns),
                (&b.data, b.cfa, b.exposure_ns)
            );
            assert_eq!(a.device, "Test · back camera");
        }
        assert!(
            load_kept_burst(
                dir.join("missing").to_string_lossy().into_owned(),
                String::new()
            )
            .is_err()
        );
        // Shared as a plain DNG: the size promised beforehand, the bytes of the kept frame.
        let first = dir.join("00.dng.zst").to_string_lossy().into_owned();
        let dng = dir.join("shared.dng");
        let size = kept_frame_size(first.clone()).unwrap();
        assert_eq!(
            unpack_kept_frame(first, dng.to_string_lossy().into_owned()).unwrap(),
            size
        );
        assert_eq!(
            std::fs::read(&dng).unwrap(),
            calotype_dng::write_dng_bytes(&frames[0])
        );
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
