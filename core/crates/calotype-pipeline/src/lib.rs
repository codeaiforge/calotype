// SPDX-License-Identifier: Apache-2.0
//! Pipeline orchestration. Every stage appends one [`Step`] to the [`ProcessingRecord`];
//! the app shows only what the record says (ADR-0008, ADR-0010).

use std::time::Instant;

mod aspect;
pub use aspect::Aspect;
mod pixels;
pub use pixels::{PixelFormat, Pixels};

pub mod burst_exposure;

use std::sync::OnceLock;

use calotype_align::{AlignParams, Aligner};
use calotype_finish::local;
use calotype_finish::skin;
use calotype_gpu::{Backend, CpuBackend, GpuReport};
use calotype_image::{Cfa, Plane, RawFrame};
use calotype_merge::{MergeParams, SharpnessRef};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};

/// What this pipeline version does differently from the previous release, for the re-develop
/// screen ("What changes"). Plain words; update it with every release that changes the look.
pub const WHAT_CHANGED: &str = "Shadows opened and bright windows and skies held · faces lifted out of shadow · more local contrast without halos · livelier colour that leaves skin alone";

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

/// How warm the phone was when the burst was developed (#109), read by the app just before.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Thermal {
    /// `PowerManager.getThermalHeadroom`: 1.0 = severe throttling; `None` when the phone does not
    /// say (NaN).
    pub headroom: Option<f32>,
    /// How many seconds ahead [`Self::headroom`] forecasts.
    pub forecast_s: u8,
    /// `PowerManager.getCurrentThermalStatus`: "none", "light", "moderate", "severe", …
    pub status: String,
    /// Whether a performance hint session covered the develop threads (ADR-0028).
    pub hint_session: bool,
}

/// What was done to a photo. Single source of truth for the UI's record sheet and C2PA.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ProcessingRecord {
    pub pipeline_version: String,
    pub frames_captured: u8,
    pub frames_merged: u8,
    pub exposure_ns: u64,
    pub iso: u32,
    /// Where the lens was focused for the reference frame: 0 = infinity, 1 = its closest focus;
    /// `None` when unknown. Tells a photo out of focus from one softened in processing.
    #[serde(default)]
    pub focus_position: Option<f32>,
    /// How many of the merged frames had optical stabilisation on; `None` when unknown (#99).
    #[serde(default)]
    pub ois_frames: Option<u8>,
    /// Exposure compensation the camera applied to the reference frame, in EV (0 = none): the
    /// photographer's, plus `face_metering_ev` when set; `None` when unknown.
    #[serde(default)]
    pub exposure_compensation_ev: Option<f32>,
    /// Where the camera was asked to meter: the photographer's tap or, with `face_metering_ev`,
    /// the detected face; (x, y) shares of the frame from its top-left in sensor orientation;
    /// `None` = whole-frame metering.
    #[serde(default)]
    pub metering_point: Option<[f32; 2]>,
    /// With no tap, the camera metered the face it detected itself (`metering_point` is then the
    /// face), biased by this many EV, which `exposure_compensation_ev` includes (#126, ADR-0051);
    /// `None` = it did not.
    #[serde(default)]
    pub face_metering_ev: Option<f32>,
    /// The phone's thermal state at develop; `None` when unknown (desktop, older records).
    #[serde(default)]
    pub thermal: Option<Thermal>,
    /// The exposure chosen for the burst, the rule and the hand's motion (#97); `None` when
    /// unknown (desktop, re-develop, older records).
    #[serde(default)]
    pub burst_exposure: Option<burst_exposure::BurstExposure>,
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
        self.push_step(name, t.elapsed().as_secs_f64() * 1e3, params);
        out
    }

    /// Appends a step timed by the caller (steps that overlap, ADR-0042).
    fn push_step(&mut self, name: &str, duration_ms: f64, params: Value) {
        let params = match params {
            Value::Object(m) => m,
            Value::Null => Map::new(),
            v => Map::from_iter([("value".to_string(), v)]),
        };
        self.steps.push(Step {
            name: name.into(),
            params,
            duration_ms,
        });
    }
}

/// Inputs computed outside the core (on-device ML, models/README.md). Empty on desktop.
///
/// Masks and boxes describe the upright [`preview`] the models saw: they cover the whole frame,
/// whatever its aspect ratio, and are turned back to the sensor's orientation where used.
#[derive(Clone, Debug, Default)]
pub struct AuxInputs {
    /// Camera-space illuminant from a WB model; overrides the DNG `AsShotNeutral`.
    pub illuminant: Option<[f32; 3]>,
    /// Probability that each pixel is skin (face or body), 0..=1.
    pub skin: Option<Plane<f32>>,
    /// Probability that each pixel is part of a person (1 − background), upright, like `skin`.
    pub person: Option<Plane<f32>>,
    pub faces: Vec<FaceBox>,
    pub models: Vec<ModelUse>,
    /// The camera's distortion from the in-app calibration (#36); None leaves the photo as the
    /// lens drew it.
    pub lens: Option<calotype_finish::lens::LensProfile>,
    /// The face and each frame's eyes, for the reference frame (#129); [`develop_late`] takes it
    /// on its own, earlier than the rest.
    pub frame_faces: Option<FrameFaces>,
}

/// The main face of a burst and, per frame, how closed its eyes are (0 open … 1 closed; None
/// where the eye models did not see the face): the reference frame prefers open eyes and the
/// sharpest face (#129).
#[derive(Clone, Debug, PartialEq)]
pub struct FrameFaces {
    /// In the upright photo, like [`AuxInputs::faces`].
    pub face: FaceBox,
    pub eyes_closed: Vec<Option<f32>>,
}

/// A detected face: a box in 0..=1 coordinates of the upright frame, and the detector's score.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct FaceBox {
    pub x0: f32,
    pub y0: f32,
    pub x1: f32,
    pub y1: f32,
    pub score: f32,
}

/// The models' outputs as finishing uses them: planes the size of the skin mask, turned from the
/// upright preview back to the sensor's orientation, blurred so they fade over many pixels.
struct Guides {
    /// Skin probability, as measured (for the exposure decision).
    skin: Plane<f32>,
    /// Where the skin boost applies (see [`local::skin_weight`]).
    weight: Plane<f32>,
    /// Face boxes the skin mask agrees with; the skin lift needs at least one.
    confirmed: usize,
    rejected: usize,
}

/// A face box counts only where the segmenter agrees there is skin: the detector also fires on
/// animals and printed patterns.
const FACE_MIN_SKIN: f32 = 0.3;
/// Mask blur radius in mask pixels: about 1/50 of the frame.
const GUIDE_BLUR: usize = 5;

/// The mask cells (x, y) inside face box `f` on a `w` × `h` mask.
fn face_cells(f: &FaceBox, w: usize, h: usize) -> impl Iterator<Item = (usize, usize)> {
    let span = |a: f32, b: f32, n: usize| {
        let lo = (a.clamp(0.0, 1.0) * n as f32) as usize;
        lo..((b.clamp(0.0, 1.0) * n as f32).ceil() as usize).clamp(lo, n)
    };
    let (xs, ys) = (span(f.x0, f.x1, w), span(f.y0, f.y1, h));
    ys.flat_map(move |y| xs.clone().map(move |x| (x, y)))
}

/// The face boxes the skin mask agrees with (mean skin at least [`FACE_MIN_SKIN`]).
fn confirmed_faces<'a>(
    skin: &'a Plane<f32>,
    faces: &'a [FaceBox],
) -> impl Iterator<Item = &'a FaceBox> {
    faces.iter().filter(|f| {
        let (sum, n) = face_cells(f, skin.width, skin.height)
            .fold((0.0, 0), |(s, n), (x, y)| (s + skin.get(x, y), n + 1));
        n > 0 && sum / n as f32 >= FACE_MIN_SKIN
    })
}

impl Guides {
    fn new(skin: &Plane<f32>, faces: &[FaceBox], rotation_degrees: u16) -> Self {
        let confirmed = confirmed_faces(skin, faces).count();
        // Upright → sensor: the inverse of the develop's final rotation.
        let back = (360 - rotation_degrees % 360) % 360;
        Self {
            skin: skin.rotated(back),
            weight: local::blur(&local::skin_weight(skin), GUIDE_BLUR).rotated(back),
            confirmed,
            rejected: faces.len() - confirmed,
        }
    }
}

/// A small, upright sRGB view of a RAW frame for the on-device models: 2×2 quads averaged into
/// RGB (lens shading corrected), box-downscaled to at most `max_side`, then the same white balance, colour matrix, tone
/// curve and encoding as a developed photo, so the models see what the photo will look like.
pub fn preview(frame: &RawFrame, max_side: usize, rotation_degrees: u16) -> Plane<[u8; 3]> {
    let (qw, qh) = (frame.data.width / 2, frame.data.height / 2);
    preview_window(frame, [0, 0, qw, qh], max_side, rotation_degrees)
}

/// [`preview`] of the quads x0..x1, y0..y1 (2×2 Bayer sites each) of `frame`.
fn preview_window(
    frame: &RawFrame,
    [qx0, qy0, qx1, qy1]: [usize; 4],
    max_side: usize,
    rotation_degrees: u16,
) -> Plane<[u8; 3]> {
    use calotype_image::Channel;
    let p = &frame.data;
    let (qw, qh) = (qx1 - qx0, qy1 - qy0);
    let k = qw.max(qh).div_ceil(max_side.max(1)).max(1);
    let (w, h) = ((qw / k).max(1), (qh / k).max(1));
    let scale: [f32; 4] = std::array::from_fn(|s| 1.0 / (frame.white - frame.black[s]).max(1.0));
    let mut rgb = Plane::new(w, h, [0.0f32; 3]);
    for (i, out) in rgb.data.iter_mut().enumerate() {
        let (ox, oy) = ((qx0 + (i % w) * k) * 2, (qy0 + (i / w) * k) * 2);
        let (mut sum, mut n) = ([0.0f32; 3], [0.0f32; 3]);
        for y in oy..oy + 2 * k {
            for x in ox..ox + 2 * k {
                let site = Cfa::site(x, y);
                let mut v = (p.get(x, y) as f32 - frame.black[site]) * scale[site];
                if let Some(map) = &frame.shading {
                    v *= map.gain(frame.cfa, x, y, p.width, p.height);
                }
                let c = match frame.cfa.channel(x, y) {
                    Channel::R => 0,
                    Channel::G => 1,
                    Channel::B => 2,
                };
                sum[c] += v;
                n[c] += 1.0;
            }
        }
        *out = std::array::from_fn(|c| sum[c] / n[c].max(1.0));
    }
    let colour = calotype_finish::Colour::new(frame.as_shot_neutral, &frame.color_matrix);
    let gain = calotype_finish::tone_gain(&rgb, &colour, exposure(frame)).gain;
    let encoded = calotype_finish::finish_srgb16(&rgb, &colour, gain);
    encoded
        .map(|px| px.map(|v| (v >> 8) as u8))
        .rotated(rotation_degrees)
}

/// Predicted noise (8-bit sRGB levels, standard deviation) in the shadows of the finished photo
/// for one frame, from the frame's half-size luma and its noise model (variance = S·x + O):
/// the 25th-percentile level is carried through the global gain and the local tone-mapping lift
/// (the same rules as `tone_gain` and `ltm::gain_map`) and the sRGB curve (#96).
pub fn shadow_noise(luma: &Plane<f32>, frame: &RawFrame, noise: [f32; 2]) -> f32 {
    let mut s: Vec<f32> = luma.data.iter().step_by(7).copied().collect();
    if s.is_empty() {
        return 0.0;
    }
    let n = s.len();
    let p99 = *s
        .select_nth_unstable_by((n * 99 / 100).min(n - 1), f32::total_cmp)
        .1;
    let p25 = *s.select_nth_unstable_by(n / 4, f32::total_cmp).1;
    let (target, _) = calotype_finish::exposure_target(p99, exposure(frame));
    let gain = (target / p99.max(1e-6)).clamp(1.0, 16.0);
    let lift = (calotype_finish::ltm::SHADOW_TARGET / (p25 * gain).max(1e-6))
        .clamp(1.0, calotype_finish::ltm::MAX_RATIO);
    let x = p25.max(1e-6);
    let y = (x * gain * lift).clamp(1e-4, 1.0);
    let sigma = (noise[0] * x + noise[1]).max(0.0).sqrt() * gain * lift;
    // d sRGB / d linear at y (the power segment).
    let slope = 1.055 / 2.4 * y.powf(1.0 / 2.4 - 1.0);
    255.0 * slope * sigma
}

/// Predicted shadow noise (8-bit levels) that a merge may leave: 1.2 (#96). Measured on real
/// bursts, the prediction is never lower than the noise actually left, so this rule never merges
/// fewer frames than a scene needs; docs/tests/frame-count.md.
pub const SHADOW_NOISE_TARGET: f32 = 1.2;
/// Never fewer than this: a few frames also protect against one blurred or ghosted frame.
pub const MIN_FRAMES: usize = 3;
pub const MAX_FRAMES: usize = 12;

/// How many frames to merge for a predicted one-frame shadow noise: noise falls as 1/√n.
pub fn frames_needed(one_frame: f32) -> usize {
    let n = (one_frame / SHADOW_NOISE_TARGET).powi(2).ceil();
    (n as usize).clamp(MIN_FRAMES, MAX_FRAMES)
}

/// A frame is dropped as clearly blurred when the gyroscope predicts more than this much motion
/// blur, in full-resolution pixels (#100). Measured on the Redmi (docs/tests/gyro-blur.md): handheld
/// at 70 ms, frames predicted above 10 px had a median sharpness of 0.70 or less of the burst's best,
/// and above 13 px 0.58; below 6 px 0.84-0.86.
pub const BLUR_DROP_PX: f32 = 12.0;
/// ... and more than this many times the least blurred frame's, so a burst that shook evenly
/// throughout (or whose OIS removed most of the shake the gyroscope sees) keeps its frames. Not the
/// median: a selfie whose hand shook through half the burst kept 18-24 px frames beside a 5.8 px
/// reference and came out smeared (#122).
pub const BLUR_DROP_RATIO: f32 = 2.0;
/// Frames whose predicted blur is within this factor (plus [`BLUR_TIE_PX`]) of the least blurred
/// one are all reference candidates; gradient energy picks among them. The gyroscope cannot
/// tell 0.3 px from 0.5 px apart, nor say what OIS removed.
pub const BLUR_TIE_RATIO: f32 = 1.25;
pub const BLUR_TIE_PX: f32 = 0.5;
/// A frame whose exposure × ISO is more than this factor from the burst's median was not taken with
/// the burst's settings and is left out (#102: a 10 ms ISO 100 frame among 113 ms ISO 3220 ones).
pub const STRAY_LIGHT_RATIO: f32 = 2.0;

/// The reference and the frames left out as clearly blurred, from each frame's gradient energy
/// (`scores`) and gyro-predicted blur (`blur`, `None` = not known for that frame).
///
/// - Dropped: predicted blur above both [`BLUR_DROP_PX`] and [`BLUR_DROP_RATIO`] × the least of
///   the known ones; never so many that fewer than [`MIN_FRAMES`] stay (the least blurred of the
///   dropped come back). Frames without a prediction are never dropped.
/// - Reference: among the kept frames with a prediction, those within [`BLUR_TIE_RATIO`] ×
///   least + [`BLUR_TIE_PX`] of the least blurred; among them (or among every kept frame when
///   none has a prediction) the highest gradient energy.
///
/// - Stray: a frame whose `light` (exposure s × ISO) is more than [`STRAY_LIGHT_RATIO`] from the
///   burst's median is always dropped, and counts for neither the limit nor the minimum.
///
/// Returns (reference, dropped indices in ascending order).
pub fn select_reference(
    scores: &[f32],
    blur: &[Option<f32>],
    light: &[Option<f32>],
    eyes_closed: &[Option<f32>],
) -> (usize, Vec<usize>) {
    assert_eq!(scores.len(), blur.len(), "one blur value per frame");
    assert_eq!(scores.len(), light.len(), "one light value per frame");
    let n = scores.len();
    let stray = stray_frames(light);
    let mut dropped: Vec<usize> = Vec::new();
    let steady = |i: &usize| !stray.contains(i);
    if let Some(least) = (0..n)
        .filter(steady)
        .filter_map(|i| blur[i])
        .min_by(f32::total_cmp)
    {
        let limit = BLUR_DROP_PX.max(BLUR_DROP_RATIO * least);
        dropped = (0..n)
            .filter(steady)
            .filter(|&i| blur[i].is_some_and(|b| b > limit))
            .collect();
        // Most blurred first: the least blurred of them are given back first.
        dropped.sort_by(|&a, &b| blur[b].unwrap().total_cmp(&blur[a].unwrap()));
        let left = n - stray.len();
        dropped.truncate(left.saturating_sub(MIN_FRAMES.min(left)));
    }
    dropped.extend(&stray);
    dropped.sort_unstable();
    let kept: Vec<usize> = (0..n).filter(|i| !dropped.contains(i)).collect();
    let least = kept.iter().filter_map(|&i| blur[i]).min_by(f32::total_cmp);
    let candidates: Vec<usize> = match least {
        Some(m) => kept
            .iter()
            .copied()
            .filter(|&i| blur[i].is_some_and(|b| b <= m * BLUR_TIE_RATIO + BLUR_TIE_PX))
            .collect(),
        None => kept.clone(),
    };
    // Open eyes first (#129): among the candidates, else among the kept frames, else as before.
    // Open means under the limit and near the most open kept frame, so a half blink loses.
    let closed = |i: usize| eyes_closed.get(i).copied().flatten();
    let most_open = kept
        .iter()
        .filter_map(|&i| closed(i))
        .min_by(f32::total_cmp);
    let limit = most_open.map_or(EYES_OPEN_MAX, |m| EYES_OPEN_MAX.min(m + EYES_OPEN_TIE));
    let open = |i: &usize| closed(*i).is_some_and(|c| c <= limit);
    let open_candidates: Vec<usize> = candidates.iter().copied().filter(open).collect();
    let open_kept: Vec<usize> = kept.iter().copied().filter(open).collect();
    let pool = if !open_candidates.is_empty() {
        open_candidates
    } else if !open_kept.is_empty() {
        open_kept
    } else {
        candidates
    };
    let r = pool
        .into_iter()
        .max_by(|&a, &b| scores[a].total_cmp(&scores[b]))
        .expect("at least one frame is kept");
    (r, dropped)
}

/// The face's eyes count as open at or below this eyes-closed score (the blendshapes' blink
/// scores, the larger eye's; #129).
pub const EYES_OPEN_MAX: f32 = 0.5;

/// ...and within this of the most open kept frame: on the phone a half blink scored 0.49 next
/// to 0.12 for the open frames, and looked shut in the photo (#129).
pub const EYES_OPEN_TIE: f32 = 0.15;

/// The part of `p` inside box `b` (x0, y0, x1, y1 as shares), at least 3 × 3 pixels.
fn region_of(p: &Plane<f32>, b: [f32; 4]) -> Plane<f32> {
    let q = |v: f32, n: usize| ((v.clamp(0.0, 1.0) * n as f32) as usize).min(n.saturating_sub(3));
    let (x0, y0) = (q(b[0], p.width), q(b[1], p.height));
    let w = ((b[2] - b[0]).max(0.0) * p.width as f32) as usize;
    let h = ((b[3] - b[1]).max(0.0) * p.height as f32) as usize;
    p.cropped(x0, y0, w.clamp(3, p.width - x0), h.clamp(3, p.height - y0))
}

/// A box (x0, y0, x1, y1, shares of the upright photo) in the sensor's orientation, before the
/// develop's final clockwise turn by `rotation_degrees`.
pub fn upright_to_sensor(b: [f32; 4], rotation_degrees: u16) -> [f32; 4] {
    let [x0, y0, x1, y1] = b;
    match rotation_degrees % 360 {
        90 => [y0, 1.0 - x1, y1, 1.0 - x0],
        180 => [1.0 - x1, 1.0 - y1, 1.0 - x0, 1.0 - y0],
        270 => [1.0 - y1, x0, 1.0 - y0, x1],
        _ => b,
    }
}

/// How many frames the eye models score: about 80–110 ms each on the Redmi, so all 11 made the
/// face pass vary between 1.3 and 2.1 s. The reference comes from the least blurred frames anyway.
pub const EYE_FRAMES: usize = 6;

/// [`preview`] of one region of each frame (x0, y0, x1, y1 as shares of the upright photo), in
/// parallel: the face crops the eye models score per frame (#129). Only the region's pixels are
/// read. With the gyroscope's blur, only the [`EYE_FRAMES`] least blurred frames are cropped
/// (frames without a blur value last); the others are `None`.
pub fn face_previews(
    frames: &[RawFrame],
    region: [f32; 4],
    max_side: usize,
    rotation_degrees: u16,
) -> Vec<Option<Plane<[u8; 3]>>> {
    use rayon::prelude::*;
    let s = upright_to_sensor(region, rotation_degrees);
    let mut order: Vec<usize> = (0..frames.len()).collect();
    let gyro = frames.iter().any(|f| f.predicted_blur_px.is_some());
    if gyro {
        let blur = |i: usize| frames[i].predicted_blur_px.unwrap_or(f32::INFINITY);
        order.sort_by(|&a, &b| blur(a).total_cmp(&blur(b)));
        order.truncate(EYE_FRAMES);
    }
    frames
        .par_iter()
        .enumerate()
        .map(|(i, f)| {
            if !order.contains(&i) {
                return None;
            }
            let (qw, qh) = (f.data.width / 2, f.data.height / 2);
            let q = |v: f32, n: usize| ((v.clamp(0.0, 1.0) * n as f32).round() as usize).min(n);
            let (x0, y0) = (q(s[0], qw), q(s[1], qh));
            let (x1, y1) = (
                q(s[2], qw).max(x0 + 1).min(qw),
                q(s[3], qh).max(y0 + 1).min(qh),
            );
            Some(preview_window(
                f,
                [x0.min(qw - 1), y0.min(qh - 1), x1, y1],
                max_side,
                rotation_degrees,
            ))
        })
        .collect()
}

/// Frames whose light (exposure × ISO) is more than [`STRAY_LIGHT_RATIO`] from the burst's median:
/// not taken with the burst's settings (#102). Frames without one are never stray.
fn stray_frames(light: &[Option<f32>]) -> Vec<usize> {
    let mut known: Vec<f32> = light
        .iter()
        .flatten()
        .copied()
        .filter(|&l| l > 0.0)
        .collect();
    if known.is_empty() {
        return Vec::new();
    }
    known.sort_by(f32::total_cmp);
    let median = known[known.len() / 2];
    (0..light.len())
        .filter(|&i| {
            light[i].is_some_and(|l| l > 0.0 && (l / median).max(median / l) > STRAY_LIGHT_RATIO)
        })
        .collect()
}

/// How many of `frames` had optical stabilisation on; `None` if no frame says.
fn ois_frames<'a>(frames: impl IntoIterator<Item = &'a RawFrame>) -> Option<u8> {
    let modes: Vec<_> = frames.into_iter().filter_map(|f| f.ois_on).collect();
    (!modes.is_empty()).then(|| modes.iter().filter(|&&on| on).count().min(u8::MAX as usize) as u8)
}

/// Exposure (s) × ISO of a frame, when it has them: what [`select_reference`] compares.
fn light(frame: &RawFrame) -> Option<f32> {
    exposure(frame).map(|(s, iso)| s * iso as f32)
}

/// (seconds, ISO) of a frame, when it has them.
fn exposure(frame: &RawFrame) -> Option<(f32, u32)> {
    (frame.exposure_ns > 0).then_some((frame.exposure_ns as f32 * 1e-9, frame.iso))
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
    /// Viewfinder zoom on this camera: the photo is the centre 1/`crop_zoom` of the frame, kept
    /// at its own pixel count (never upscaled, ADR-0008). 1 or less (the default 0 too) keeps the
    /// whole frame; clamped to [`MAX_CROP_ZOOM`].
    pub crop_zoom: f32,
    /// The photo's shape, a centred crop along the long side as the last step; None keeps the
    /// sensor's.
    pub aspect: Option<Aspect>,
    /// Leave the pixels in the sensor's orientation and let the file's EXIF Orientation tag turn
    /// the photo upright ([`Developed::orientation_degrees`]), instead of moving every pixel (#93).
    pub exif_orientation: bool,
    /// Measure the HDR gain map for an Ultra HDR JPEG ([`Developed::gain_map`], #110).
    pub hdr_gain_map: bool,
    /// The layout of [`Developed::image`]: 8-bit for a JPEG is written by the last finishing
    /// pass itself (#93).
    pub output: PixelFormat,
    /// The portrait look: the background blurred as a wide-open lens would, the person untouched
    /// (needs [`AuxInputs::person`]). None leaves the photo as it is.
    pub portrait: Option<PortraitLook>,
}

/// The portrait look the photographer chose.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct PortraitLook {
    /// The aperture the blur imitates, e.g. 2.8.
    pub f_number: f32,
}

/// The most the viewfinder zooms: a 12 MP frame cropped 5× keeps 0.48 MP.
pub const MAX_CROP_ZOOM: f32 = 5.0;

/// The centre window, `(x, y, width, height)` in pixels, that a `zoom`× crop of a
/// `width` × `height` image keeps; `None` when `zoom` keeps the whole image.
pub fn crop_rect(width: usize, height: usize, zoom: f32) -> Option<(usize, usize, usize, usize)> {
    if zoom.is_nan() || zoom <= 1.0 {
        return None;
    }
    let zoom = zoom.min(MAX_CROP_ZOOM);
    let side = |n: usize| ((n as f32 / zoom).round() as usize).clamp(1, n);
    let (w, h) = (side(width), side(height));
    ((w, h) != (width, height)).then_some(((width - w) / 2, (height - h) / 2, w, h))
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
    /// sRGB-encoded, in [`Settings::output`].
    pub image: Pixels,
    /// Clockwise rotation still to apply to `image` to show it upright: the EXIF Orientation the
    /// file must carry. 0 unless [`Settings::exif_orientation`] is set.
    pub orientation_degrees: u16,
    /// The HDR gain map over `image` (same orientation and framing), when
    /// [`Settings::hdr_gain_map`] is set and the photo has highlights the tone curve rolled off.
    pub gain_map: Option<calotype_finish::hdr::GainMap>,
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
    develop_late(burst, || aux.frame_faces.clone(), || aux.clone(), settings)
}

/// When the burst could not be developed together (#83, ADR-0037), for `reason` (the class of the
/// develop's error): the sharpest single frame, chosen by the reference rule
/// ([`select_reference`]: least gyro-predicted blur, then gradient energy), developed on its own.
/// Frames of another size or CFA layout count too, so a burst whose sensor mode changed still
/// gives a photo. The record's first step, "merge_fallback", says so and why; it keeps the
/// burst's frame count, with one frame merged.
pub fn develop_sharpest(
    burst: &[RawFrame],
    aux: &AuxInputs,
    settings: &Settings,
    reason: &str,
) -> Result<Developed, DevelopError> {
    let started = Instant::now();
    let first = burst.first().ok_or(DevelopError::EmptyBurst)?;
    let floor = first
        .noise
        .unwrap_or_else(|| calotype_merge::estimate_noise(&first.normalized()));
    let scores: Vec<f32> = burst
        .iter()
        .map(|f| calotype_align::sharpness(&f.luma_half(), floor))
        .collect();
    let blur: Vec<Option<f32>> = burst.iter().map(|f| f.predicted_blur_px).collect();
    let light: Vec<Option<f32>> = burst.iter().map(light).collect();
    let (r, _) = select_reference(&scores, &blur, &light, &[]);
    let chosen_ms = started.elapsed().as_secs_f64() * 1e3;
    let mut dev = develop(std::slice::from_ref(&burst[r]), aux, settings)?;
    let best = scores.iter().copied().fold(f32::MIN_POSITIVE, f32::max);
    let round = |v: f32| (f64::from(v) * 1000.0).round() / 1000.0;
    dev.record.frames_captured = burst.len().min(u8::MAX as usize) as u8;
    let params = json!({
        "merged": false,
        "reason": reason,
        "reference_index": r,
        // Relative to the sharpest frame, as in "reference_selection".
        "sharpness": scores.iter().map(|&v| round(v / best)).collect::<Vec<_>>(),
        "predicted_blur_px": blur.iter().map(|b| b.map(round)).collect::<Vec<_>>(),
        "rule": "the burst could not be developed together: the sharpest frame (least gyro-predicted blur, then gradient energy) developed alone",
    });
    let Value::Object(params) = params else {
        unreachable!("json! of an object")
    };
    dev.record.steps.insert(
        0,
        Step {
            name: "merge_fallback".into(),
            params,
            duration_ms: chosen_ms,
        },
    );
    Ok(dev)
}

/// [`develop`], asking for the models' findings only after merge, when they are first needed:
/// the app runs the models while the frames are aligned and merged (#93).
pub fn develop_late(
    burst: &[RawFrame],
    faces: impl FnOnce() -> Option<FrameFaces>,
    aux: impl FnOnce() -> AuxInputs,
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
        focus_position: first.focus_position,
        ois_frames: ois_frames([first]),
        exposure_compensation_ev: first.exposure_compensation_ev,
        metering_point: first.metering_point,
        face_metering_ev: first.face_metering_ev,
        thermal: None,
        burst_exposure: None,
        steps: Vec::new(),
        ml_models: Vec::new(),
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

    // The GPU is selected and self-tested on first use (once per process): timed, so a first
    // shot's develop shows it instead of hiding it between steps (#93).
    let selected_now = AUTO.get().is_none();
    let be = rec.step("backend", || {
        let be = backend(settings.backend);
        let name = be.as_ref().map_or("unavailable".into(), |b| b.name());
        (be, json!({ "backend": name, "selected_now": selected_now }))
    })?;
    let (mut mosaic, reference) = match normalized {
        Ok(single) => (single, first),
        Err(lumas) => {
            let (r, used, noise) = rec.step("reference_selection", || {
                // One noise model for the whole burst's floor: its frames share the sensor's
                // settings. Files without a noise profile estimate it from the first frame.
                let floor = first
                    .noise
                    .unwrap_or_else(|| calotype_merge::estimate_noise(&first.normalized()));
                // With a face, its region's sharpness and its eyes decide (#129); the face pass
                // runs ahead of the other models, so this waits for it alone.
                let faces = faces().filter(|f| f.eyes_closed.len() == lumas.len());
                let region = faces
                    .as_ref()
                    .map(|f| upright_to_sensor([f.face.x0, f.face.y0, f.face.x1, f.face.y1], settings.rotation_degrees));
                let scores: Vec<f32> = lumas
                    .iter()
                    .map(|l| match region {
                        Some(b) => calotype_align::sharpness(&region_of(l, b), floor),
                        None => calotype_align::sharpness(l, floor),
                    })
                    .collect();
                let eyes: Vec<Option<f32>> =
                    faces.as_ref().map(|f| f.eyes_closed.clone()).unwrap_or_default();
                let blur: Vec<Option<f32>> = burst.iter().map(|f| f.predicted_blur_px).collect();
                let light: Vec<Option<f32>> = burst.iter().map(light).collect();
                let (r, dropped) = select_reference(&scores, &blur, &light, &eyes);
                let noise = burst[r]
                    .noise
                    .unwrap_or_else(|| calotype_merge::estimate_noise(&burst[r].normalized()));
                let predicted = shadow_noise(&lumas[r], &burst[r], noise);
                // A run of n kept frames around the reference: close in time, so little moves.
                let kept: Vec<usize> = (0..burst.len()).filter(|i| !dropped.contains(i)).collect();
                let n = frames_needed(predicted).min(kept.len());
                let at = kept.iter().position(|&i| i == r).expect("reference is kept");
                let start = at.saturating_sub(n / 2).min(kept.len() - n);
                let used = kept[start..start + n].to_vec();
                let gyro = blur.iter().any(Option::is_some);
                let round = |v: f32| (f64::from(v) * 1000.0).round() / 1000.0;
                let best = scores.iter().copied().fold(f32::MIN_POSITIVE, f32::max);
                (
                    (r, used.clone(), noise),
                    json!({
                        "method": if gyro {
                            "least gyro-predicted blur, then gradient energy above the noise floor"
                        } else {
                            "gradient energy above the noise floor"
                        },
                        "reference_index": r,
                        // Relative to the sharpest frame, so bursts compare (the CalotypeBlur log).
                        "sharpness": scores.iter().map(|&v| round(v / best)).collect::<Vec<_>>(),
                        "eyes_closed": eyes,
                        "eyes_open_max": EYES_OPEN_MAX,
                        "eyes_open_tie": EYES_OPEN_TIE,
                        "eyes_scored": format!("the {EYE_FRAMES} least blurred frames by the gyroscope, all without it; null = not scored"),
                        "sharpness_region": if region.is_some() { "face" } else { "frame" },
                        "sharpness_rule": "gradient energy of the half-size luma relative to the sharpest frame; gradients below 4.6 × the noise model's energy left out",
                        "predicted_blur_px": blur.iter().map(|b| b.map(round)).collect::<Vec<_>>(),
                        "dropped_frames": dropped,
                        "stray_rule": format!("exposure × ISO more than {STRAY_LIGHT_RATIO}× from the burst's median: left out"),
                        "blur_drop_rule": format!("predicted blur above {BLUR_DROP_PX} px and above {BLUR_DROP_RATIO} × the least blurred frame's (measured on the Redmi, docs/tests/gyro-blur.md)"),
                        "predicted_shadow_noise_one_frame": predicted,
                        "frames_used": n,
                        "merged_frames": used,
                        "rule": "fewest frames (3 to 12) whose predicted shadow noise is at most 1.2 levels (8-bit), from the reference frame's noise model, levels and gains",
                    }),
                )
            });
            // Only the chosen frames are aligned and merged.
            let frames: Vec<&RawFrame> = used.iter().map(|&i| &burst[i]).collect();
            let burst = frames.as_slice();
            let lumas: Vec<_> = lumas
                .into_iter()
                .enumerate()
                .filter(|(i, _)| used.contains(i))
                .map(|(_, l)| l)
                .collect();
            let r = used
                .iter()
                .position(|&i| i == r)
                .expect("reference is used");
            let params = AlignParams::default();
            let mparams = MergeParams::with_noise(noise);
            let merge_json = |m: &calotype_merge::MergedRaw,
                              sharp: &[Vec<f32>],
                              overlapped: bool| {
                json!({
                    "method": "robust spatial weights × per-tile sharpness relative to the reference",
                    "backend": be.name(),
                    "noise_model": noise,
                    "noise_source": if burst[r].noise.is_some() { "dng_noise_profile" } else { "estimated" },
                    "sharpness_power": mparams.sharpness_power,
                    "sharpness_weights": calotype_merge::mean_weights(sharp)
                        .iter()
                        .map(|&w| (f64::from(w) * 1000.0).round() / 1000.0)
                        .collect::<Vec<_>>(),
                    "effective_frames": m.effective_frames,
                    "overlapped_with_align": overlapped,
                })
            };
            let align_json = |backend: String, split: Map<String, Value>, overlapped: bool| {
                json!({
                    "levels": params.levels,
                    "tile_px": params.tile * 2,
                    "domain": "half-resolution luma",
                    "backend": backend,
                    "timings_ms": split,
                    "overlapped_with_merge": overlapped,
                })
            };
            // Each frame's offsets are kept: hot pixels (#76) are fixed where every frame's copy landed.
            let (merged, offsets) = if be.aligns_on_cpu(&params, lumas.len()) {
                // Align on the CPU, one frame at a time, while the GPU merges the frame before
                // (ADR-0042). `align` is the CPU time aligning; `merge` the rest of the wall time
                // (sharpness weights, the merge not hidden behind align, the read-back).
                let t = Instant::now();
                let aligner = Aligner::new(&lumas[r], &params);
                let zero = aligner.zero();
                let sharpness = SharpnessRef::new(&lumas[r], &zero, &mparams);
                // Each luma is freed once its frame is aligned and weighted.
                let mut lumas: Vec<Option<_>> = lumas.into_iter().map(Some).collect();
                lumas[r] = None;
                let mut sharp = vec![Vec::new(); burst.len()];
                let mut offs = vec![zero.clone(); burst.len()];
                let mut align_ms = 0.0;
                let m = be.merge_streamed(
                    burst,
                    r,
                    &mut |i| {
                        let (o, w) = if i == r {
                            (zero.clone(), vec![1.0; zero.offsets.len()])
                        } else {
                            let l = lumas[i].take().expect("each frame is asked for once");
                            let ta = Instant::now();
                            let o = aligner.align(&l);
                            align_ms += ta.elapsed().as_secs_f64() * 1e3;
                            let w = sharpness.weights(&l, &o);
                            (o, w)
                        };
                        sharp[i] = w.clone();
                        offs[i] = o.clone();
                        (o, w)
                    },
                    &mparams,
                );
                let total_ms = t.elapsed().as_secs_f64() * 1e3;
                rec.push_step(
                    "align",
                    align_ms,
                    align_json("cpu".into(), Map::new(), true),
                );
                rec.push_step("merge", total_ms - align_ms, merge_json(&m, &sharp, true));
                (m, offs)
            } else {
                // The GPU aligns (ADR-0033): the record says so, with the GPU's time split.
                let offsets: Vec<_> = rec.step("align", || {
                    let run = be.align(&lumas, r, &params);
                    let split: Map<String, Value> = run
                        .timings_ms
                        .iter()
                        .map(|&(k, v)| (k.to_string(), json!((v * 10.0).round() / 10.0)))
                        .collect();
                    (run.offsets, align_json(run.backend, split, false))
                });
                let m = rec.step("merge", || {
                    let sharp = calotype_merge::sharpness_weights(&lumas, r, &offsets, &mparams);
                    // Only alignment and the sharpness weights need the lumas; free them before
                    // merge allocates.
                    drop(lumas);
                    let m = be.merge(burst, r, &offsets, &sharp, &mparams);
                    let p = merge_json(&m, &sharp, false);
                    (m, p)
                });
                (m, offsets)
            };
            rec.frames_merged = burst.len().min(u8::MAX as usize) as u8;
            rec.exposure_ns = burst[r].exposure_ns;
            rec.iso = burst[r].iso;
            rec.focus_position = burst[r].focus_position;
            rec.ois_frames = ois_frames(burst.iter().copied());
            rec.exposure_compensation_ev = burst[r].exposure_compensation_ev;
            rec.metering_point = burst[r].metering_point;
            rec.face_metering_ev = burst[r].face_metering_ev;
            // Long frames (#76): sites hot in every frame are fixed in the merge.
            let mut merged = merged;
            rec.step("hot_pixels", || {
                use calotype_merge::hot_pixels::{
                    COLD_SIGMA, HOT_MIN_EXPOSURE_NS, HOT_SIGMA, find_hot_pixels, fix_cold_sites,
                    fix_hot_pixels, landing_sites,
                };
                let applied = burst[r].exposure_ns >= HOT_MIN_EXPOSURE_NS;
                let sites = if applied {
                    find_hot_pixels(burst, noise)
                } else {
                    Vec::new()
                };
                // Where each frame's copy landed too: a frame that moved puts it elsewhere.
                let (w, h) = (merged.data.width, merged.data.height);
                let fixed = landing_sites(&sites, &offsets, r, w, h);
                fix_hot_pixels(&mut merged.data, &fixed);
                // At any exposure: a dead site goes black once the shadows are lifted (#122).
                let cold = fix_cold_sites(&mut merged.data, noise, merged.effective_frames);
                (
                    (),
                    json!({
                        "applied": applied,
                        "count": sites.len(),
                        "sites_fixed": fixed.len(),
                        "sigma": HOT_SIGMA,
                        "min_exposure_ms": HOT_MIN_EXPOSURE_NS / 1_000_000,
                        "rule": "above 4 same-colour neighbours' median by 8 sigma in every frame, next sites not raised; fixed where each frame's copy landed",
                        "cold_sites_fixed": cold,
                        "cold_sigma": COLD_SIGMA,
                        "cold_rule": "merged site below 4 same-colour neighbours' median by 8 merge sigma, next sites not lowered by 3; set to that median",
                    }),
                )
            });
            (merged.data, burst[r])
        }
    };

    // RAW is never shading-corrected by the camera; its own map lifts the corners (#125).
    rec.step("lens_shading", || {
        let Some(map) = &reference.shading else {
            return ((), json!({ "applied": false }));
        };
        map.apply(&mut mosaic, reference.cfa);
        let (lo, hi) = map
            .gains
            .iter()
            .flatten()
            .fold((f32::MAX, f32::MIN), |(lo, hi), &g| (lo.min(g), hi.max(g)));
        let p = json!({
            "applied": true,
            "map": [map.width, map.height],
            "gain_range": [lo, hi],
            "source": "STATISTICS_LENS_SHADING_CORRECTION_MAP of the reference frame, bilinear per Bayer site",
        });
        ((), p)
    });
    // `move`: each finishing step consumes its input, so only two images are alive at once.
    let rgb = rec.step("demosaic", move || {
        (
            calotype_finish::demosaic(&mosaic, reference.cfa),
            json!({ "method": "malvar-he-cutler", "cfa": reference.cfa }),
        )
    });
    // The models run while the frames are aligned and merged; what is left of their run is
    // waited for here, and timed (#93).
    let (aux, guides, person) = rec.step("models", || {
        let aux = aux();
        // Masks in the sensor's orientation, for white balance, tone and sharpening.
        let guides = aux
            .skin
            .as_ref()
            .map(|skin| Guides::new(skin, &aux.faces, settings.rotation_degrees));
        // The person mask keeps its edges (no `GUIDE_BLUR`): the blur's seam follows them.
        let person = aux
            .person
            .as_ref()
            .map(|p| p.rotated((360 - settings.rotation_degrees % 360) % 360));
        let p = json!({
            "what": "waits for the on-device models (started at capture), then turns their masks to the sensor's orientation",
            "skin_mask": aux.skin.as_ref().map(|s| [s.width, s.height]),
            "person_mask": aux.person.as_ref().map(|s| [s.width, s.height]),
            "faces": aux.faces.len(),
        });
        ((aux, guides, person), p)
    });
    rec.ml_models = aux.models.clone();
    // WB + CCM, tone and encode run as one pass over the image in "encode"; the earlier steps
    // decide their parameters, so each keeps its record entry.
    let colour = rec.step("white_balance_ccm", || {
        let as_shot = reference.as_shot_neutral;
        // The camera's own estimate: a grey-world refinement pulled lamp-lit photos green (#122,
        // ADR-0045).
        let (neutral, source) = match aux.illuminant {
            Some(n) => (n, "ml"),
            None => (as_shot, "as_shot_neutral"),
        };
        let c = calotype_finish::Colour::new(neutral, &reference.color_matrix);
        // Skin as a constraint, never a target (#127, ADR-0050): only skin outside every skin
        // tone's hue moves the white balance, and only part way.
        let veto = guides
            .as_ref()
            .filter(|g| g.confirmed > 0)
            .and_then(|g| skin::skin_median(&rgb, &c, &g.skin))
            .map(skin::veto);
        let k = veto.as_ref().and_then(|v| v.gains);
        let c = match k {
            Some(k) => c.tinted(k),
            None => c,
        };
        (
            c,
            json!({
                "illuminant_source": source,
                "as_shot_neutral": as_shot,
                "gains": c.gains,
                "output": "linear sRGB D65",
                "skin_veto": {
                    "applied": k.is_some(),
                    "hue": veto.as_ref().map(|v| v.hue),
                    "chroma": veto.as_ref().map(|v| v.chroma),
                    "output_gains": k,
                    "hue_range": [skin::HUE_MIN, skin::HUE_MAX],
                    "share": skin::VETO_SHARE,
                    "rule": "with a face confirmed: skin median hue (CIELAB) outside the range moves the white balance this share of the way to its edge",
                },
            }),
        )
    });
    rec.step("highlights", || {
        (
            (),
            json!({
                "clipped_share": calotype_finish::clipped_share(&rgb),
                "method": "pixels near the sensor's white level blended towards neutral at their luminance, before tone",
                "clip_start": calotype_finish::CLIP_START,
                "clip_full": calotype_finish::CLIP_FULL,
            }),
        )
    });
    // The portrait layer needs only the demosaiced picture and the mask, not the tone steps: it
    // is worked out alongside them (#78), and its step keeps its own time (as align/merge do).
    let prepare_portrait = || {
        settings.portrait.zip(person.as_ref()).map(|(look, mask)| {
            let t = Instant::now();
            let p = calotype_finish::portrait::prepare(&rgb, &colour, mask, look.f_number);
            (p, t.elapsed().as_secs_f64() * 1e3)
        })
    };
    let ((gain, scene_brightness, boost, ltm), prepared) = std::thread::scope(|scope| {
        let portrait_job = scope.spawn(prepare_portrait);
        let tones = {
            let (gain, scene_brightness) = rec.step("tone_global", || {
            let t = calotype_finish::tone_gain(&rgb, &colour, exposure(reference));
            (
                (t.gain, t.scene_brightness),
                json!({
                    "exposure_gain": t.gain,
                    "p99_target": t.target,
                    "scene_brightness": t.scene_brightness,
                    "rule": "99th-percentile luminance to 0.95 in bright scenes, 0.55 in dim ones (log-interpolated by scene brightness); never darkens",
                    "curve": "linear + highlight shoulder above 0.7",
                }),
            )
        });
            let boost = guides.as_ref().map(|g| {
            rec.step("tone_skin", || {
                let mut e = local::skin_exposure(&rgb, &colour, gain, &g.skin);
                if g.confirmed == 0 && e.fallback.is_none() {
                    // Skin without a face (arms, wood tones the mask took for skin): leave it.
                    (e.boost, e.fallback) = (1.0, Some("no face confirmed"));
                }
                let p = json!({
                    "applied": e.fallback.is_none() && e.boost > 1.0,
                    "fallback": e.fallback,
                    "extra_gain": e.boost,
                    "skin_coverage": e.coverage,
                    "mask_confidence": e.confidence,
                    "faces_confirmed": g.confirmed,
                    "faces_rejected": g.rejected,
                    "rule": "with a face confirmed, lift skin below linear 0.12 towards it, at most 1 stop; never darken",
                });
                (e.boost, p)
            })
        });
            let ltm = rec.step("tone_local", || {
            let m = calotype_finish::ltm::gain_map(&rgb, &colour, gain);
            let p = json!({
                "applied": m.is_some(),
                "method": "exposure fusion (Mertens) of two synthetic exposures on the 1/8-size luma, as a log2 gain map, guided-filter upsampled against log-luma",
                "exposure_ratio": m.as_ref().map(|m| m.ratio),
                "pyramid_levels": m.as_ref().map(|m| m.levels),
                "max_ratio": calotype_finish::ltm::MAX_RATIO,
                "shadow_target": calotype_finish::ltm::SHADOW_TARGET,
                "weight_sigma": calotype_finish::ltm::SIGMA,
                "guided_radius_px": calotype_finish::ltm::RADIUS * calotype_finish::ltm::SCALE,
                "guided_eps": calotype_finish::ltm::EPS,
                "lift_fades_between": [calotype_finish::ltm::LIFT_START, calotype_finish::ltm::LIFT_END],
            });
            (m, p)
        });
            (gain, scene_brightness, boost, ltm)
        };
        let prepared = portrait_job.join().expect("portrait thread");
        (tones, prepared)
    });
    // The background blur, from the demosaiced picture and the person mask (#78).
    let portrait = settings.portrait.and_then(|look| {
        let segmenter = aux
            .models
            .iter()
            .find(|m| m.purpose.starts_with("segmentation"))
            .map_or_else(
                || "person mask from the app".to_string(),
                |m| format!("{} {}", m.name, m.version),
            );
        let rule = "background blurred with a disc of radius ∝ long edge / f-number, the person left out of the blur; the picture is the person where the mask is above subject_unchanged_above";
        let base = |applied: bool| {
            json!({
                "what": "background-only disc blur of the picture, blended by the refined person mask",
                "mask": segmenter,
                "f_look": (f64::from(look.f_number) * 10.0).round() / 10.0,
                "refine": "guided filter on luma",
                "edge": [calotype_finish::portrait::EDGE.0, calotype_finish::portrait::EDGE.1],
                "subject_unchanged_above": calotype_finish::portrait::SUBJECT_KEEP,
                "applied": applied,
                "rule": rule,
                "runs_alongside": ["tone_global", "tone_skin", "tone_local"],
            })
        };
        let with = |mut p: Value, extra: Value| {
            p.as_object_mut()
                .unwrap()
                .extend(extra.as_object().unwrap().clone());
            p
        };
        let (layer, ms, params) = match prepared {
            None => (
                None,
                0.0,
                with(base(false), json!({ "reason": "no person mask" })),
            ),
            Some((calotype_finish::portrait::Prepared::NoPerson { coverage }, ms)) => (
                None,
                ms,
                with(
                    base(false),
                    json!({ "reason": "no person found", "coverage": coverage }),
                ),
            ),
            Some((calotype_finish::portrait::Prepared::Applied(mut layer), ms)) => {
                layer.tone = ltm.as_ref().map(|m| m.background_log_gain(layer.radius_px));
                let p = with(
                    base(true),
                    json!({
                        "coverage": layer.coverage,
                        "radius_px": layer.radius_px,
                        "work_size_px": [layer.mask.width, layer.mask.height],
                        "tone_local_background": if layer.tone.is_some() { "the local tone map's gain from the sharp picture, blurred with the background" } else { "no local tone map" },
                    }),
                );
                (Some(layer), ms, p)
            }
        };
        rec.push_step("portrait", ms, params);
        layer
    });
    // No lift, no per-pixel mask sampling: encode stays the plain global pass.
    let local = guides
        .as_ref()
        .zip(boost.filter(|&b| b > 1.0))
        .map(|(g, b)| (&g.weight, b));
    let mut applies = vec!["white_balance_ccm", "highlights", "tone_global"];
    if local.is_some() {
        applies.push("tone_skin");
    }
    if ltm.is_some() {
        applies.push("tone_local");
    }
    if portrait.is_some() {
        applies.push("portrait");
    }
    // Three passes over the full image after demosaic (#93): encode, which also measures look's
    // 1/8 luma and the HDR gain map's ratios; look, in place; sharpen, in bands, writing the photo
    // in the output's format (8 bits for a JPEG) with no full-size blur buffer. Bit for bit the
    // same photo as separate passes; each stage keeps its own record entry.
    let hdr = settings.hdr_gain_map;
    let layer = portrait.as_ref();
    let (mut image, small_luma, ratio) = rec.step("encode", move || {
        let out = if hdr {
            calotype_finish::finish_srgb16_hdr(&rgb, &colour, gain, local, ltm.as_ref(), layer)
        } else {
            let (img, small) = calotype_finish::finish_srgb16_measured(
                &rgb,
                &colour,
                gain,
                local,
                ltm.as_ref(),
                layer,
            );
            (img, small, Plane::new(0, 0, 0.0))
        };
        (
            out,
            json!({
                "transfer": "sRGB",
                "bits": 16,
                "applies": applies,
                "also_measures": if hdr {
                    "look's 1/8-size luma and the HDR gain map's luminance ratios, in the same pass"
                } else {
                    "look's 1/8-size luma, in the same pass"
                },
            }),
        )
    });
    // The highlights the tone curve rolled off, for an Ultra HDR JPEG (#110, ADR-0034).
    let mut gain_map = hdr
        .then(|| {
            rec.step("hdr_gain_map", || {
                let m = calotype_finish::hdr::quantize(&ratio);
                let round = |v: f32| (f64::from(v) * 1000.0).round() / 1000.0;
                let p = json!({
                    "applied": m.is_some(),
                    "what": "log2 of the luminance before the tone curve over the luminance after it, per block; an HDR screen multiplies the SDR photo by up to this, others ignore it",
                    "scale": calotype_finish::hdr::SCALE,
                    "size_px": [ratio.width, ratio.height],
                    "max_boost": m.as_ref().map(|m| round(m.max_log2.exp2())),
                    "max_boost_cap": calotype_finish::hdr::MAX_BOOST,
                    "min_boost_to_apply": round(calotype_finish::hdr::MIN_LOG2.exp2()),
                    "offset": calotype_finish::hdr::OFFSET,
                    "gamma": 1.0,
                    "channels": 1,
                });
                (m, p)
            })
        })
        .flatten();
    drop(ratio);
    let protect = guides.as_ref().map(|g| &g.weight);
    let clarity = calotype_finish::look::clarity(scene_brightness);
    rec.step("look", || {
        if let Some(look) = calotype_finish::look::Look::new(
            small_luma,
            protect,
            image.width,
            image.height,
            clarity,
        )
        {
            look.apply(&mut image);
        }
        (
            (),
            json!({
                "local_contrast": {
                    "method": "self-guided filter base (fast guided filter), mid-tone weighted",
                    "amount": clarity,
                    "amount_bright": calotype_finish::look::CLARITY,
                    "amount_dim": calotype_finish::look::CLARITY_DIM,
                    "rule": "full in bright scenes, half in dim ones (log-interpolated by scene brightness, as the tone target)",
                    "radius_px": calotype_finish::look::CLARITY_SCALE * calotype_finish::look::CLARITY_RADIUS,
                    "eps": calotype_finish::look::CLARITY_EPS,
                },
                "vibrance": {
                    "amount": calotype_finish::look::VIBRANCE,
                    "skin_protected": protect.is_some(),
                },
            }),
        )
    });
    // Skin chroma towards the preferred one, hue and lightness kept (#127, ADR-0050).
    rec.step("skin_colour", || {
        let p = match guides.as_ref().filter(|g| g.confirmed > 0) {
            None => json!({"applied": false, "reason": "no face confirmed"}),
            Some(g) => match skin::lift(&mut image, &g.skin) {
                None => json!({"applied": false, "reason": "no sure skin"}),
                Some((c, f)) => json!({
                    "applied": true,
                    "median_chroma": c,
                    "factor": f,
                    "target_chroma": skin::LIFT_TARGET,
                    "max_factor": skin::LIFT_MAX,
                    "rule": "skin chroma × one factor (target / skin median CIELAB chroma, 1 to max), weighted by the mask, applied around the encoded luma; L* and hue kept",
                }),
            },
        };
        ((), p)
    });
    // Colour noise in dim scenes (#122, ADR-0045); luma, where the detail is, is untouched.
    let strength = 1.0 - calotype_finish::brightness_t(scene_brightness);
    rec.step("chroma_denoise", || {
        calotype_finish::chroma::denoise(&mut image, strength);
        (
            (),
            json!({
                "applied": strength > 0.0,
                "strength": strength,
                "method": "guided filter on B−Y and R−Y with the luma as guide, fitted at 1/4 size; luma kept",
                "scale": calotype_finish::chroma::SCALE,
                "radius_px": calotype_finish::chroma::SCALE * calotype_finish::chroma::RADIUS,
                "rule": "full in dim scenes, none in bright ones (log-interpolated by scene brightness, as the tone target)",
            }),
        )
    });
    // Lens correction resamples, so it takes the 16-bit pixels and converts after.
    let format = if aux.lens.is_some() {
        PixelFormat::Rgb16
    } else {
        settings.output
    };
    // The background keeps no more sharpening than the blur left it detail to sharpen.
    let strength: Vec<&Plane<f32>> = portrait.as_ref().map(|l| &l.mask).into_iter().collect();
    // On a confirmed face's skin, sharpening is gated by contrast (#128).
    let skin = guides.as_ref().filter(|g| g.confirmed > 0).map(|g| &g.skin);
    let (gated, blurred_background) = (skin.is_some(), portrait.is_some());
    let image = rec.step("sharpen", move || {
        let sharpened = match format {
            PixelFormat::Rgb16 => {
                Pixels::Rgb16(local::sharpen_into(&image, [0; 3], &strength, skin, |p| p))
            }
            PixelFormat::Rgb8 => Pixels::Rgb8(local::sharpen_into(
                &image,
                [0; 3],
                &strength,
                skin,
                pixels::to_rgb8,
            )),
            PixelFormat::Rgba8 => Pixels::Rgba8(local::sharpen_into(
                &image,
                [0; 4],
                &strength,
                skin,
                pixels::to_rgba8,
            )),
        };
        (
            sharpened,
            json!({
                "method": "unsharp mask on sRGB luma; on skin gated by contrast",
                "skin_gate": gated,
                "skin_texture_16bit": local::SKIN_TEXTURE,
                "skin_detail_16bit": local::SKIN_DETAIL,
                "amount": local::SHARPEN,
                "sigma_px": local::SHARPEN_SIGMA,
                "coring_16bit": local::SHARPEN_CORING,
                "skin_smoothing": false,
                "portrait_mask": blurred_background,
                "pass": "bands of rows, the blurred luma kept for the blur's height only",
                "output": format!("{format:?}"),
            }),
        )
    });

    // The gain map follows the photo through every geometric step below (its own pixels scaled:
    // decoders stretch it over the whole photo).
    let image = match (aux.lens, image) {
        (Some(profile), Pixels::Rgb16(image)) => rec.step("lens_correct", || {
            let (straight, zoom) = calotype_finish::lens::lens_correct(&image, &profile);
            if let Some(m) = gain_map.as_mut() {
                m.image = calotype_finish::lens::lens_correct(&m.image, &profile).0;
            }
            (
                Pixels::from_rgb16(straight, settings.output),
                json!({
                    "source": "in-app calibration",
                    "model": "radial, d = u (1 + k1 r² + k2 r⁴)",
                    "k1": profile.k1,
                    "k2": profile.k2,
                    "zoom": zoom,
                    "output": format!("{:?}", settings.output),
                }),
            )
        }),
        (_, image) => image,
    };

    let degrees = settings.rotation_degrees % 360;
    let (image, orientation_degrees) = if degrees == 0 {
        (image, 0)
    } else if settings.exif_orientation {
        rec.step("orient", move || {
            (
                (image, degrees),
                json!({
                    "rotation_degrees": degrees,
                    "lossless": true,
                    "method": "EXIF Orientation tag; the pixels stay in the sensor's orientation",
                }),
            )
        })
    } else {
        rec.step("orient", || {
            if let Some(m) = gain_map.as_mut() {
                m.image = m.image.rotated(degrees);
            }
            (
                (image.rotated(degrees), 0),
                json!({ "rotation_degrees": degrees, "lossless": true, "method": "pixels rotated" }),
            )
        })
    };

    // Last: the viewfinder's zoom is a centre crop of what it showed. Centred, so it is the same
    // crop whether the pixels were turned or carry the EXIF Orientation tag.
    let image = match crop_rect(image.width(), image.height(), settings.crop_zoom) {
        Some((x, y, w, h)) => rec.step("crop", || {
            let source = [image.width(), image.height()];
            if let Some(m) = gain_map.as_mut() {
                m.image = crop_scaled(&m.image, (x, y, w, h), (image.width(), image.height()));
            }
            (
                image.cropped(x, y, w, h),
                json!({
                    "zoom": settings.crop_zoom.min(MAX_CROP_ZOOM),
                    "rect": [x, y, w, h],
                    "source_px": source,
                    "output_px": [w, h],
                    "output_megapixels": (w * h) as f64 / 1e6,
                    "upscaled": false,
                    "rule": "viewfinder zoom on one camera: the centre of the developed photo, kept at its own pixel count; nothing is added",
                }),
            )
        }),
        None => image,
    };

    // Last, after any zoom crop: the shape the user chose. The window follows the image's long
    // side, so a portrait 9:16 is the same crop before or after a quarter turn.
    // A shape the photo already has (4:3 on a 4:3 sensor) is no crop: skipped, not copied (it
    // cost 130-150 ms on the Redmi for nothing).
    let image = match settings.aspect {
        Some(a)
            if a.window(image.width(), image.height()) != (0, 0, image.width(), image.height()) =>
        {
            rec.step("aspect_crop", || {
                if let Some(m) = gain_map.as_mut() {
                    let window = a.window(image.width(), image.height());
                    m.image = crop_scaled(&m.image, window, (image.width(), image.height()));
                }
                let params;
                let cropped = pixels::each!(&image, p => {
                    let (c, v) = aspect::aspect_crop(p, a);
                    params = v;
                    c
                });
                (cropped, params)
            })
        }
        _ => image,
    };

    debug_assert!(!rec.generative);
    Ok(Developed {
        image,
        orientation_degrees,
        gain_map,
        record: rec,
    })
}

/// `map` (covering a `full` = (width, height) image) cropped to the share of it that `rect`
/// (x, y, width, height, in the full image's pixels) keeps: at least one pixel.
fn crop_scaled<T: Copy>(
    map: &Plane<T>,
    rect: (usize, usize, usize, usize),
    full: (usize, usize),
) -> Plane<T> {
    let scale = |v: usize, n: usize, of: usize| (v * n + of / 2) / of.max(1);
    let (x, y) = (
        scale(rect.0, map.width, full.0).min(map.width - 1),
        scale(rect.1, map.height, full.1).min(map.height - 1),
    );
    let w = scale(rect.2, map.width, full.0).clamp(1, map.width - x);
    let h = scale(rect.3, map.height, full.1).clamp(1, map.height - y);
    map.cropped(x, y, w, h)
}

#[cfg(test)]
mod tests {
    /// The app classes this failure by its text (capture-photo lib/DevelopFallback.kt, #83):
    /// changing the wording must change both.
    #[test]
    fn mismatched_frames_text_is_what_the_app_matches() {
        assert!(
            DevelopError::MismatchedFrames
                .to_string()
                .contains("differ in size or CFA")
        );
    }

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
            focus_position: None,
            ois_on: None,
            exposure_compensation_ev: None,
            metering_point: None,
            face_metering_ev: None,
            predicted_blur_px: None,
            shading: None,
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

    /// #83: a burst that cannot be developed together (here: the sensor mode changed mid-burst)
    /// still gives a photo, from its sharpest frame, and the record says it was not merged.
    #[test]
    fn burst_that_cannot_be_combined_keeps_the_sharpest_frame() {
        let mut sharp = frame(0);
        sharp.data = Plane::from_vec(
            16,
            12,
            (0..16 * 12)
                .map(|k| if k % 16 < 8 { 200 } else { 900 })
                .collect(),
        );
        let mut other_mode = frame(500);
        other_mode.data = Plane::new(32, 24, 500);
        let burst = [frame(500), sharp, frame(510), other_mode];
        let err = develop(&burst, &AuxInputs::default(), &Settings::default()).err();
        assert!(matches!(err, Some(DevelopError::MismatchedFrames)));
        let reason = DevelopError::MismatchedFrames.to_string();
        let d =
            develop_sharpest(&burst, &AuxInputs::default(), &Settings::default(), &reason).unwrap();
        assert_eq!((d.record.frames_captured, d.record.frames_merged), (4, 1));
        assert!(!d.record.generative);
        let first = &d.record.steps[0];
        assert_eq!(first.name, "merge_fallback");
        assert_eq!(first.params["merged"], Value::Bool(false));
        assert_eq!(first.params["reason"], json!(reason));
        assert_eq!(
            first.params["reference_index"],
            json!(1),
            "the textured frame"
        );
        assert_eq!((d.image.width(), d.image.height()), (16, 12));
        assert!(d.record.steps.iter().all(|s| s.name != "merge"));
        assert!(develop_sharpest(&[], &AuxInputs::default(), &Settings::default(), "").is_err());
    }

    #[test]
    fn record_counts_the_frames_with_optical_stabilisation() {
        let mut frames = vec![frame(500), frame(510), frame(490)];
        frames[0].ois_on = Some(true);
        frames[1].ois_on = Some(true);
        frames[2].ois_on = Some(false);
        let d = develop(&frames, &AuxInputs::default(), &Settings::default()).unwrap();
        assert_eq!(d.record.ois_frames, Some(2));
        let unknown = develop(&[frame(500)], &AuxInputs::default(), &Settings::default()).unwrap();
        assert_eq!(unknown.record.ois_frames, None);
    }

    #[test]
    fn record_keeps_where_the_lens_was_focused() {
        let mut f = frame(500);
        f.focus_position = Some(0.8);
        let d = develop(&[f], &AuxInputs::default(), &Settings::default()).unwrap();
        assert_eq!(d.record.focus_position, Some(0.8));
        let old: ProcessingRecord = serde_json::from_str(
            r#"{"pipeline_version":"0.8.0","frames_captured":1,"frames_merged":1,"exposure_ns":0,"iso":100,"steps":[],"ml_models":[],"generative":false,"device":""}"#,
        )
        .unwrap();
        assert_eq!(old.focus_position, None, "records from before still load");
    }

    #[test]
    fn record_keeps_exposure_compensation_and_the_tapped_point() {
        let mut f = frame(500);
        f.exposure_compensation_ev = Some(0.7);
        f.metering_point = Some([0.25, 0.6]);
        let d = develop(&[f], &AuxInputs::default(), &Settings::default()).unwrap();
        assert_eq!(d.record.exposure_compensation_ev, Some(0.7));
        assert_eq!(d.record.metering_point, Some([0.25, 0.6]));
        assert_eq!(d.record.face_metering_ev, None, "a tap is not a face");
        let old: ProcessingRecord = serde_json::from_str(
            r#"{"pipeline_version":"0.9.0","frames_captured":1,"frames_merged":1,"exposure_ns":0,"iso":100,"steps":[],"ml_models":[],"generative":false,"device":""}"#,
        )
        .unwrap();
        assert_eq!(
            (old.exposure_compensation_ev, old.metering_point),
            (None, None),
            "records from before still load"
        );
    }

    #[test]
    fn record_says_when_the_camera_metered_a_detected_face() {
        let mut f = frame(500);
        f.exposure_compensation_ev = Some(-1.33);
        f.metering_point = Some([0.4, 0.5]);
        f.face_metering_ev = Some(-1.33);
        let d = develop(&[f], &AuxInputs::default(), &Settings::default()).unwrap();
        assert_eq!(d.record.face_metering_ev, Some(-1.33));
        assert_eq!(d.record.metering_point, Some([0.4, 0.5]));
    }

    #[test]
    fn frames_follow_predicted_noise_within_bounds() {
        assert_eq!(frames_needed(0.5), MIN_FRAMES, "clean light: the minimum");
        assert_eq!(frames_needed(2.09), 4, "sunny balcony (measured)");
        assert_eq!(frames_needed(4.2), MAX_FRAMES, "indoor ISO 600: all");
        assert_eq!(frames_needed(50.0), MAX_FRAMES);
    }

    #[test]
    fn record_lists_every_stage_in_order() {
        let d = develop(&[frame(500)], &AuxInputs::default(), &Settings::default()).unwrap();
        let names: Vec<_> = d.record.steps.iter().map(|s| s.name.as_str()).collect();
        assert_eq!(
            names,
            [
                "normalize",
                "backend",
                "lens_shading",
                "demosaic",
                "models",
                "white_balance_ccm",
                "highlights",
                "tone_global",
                "tone_local",
                "encode",
                "look",
                "skin_colour",
                "chroma_denoise",
                "sharpen"
            ]
        );
        assert_eq!(d.record.frames_captured, 1);
        assert_eq!(d.record.device, "Test Cam");
        assert_eq!((d.image.width(), d.image.height()), (16, 12));
    }

    /// #73: the chosen shape is the last step, on the upright photo, and only removes pixels.
    #[test]
    fn aspect_crop_is_the_last_step_on_the_upright_photo() {
        let settings = Settings {
            rotation_degrees: 90,
            aspect: Aspect::parse("16:9"),
            ..Settings::default()
        };
        let d = develop(&[frame(500)], &AuxInputs::default(), &settings).unwrap();
        let last = d.record.steps.last().unwrap();
        assert_eq!(last.name, "aspect_crop");
        assert_eq!(last.params["aspect"], "16:9");
        assert_eq!(last.params["from"], json!([12, 16]));
        // Upright 12 × 16 (3:4) to 9:16: 9 wide, the full 16 tall.
        assert_eq!((d.image.width(), d.image.height()), (9, 16));
        assert_eq!(last.params["to"], json!([9, 16]));
        assert_eq!(last.params["upscaled"], Value::Bool(false));
    }

    #[test]
    fn colour_noise_is_cleaned_only_in_dim_scenes() {
        let step = |exposure_ns: u64, iso: u32| {
            let f = |v: u16| RawFrame {
                exposure_ns,
                iso,
                ..frame(v)
            };
            let d = develop(
                &[f(500), f(510), f(490)],
                &AuxInputs::default(),
                &Settings::default(),
            )
            .unwrap();
            d.record
                .steps
                .into_iter()
                .find(|s| s.name == "chroma_denoise")
                .unwrap()
                .params
        };
        // A lamp-lit room: 1/15 s at ISO 3200.
        assert_eq!(step(66_000_000, 3200)["strength"], 1.0);
        // Daylight: 1/1000 s at ISO 50.
        assert_eq!(step(1_000_000, 50)["strength"], 0.0);
        assert_eq!(step(1_000_000, 50)["applied"], false);
    }

    #[test]
    fn white_balance_is_the_cameras_own() {
        // A grey raw under a warm lamp's as-shot neutral: a grey-world estimate would call the
        // scene neutral and pull the photo green, as it did on four lamp-lit bursts (#122).
        // 64 × 48: large enough for the estimate's sample (every 7th pixel, 64 at least).
        let lamp = |v: u16| RawFrame {
            data: Plane::new(64, 48, v),
            as_shot_neutral: [0.8, 1.0, 0.5],
            ..frame(v)
        };
        let d = develop(
            &[lamp(500), lamp(510), lamp(490)],
            &AuxInputs::default(),
            &Settings::default(),
        )
        .unwrap();
        let step = d
            .record
            .steps
            .iter()
            .find(|s| s.name == "white_balance_ccm")
            .unwrap();
        let expected =
            calotype_finish::Colour::new([0.8, 1.0, 0.5], &[1., 0., 0., 0., 1., 0., 0., 0., 1.])
                .gains;
        assert_eq!(step.params["illuminant_source"], "as_shot_neutral");
        assert_eq!(step.params["gains"], json!(expected));
    }

    /// #125: the models see the corners lifted too, as in the photo.
    #[test]
    fn preview_applies_the_lens_shading_map() {
        let f = RawFrame {
            data: Plane::new(64, 48, 300),
            shading: Some(calotype_image::ShadingMap {
                width: 2,
                height: 2,
                gains: vec![[1.0; 4], [2.0; 4], [1.0; 4], [2.0; 4]],
            }),
            ..frame(300)
        };
        let p = preview(&f, 32, 0);
        assert!(p.get(30, 12)[1] > p.get(1, 12)[1] + 20);
    }

    /// #125: the camera's lens shading map lifts what the lens darkened before demosaic.
    #[test]
    fn lens_shading_lifts_the_side_the_map_says_is_dark() {
        // Flat grey; the map says the right half of the frame lost half its light.
        let flat = |v: u16| RawFrame {
            data: Plane::new(64, 48, v),
            shading: Some(calotype_image::ShadingMap {
                width: 2,
                height: 2,
                gains: vec![[1.0; 4], [2.0; 4], [1.0; 4], [2.0; 4]],
            }),
            ..frame(v)
        };
        let d = develop(&[flat(300)], &AuxInputs::default(), &Settings::default()).unwrap();
        let step = d
            .record
            .steps
            .iter()
            .find(|s| s.name == "lens_shading")
            .unwrap();
        assert_eq!(step.params["applied"], true);
        assert_eq!(step.params["map"], json!([2, 2]));
        assert_eq!(step.params["gain_range"], json!([1.0, 2.0]));
        let Pixels::Rgb16(rgb) = &d.image else {
            panic!("16-bit output by default")
        };
        let at = |x: usize| rgb.get(x, 24)[1];
        assert!(at(60) > at(3) + 5000, "right {} vs left {}", at(60), at(3));

        let plain = develop(&[frame(300)], &AuxInputs::default(), &Settings::default()).unwrap();
        let step = plain
            .record
            .steps
            .iter()
            .find(|s| s.name == "lens_shading")
            .unwrap();
        assert_eq!(step.params["applied"], false);
    }

    #[test]
    fn hot_pixels_step_recorded_for_long_frames() {
        let long = |v: u16| {
            let mut f = frame(v);
            f.exposure_ns = 500_000_000;
            f.data.set(8, 6, 1000);
            f
        };
        let d = develop(
            &[long(500), long(510), long(490)],
            &AuxInputs::default(),
            &Settings::default(),
        )
        .unwrap();
        let step = d
            .record
            .steps
            .iter()
            .find(|s| s.name == "hot_pixels")
            .expect("hot_pixels");
        assert_eq!(step.params["applied"], true);
        assert_eq!(step.params["count"], 1);
        assert_eq!(step.params["sigma"], 8.0);
        assert!(step.params["sites_fixed"].as_u64() >= Some(1));
        let short = develop(
            &[frame(500), frame(510), frame(490)],
            &AuxInputs::default(),
            &Settings::default(),
        )
        .unwrap();
        let step = short
            .record
            .steps
            .iter()
            .find(|s| s.name == "hot_pixels")
            .expect("hot_pixels");
        assert_eq!(step.params["applied"], false);
    }

    /// #122: a dead site (at black in every frame) is lifted in the merge, at any exposure.
    #[test]
    fn a_dead_site_is_lifted_in_the_merge() {
        let dead = |v: u16| {
            let mut f = frame(v);
            f.data.set(8, 6, 64);
            f
        };
        let d = develop(
            &[dead(500), dead(510), dead(490)],
            &AuxInputs::default(),
            &Settings::default(),
        )
        .unwrap();
        let step = d
            .record
            .steps
            .iter()
            .find(|s| s.name == "hot_pixels")
            .expect("hot_pixels");
        assert_eq!(step.params["cold_sites_fixed"], 1);
        assert_eq!(step.params["cold_sigma"], 8.0);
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
                "backend",
                "reference_selection",
                "align",
                "merge",
                "hot_pixels",
                "lens_shading",
                "demosaic",
                "models",
                "white_balance_ccm",
                "highlights",
                "tone_global",
                "tone_local",
                "encode",
                "look",
                "skin_colour",
                "chroma_denoise",
                "sharpen"
            ]
        );
        assert_eq!(d.record.frames_merged, 3);
        // #101: one sharpness weight per merged frame, the reference's 1.
        let merge = &d
            .record
            .steps
            .iter()
            .find(|s| s.name == "merge")
            .expect("merge")
            .params;
        let weights = merge["sharpness_weights"].as_array().expect("weights");
        assert_eq!(weights.len(), 3);
        assert!(weights.iter().any(|w| w.as_f64() == Some(1.0)));
        // #111: the align step says which backend aligned, and the GPU's time split.
        let align = &d
            .record
            .steps
            .iter()
            .find(|s| s.name == "align")
            .expect("align")
            .params;
        let by = align["backend"].as_str().expect("backend");
        let report = gpu_report();
        let expected = if report.align_on_gpu {
            report.backend.as_str()
        } else {
            "cpu"
        };
        assert_eq!(by, expected);
        assert_eq!(
            align["timings_ms"].as_object().map(|m| m.is_empty()),
            Some(by == "cpu")
        );
    }

    /// #102: one burst on the Redmi had a 10 ms ISO 100 frame among 113 ms ISO 3220 ones. Its
    /// short exposure made it the least blurred, so it became the reference and the photo was one
    /// dark frame lifted 16×. A frame far from the burst's light (exposure × ISO) is not the burst's.
    #[test]
    fn a_frame_far_from_the_bursts_exposure_is_left_out() {
        let blur = [
            Some(18.0),
            Some(1.1),
            Some(16.0),
            Some(9.0),
            Some(10.7),
            Some(11.7),
        ];
        let burst = 0.113 * 3220.0;
        let light = [
            Some(burst),
            Some(0.010 * 100.0),
            Some(burst),
            Some(burst),
            Some(burst * 1.1),
            Some(burst),
        ];
        let (r, dropped) = select_reference(&[0.7, 0.0, 0.6, 0.9, 1.0, 0.6], &blur, &light, &[]);
        // Without frame 1 the least is 9 px: candidates up to 11.75 px (3, 4, 5); 4 scores highest.
        assert_eq!(r, 4);
        assert!(dropped.contains(&1), "stray frame dropped: {dropped:?}");
    }

    /// #129: a blink in the sharpest frame: the sharpest frame with open eyes is the reference.
    #[test]
    fn a_blink_in_the_sharpest_frame_picks_open_eyes() {
        let none = [None; 3];
        let eyes = [Some(0.1), Some(0.9), Some(0.2)];
        assert_eq!(select_reference(&[1.0, 3.0, 2.0], &none, &none, &eyes).0, 2);
        // Open eyes outside the steadiest frames still win over closed ones among them.
        let blur = [Some(1.0), Some(1.0), Some(4.0)];
        let shut = [Some(0.8), Some(0.9), Some(0.1)];
        assert_eq!(select_reference(&[3.0, 2.0, 1.0], &blur, &none, &shut).0, 2);
        // Half shut (as on the phone: 0.49 sharpest, 0.12 nearly as sharp): the most open win.
        let half = [Some(0.49), Some(0.12), Some(0.62)];
        assert_eq!(
            select_reference(&[1.0, 0.99, 0.9], &none, &none, &half).0,
            1
        );
        // Eyes closed in every frame, or not known: the sharpest, as before.
        let all = [Some(0.8); 3];
        assert_eq!(select_reference(&[1.0, 3.0, 2.0], &none, &none, &all).0, 1);
        assert_eq!(select_reference(&[1.0, 3.0, 2.0], &none, &none, &[]).0, 1);
    }

    /// #129: with a face, the reference is the frame with open eyes and the sharpest face, not
    /// the sharpest frame overall.
    #[test]
    fn the_reference_follows_the_face_and_its_eyes() {
        // 64 × 48; the face box is the left half. Checkers of `amp` inside or outside it.
        let textured = |amp_face: u16, amp_rest: u16| {
            let mut f = RawFrame {
                data: Plane::new(64, 48, 400),
                noise: Some([1e-6, 1e-8]),
                ..frame(400)
            };
            for y in 0..48 {
                for x in 0..64 {
                    let amp = if x < 32 { amp_face } else { amp_rest };
                    let on = (x / 4 + y / 4) % 2 == 0;
                    f.data.set(x, y, if on { 400 + amp } else { 400 });
                }
            }
            f
        };
        // Frame 0: sharp face, soft elsewhere. Frame 1: soft face, very sharp elsewhere.
        // Frame 2: the sharpest face, eyes closed.
        let burst = [textured(300, 0), textured(50, 500), textured(400, 0)];
        let face = FaceBox {
            x0: 0.0,
            y0: 0.0,
            x1: 0.5,
            y1: 1.0,
            score: 0.9,
        };
        let pick = |faces: Option<FrameFaces>| {
            let aux = AuxInputs {
                frame_faces: faces,
                ..Default::default()
            };
            let d = develop(&burst, &aux, &Settings::default()).unwrap();
            let step = d
                .record
                .steps
                .iter()
                .find(|s| s.name == "reference_selection")
                .unwrap();
            (
                step.params["reference_index"].clone(),
                step.params["eyes_closed"].clone(),
            )
        };
        let eyes = vec![Some(0.1), Some(0.1), Some(0.95)];
        let (r, closed) = pick(Some(FrameFaces {
            face,
            eyes_closed: eyes.clone(),
        }));
        assert_eq!(r, 0, "open eyes, then the sharpest face");
        assert_eq!(closed, json!(eyes));
        assert_eq!(pick(None).0, 1, "no face: the sharpest frame overall");
    }

    /// #129: a face box in the upright photo, back in the sensor's orientation (the inverse of
    /// `Plane::rotated`).
    #[test]
    fn an_upright_box_maps_back_to_the_sensor() {
        let b = [0.1, 0.2, 0.3, 0.6];
        assert_eq!(upright_to_sensor(b, 0), b);
        for rot in [90u16, 180, 270] {
            // A marked sensor cell lands in the box after the turn.
            let (w, h) = (20usize, 10usize);
            let s = upright_to_sensor(b, rot);
            let (x, y) = (
                ((s[0] + s[2]) / 2.0 * w as f32) as usize,
                ((s[1] + s[3]) / 2.0 * h as f32) as usize,
            );
            let mut p = Plane::new(w, h, 0u8);
            p.set(x, y, 1);
            let up = p.rotated(rot);
            let i = up.data.iter().position(|&v| v == 1).unwrap();
            let (u, v) = (
                (i % up.width) as f32 / up.width as f32,
                (i / up.width) as f32 / up.height as f32,
            );
            assert!(
                u >= b[0] && u <= b[2] && v >= b[1] && v <= b[3],
                "{rot}: {u}, {v}"
            );
        }
    }

    /// #129: a preview of one region of each frame: the whole frame gives the usual preview, a
    /// region only its part.
    #[test]
    fn face_previews_cover_their_region_of_each_frame() {
        let mut f = RawFrame {
            data: Plane::new(64, 48, 100),
            ..frame(100)
        };
        for y in 0..24 {
            for x in 32..64 {
                f.data.set(x, y, 900);
            }
        }
        let whole = face_previews(std::slice::from_ref(&f), [0.0, 0.0, 1.0, 1.0], 32, 0);
        assert_eq!(whole[0].as_ref(), Some(&preview(&f, 32, 0)));
        // The bright top-right quarter alone: one level all over, where the whole frame has two.
        let part = face_previews(&[f.clone(), f], [0.5, 0.0, 1.0, 0.5], 16, 0);
        assert_eq!(part.len(), 2);
        let uniform = |p: &Plane<[u8; 3]>| p.data.iter().all(|v| *v == p.data[0]);
        let (p1, w0) = (part[1].as_ref().unwrap(), whole[0].as_ref().unwrap());
        assert!(uniform(p1) && !uniform(w0));
        assert_eq!((p1.width, p1.height), (16, 12));
    }

    /// The face pass scores only the steadiest frames: the reference comes from them.
    #[test]
    fn only_the_steadiest_frames_get_a_face_crop() {
        let frames: Vec<RawFrame> = [5.0, 1.0, 9.0, 2.0, 8.0, 3.0, 7.0, 4.0, 6.0]
            .iter()
            .map(|&b| RawFrame {
                predicted_blur_px: Some(b),
                ..frame(100)
            })
            .collect();
        let crops = face_previews(&frames, [0.0, 0.0, 1.0, 1.0], 8, 0);
        let scored: Vec<usize> = (0..9).filter(|&i| crops[i].is_some()).collect();
        assert_eq!(
            scored,
            vec![0, 1, 3, 5, 7, 8],
            "the {EYE_FRAMES} least blurred"
        );
        // Without the gyroscope every frame might be the reference: all are cropped.
        let unknown = vec![frame(100); 9];
        assert!(
            face_previews(&unknown, [0.0, 0.0, 1.0, 1.0], 8, 0)
                .iter()
                .all(Option::is_some)
        );
    }

    #[test]
    fn without_gyro_the_sharpest_frame_is_the_reference() {
        assert_eq!(
            select_reference(&[1.0, 3.0, 2.0], &[None; 3], &[None; 12][..3], &[]),
            (1, vec![])
        );
    }

    /// #100: the least blurred frames are the candidates, gradient energy picks among them, and
    /// clearly blurred frames are dropped even when noise or a lucky texture scores them high.
    #[test]
    fn gyro_prefers_the_least_blurred_frame_and_drops_clearly_blurred_ones() {
        let scores = [1.0, 9.0, 2.0, 1.5, 8.0];
        let blur = [Some(1.0), Some(20.0), Some(1.2), Some(0.9), Some(30.0)];
        // Least 0.9 → candidates up to 0.9 × 1.25 + 0.5 = 1.625: frames 0, 2, 3; frame 2 scores
        // highest. Least 0.9 → limit max(12, 1.8) = 12 px: frames 1 and 4 go.
        assert_eq!(
            select_reference(&scores, &blur, &[None; 12][..blur.len()], &[]),
            (2, vec![1, 4])
        );
    }

    /// #122: a dim handheld selfie (80 ms, no OIS) whose hand shook through half the burst. The
    /// median sat at 12.5 px, so 2 × median kept frames at 18 and 24 px next to a 5.8 px
    /// reference and smeared the face; the limit follows the steadiest frame instead.
    #[test]
    fn frames_far_shakier_than_the_steadiest_are_dropped() {
        let blur = [
            8.254, 5.79, 31.716, 11.277, 18.27, 24.17, 10.39, 8.25, 12.538, 7.951, 13.471, 30.925,
        ]
        .map(Some);
        let (r, dropped) = select_reference(&[1.0; 12], &blur, &[None; 12][..blur.len()], &[]);
        assert_eq!(r, 1);
        assert_eq!(dropped, vec![2, 4, 5, 8, 10, 11]);
    }

    #[test]
    fn a_burst_that_shook_throughout_keeps_its_frames() {
        let blur = [Some(20.0), Some(30.0), Some(35.0), Some(38.0)];
        let (r, dropped) = select_reference(&[1.0; 4], &blur, &[None; 12][..blur.len()], &[]);
        assert_eq!((r, dropped), (0, vec![]));
    }

    #[test]
    fn never_fewer_than_the_minimum_frames_stay() {
        // Limit 12 px: frame 2 is clearly blurred, but dropping it would leave 2.
        let three = [Some(0.5), Some(1.0), Some(30.0)];
        assert_eq!(
            select_reference(&[2.0, 1.0, 1.0], &three, &[None; 12][..three.len()], &[]),
            (0, vec![])
        );
        // With a fourth frame it can go.
        let four = [Some(0.5), Some(1.0), Some(30.0), Some(0.8)];
        assert_eq!(
            select_reference(&[1.0; 4], &four, &[None; 12][..four.len()], &[]).1,
            vec![2]
        );
    }

    #[test]
    fn frames_without_a_prediction_are_kept_but_not_preferred() {
        let scores = [9.0, 1.0, 1.0, 2.0];
        let blur = [None, Some(1.0), Some(40.0), Some(1.1)];
        assert_eq!(
            select_reference(&scores, &blur, &[None; 12][..blur.len()], &[]),
            (3, vec![2])
        );
    }

    /// The record lists each frame's predicted blur and sharpness, the dropped frames, and which
    /// frames were merged; the dropped one is not among them.
    #[test]
    fn record_lists_predicted_blur_and_dropped_frames() {
        let mut burst: Vec<_> = (0..5).map(|i| frame(500 + i)).collect();
        for (f, b) in burst.iter_mut().zip([1.0, 1.0, 40.0, 1.0, 1.0]) {
            f.predicted_blur_px = Some(b);
        }
        let d = develop(&burst, &AuxInputs::default(), &Settings::default()).unwrap();
        let sel = &d
            .record
            .steps
            .iter()
            .find(|s| s.name == "reference_selection")
            .expect("selection")
            .params;
        assert_eq!(sel["dropped_frames"], json!([2]));
        assert_eq!(sel["predicted_blur_px"], json!([1.0, 1.0, 40.0, 1.0, 1.0]));
        assert_eq!(sel["sharpness"].as_array().map(Vec::len), Some(5));
        let merged: Vec<u64> = sel["merged_frames"]
            .as_array()
            .unwrap()
            .iter()
            .map(|v| v.as_u64().unwrap())
            .collect();
        assert!(!merged.contains(&2));
        assert_eq!(d.record.frames_merged as usize, merged.len());
        assert_eq!(d.record.frames_captured, 5);
    }

    /// ADR-0008: a zoomed photo is the centre of the frame at its own pixel count, recorded.
    #[test]
    fn zoom_crops_the_centre_without_upscaling_and_records_it() {
        let mut f = frame(80);
        // A bright centre pixel block marks the middle of the 16 × 12 frame.
        f.data = Plane::from_vec(
            16,
            12,
            (0..16 * 12)
                .map(|i| {
                    if (6..10).contains(&(i % 16)) && (4..8).contains(&(i / 16)) {
                        900
                    } else {
                        80
                    }
                })
                .collect(),
        );
        let settings = Settings {
            crop_zoom: 2.0,
            ..Settings::default()
        };
        let d = develop(&[f.clone()], &AuxInputs::default(), &settings).unwrap();
        assert_eq!(
            (d.image.width(), d.image.height()),
            (8, 6),
            "half each side, not upscaled"
        );
        let crop = d.record.steps.last().unwrap();
        assert_eq!(crop.name, "crop");
        assert_eq!(crop.params["rect"], json!([4, 3, 8, 6]));
        assert_eq!(crop.params["output_px"], json!([8, 6]));
        assert_eq!(crop.params["upscaled"], Value::Bool(false));
        assert!(!d.record.generative);
        // The crop is the whole photo's centre, pixel for pixel.
        let full = develop(&[f], &AuxInputs::default(), &Settings::default()).unwrap();
        assert!(full.record.steps.iter().all(|s| s.name != "crop"));
        assert_eq!(d.image, full.image.cropped(4, 3, 8, 6));
    }

    #[test]
    fn crop_rect_keeps_the_aspect_and_ignores_no_zoom() {
        assert_eq!(crop_rect(4000, 3000, 1.0), None);
        assert_eq!(crop_rect(4000, 3000, 0.0), None, "the default setting");
        assert_eq!(crop_rect(4000, 3000, f32::NAN), None);
        assert_eq!(crop_rect(4000, 3000, 2.0), Some((1000, 750, 2000, 1500)));
        assert_eq!(crop_rect(3000, 4000, 2.6), Some((923, 1231, 1154, 1538)));
        assert_eq!(
            crop_rect(4000, 3000, 50.0),
            Some((1600, 1200, 800, 600)),
            "clamped to 5×"
        );
    }

    /// The 8-bit outputs (#93) are the high byte of the 16-bit photo, through rotation, crops,
    /// the aspect window and lens correction alike.
    #[test]
    fn eight_bit_output_is_the_high_byte_of_the_16_bit_photo() {
        let mut f = frame(0);
        f.data = Plane::from_vec(
            16,
            12,
            (0..192).map(|i| 100 + (i * 37 % 191) as u16 * 4).collect(),
        );
        for lens in [
            None,
            Some(calotype_finish::lens::LensProfile { k1: 0.05, k2: 0.0 }),
        ] {
            let aux = AuxInputs {
                lens,
                ..AuxInputs::default()
            };
            let set = |output| Settings {
                rotation_degrees: 90,
                crop_zoom: 1.5,
                aspect: Aspect::parse("1:1"),
                output,
                ..Settings::default()
            };
            let wide = develop(&[f.clone()], &aux, &set(PixelFormat::Rgb16)).unwrap();
            let wide = wide.image.as_rgb16().unwrap();
            let rgb = develop(&[f.clone()], &aux, &set(PixelFormat::Rgb8)).unwrap();
            assert_eq!(rgb.image, Pixels::Rgb8(wide.map(pixels::to_rgb8)));
            let rgba = develop(&[f.clone()], &aux, &set(PixelFormat::Rgba8)).unwrap();
            assert_eq!(rgba.image, Pixels::Rgba8(wide.map(pixels::to_rgba8)));
            assert_eq!(rgba.image.to_rgb8_bytes(), rgb.image.to_rgb8_bytes());
        }
    }

    /// With the EXIF tag the pixels stay put and the record says so; turned by the tag's angle
    /// they are the very pixels the rotating develop gives.
    #[test]
    fn exif_orientation_leaves_the_pixels_and_turns_the_same_photo() {
        let mut f = frame(0);
        f.data = Plane::from_vec(16, 12, (0..192).map(|i| 100 + (i * 5) as u16).collect());
        for degrees in [90, 180, 270] {
            let set = |exif_orientation| Settings {
                rotation_degrees: degrees,
                exif_orientation,
                ..Settings::default()
            };
            let rotated = develop(&[f.clone()], &AuxInputs::default(), &set(false)).unwrap();
            let tagged = develop(&[f.clone()], &AuxInputs::default(), &set(true)).unwrap();
            assert_eq!(
                (rotated.orientation_degrees, tagged.orientation_degrees),
                (0, degrees)
            );
            assert_eq!((tagged.image.width(), tagged.image.height()), (16, 12));
            assert_eq!(tagged.image.rotated(degrees), rotated.image);
            let orient = tagged
                .record
                .steps
                .iter()
                .find(|s| s.name == "orient")
                .unwrap();
            assert!(
                orient.params["method"]
                    .as_str()
                    .unwrap()
                    .starts_with("EXIF")
            );
        }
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

    /// A busy 16 × 12 frame, so a blur has something to change.
    fn textured() -> RawFrame {
        let mut f = frame(0);
        f.data = Plane::from_vec(
            16,
            12,
            (0..192).map(|i| 100 + (i * 37 % 191) as u16 * 4).collect(),
        );
        f
    }

    fn portrait_settings(rotation_degrees: u16) -> Settings {
        Settings {
            rotation_degrees,
            portrait: Some(PortraitLook { f_number: 2.8 }),
            ..Settings::default()
        }
    }

    fn with_person(person: Plane<f32>) -> AuxInputs {
        AuxInputs {
            person: Some(person),
            ..AuxInputs::default()
        }
    }

    fn step<'a>(d: &'a Developed, name: &str) -> &'a Step {
        d.record.steps.iter().find(|s| s.name == name).unwrap()
    }

    #[test]
    fn portrait_step_is_listed_only_when_on() {
        let aux = with_person(Plane::new(8, 6, 0.0f32));
        let off = develop(&[textured()], &aux, &Settings::default()).unwrap();
        let on = develop(&[textured()], &aux, &portrait_settings(0)).unwrap();
        let names = |d: &Developed| -> Vec<String> {
            d.record.steps.iter().map(|s| s.name.clone()).collect()
        };
        assert!(!names(&off).contains(&"portrait".to_string()));
        let mut expected = names(&off);
        let at = expected.iter().position(|n| n == "tone_local").unwrap() + 1;
        expected.insert(at, "portrait".into());
        assert_eq!(names(&on), expected);
    }

    #[test]
    fn portrait_record_fields() {
        let aux = with_person(Plane::new(8, 6, 1.0f32));
        let d = develop(&[textured()], &aux, &portrait_settings(0)).unwrap();
        let p = &step(&d, "portrait").params;
        assert_eq!(p["applied"], Value::Bool(true));
        assert_eq!(p["f_look"].as_f64(), Some(2.8));
        assert_eq!(p["subject_unchanged_above"].as_f64(), Some(0.98f32 as f64));
        assert!(p["coverage"].as_f64().unwrap() > 0.99);
        assert!(p["radius_px"].as_f64().unwrap() > 0.0);
        assert_eq!(p["mask"], "person mask from the app");
        assert_eq!(
            step(&d, "sharpen").params["portrait_mask"],
            Value::Bool(true)
        );
        assert!(!d.record.generative);
    }

    #[test]
    fn the_record_names_the_segmenter() {
        let mut aux = with_person(Plane::new(8, 6, 1.0f32));
        aux.models.push(ModelUse {
            name: "seg".into(),
            version: "v2".into(),
            purpose: "segmentation on gpu".into(),
        });
        let d = develop(&[textured()], &aux, &portrait_settings(0)).unwrap();
        assert_eq!(step(&d, "portrait").params["mask"], "seg v2");
    }

    #[test]
    fn no_person_leaves_photo_as_photo() {
        let aux = with_person(Plane::new(8, 6, 0.0f32));
        let photo = develop(&[textured()], &aux, &Settings::default()).unwrap();
        let d = develop(&[textured()], &aux, &portrait_settings(0)).unwrap();
        let p = &step(&d, "portrait").params;
        assert_eq!(p["applied"], Value::Bool(false));
        assert_eq!(p["reason"], "no person found");
        assert_eq!(d.image, photo.image);
    }

    #[test]
    fn portrait_without_mask_is_not_applied() {
        let photo = develop(&[textured()], &AuxInputs::default(), &Settings::default()).unwrap();
        let d = develop(&[textured()], &AuxInputs::default(), &portrait_settings(0)).unwrap();
        let p = &step(&d, "portrait").params;
        assert_eq!(p["applied"], Value::Bool(false));
        assert_eq!(p["reason"], "no person mask");
        assert_eq!(d.image, photo.image);
    }

    /// The upright left third is person. After the develop's rotation, the pixels well clear of
    /// the boundary (88 px; the look's and the denoise's windows reach across it) are the
    /// Photo's own, and the background is blurred. The frame is large, with a clear step in level
    /// at the boundary and texture on both sides, so the refined mask holds the boundary and a
    /// wrongly turned mask shows.
    #[test]
    fn portrait_mask_follows_rotation() {
        const W: usize = 512;
        const H: usize = 384;
        // Turned 90° clockwise, the sensor's bottom third becomes the upright left third.
        let mut f = frame(0);
        f.data = Plane::from_vec(
            W,
            H,
            (0..W * H)
                .map(|i| {
                    if i / W >= H * 2 / 3 {
                        800 + (i * 53 % 97) as u16 * 4
                    } else {
                        100 + (i * 37 % 191) as u16 * 4
                    }
                })
                .collect(),
        );
        let mut person = Plane::new(H, W, 0.0f32);
        for y in 0..W {
            person.data[y * H..y * H + H / 3].fill(1.0);
        }
        let aux = with_person(person);
        let photo_settings = Settings {
            portrait: None,
            ..portrait_settings(90)
        };
        let photo = develop(&[f.clone()], &aux, &photo_settings).unwrap();
        let photo = photo.image.as_rgb16().unwrap();
        let d = develop(&[f], &aux, &portrait_settings(90)).unwrap();
        let img = d.image.as_rgb16().unwrap();
        assert_eq!((img.width, img.height), (H, W));
        let mut changed = 0;
        for y in 0..W {
            for x in 0..H {
                let equal = img.get(x, y) == photo.get(x, y);
                if x < H / 3 - 88 {
                    assert!(equal, "person pixel ({x}, {y}) changed");
                } else if x >= H / 3 + 8 && !equal {
                    changed += 1;
                }
            }
        }
        let background = (H - H / 3 - 8) * W;
        assert!(
            changed > background / 4,
            "background not blurred: {changed} of {background}"
        );
    }

    /// Skin marked in the upright top half must brighten the top of the upright photo, whatever
    /// the rotation: the mask is turned back to the sensor for finishing, then forward again.
    /// #128: sharpening is gated on skin only when a face is confirmed there.
    #[test]
    fn skin_gate_needs_a_confirmed_face() {
        let gate = |faces: Vec<FaceBox>| {
            let aux = AuxInputs {
                skin: Some(Plane::new(8, 8, 0.9f32)),
                faces,
                ..Default::default()
            };
            let d = develop(&[frame(500)], &aux, &Settings::default()).unwrap();
            let step = d.record.steps.iter().find(|s| s.name == "sharpen").unwrap();
            step.params["skin_gate"].clone()
        };
        let face = FaceBox {
            x0: 0.2,
            y0: 0.2,
            x1: 0.8,
            y1: 0.8,
            score: 0.9,
        };
        assert_eq!(gate(vec![face]), true);
        assert_eq!(gate(vec![]), false);
    }

    /// #127: the skin's colour steers white balance and chroma only with a confirmed face.
    #[test]
    fn skin_colour_needs_a_confirmed_face() {
        let params = |faces: Vec<FaceBox>| {
            let aux = AuxInputs {
                skin: Some(Plane::new(8, 8, 0.9f32)),
                faces,
                ..Default::default()
            };
            let d = develop(&[frame(500)], &aux, &Settings::default()).unwrap();
            let p = |n: &str| {
                d.record
                    .steps
                    .iter()
                    .find(|s| s.name == n)
                    .unwrap()
                    .params
                    .clone()
            };
            (
                p("white_balance_ccm")["skin_veto"].clone(),
                p("skin_colour"),
            )
        };
        let face = FaceBox {
            x0: 0.2,
            y0: 0.2,
            x1: 0.8,
            y1: 0.8,
            score: 0.9,
        };
        let (veto, lift) = params(vec![face]);
        // Grey "skin": its hue says nothing, so the white balance stays; the lift is measured.
        assert_eq!(veto["applied"], false);
        assert!(veto["chroma"].as_f64().unwrap() < 5.0, "{veto}");
        assert_eq!(lift["applied"], true);
        assert!(lift["median_chroma"].is_number(), "{lift:?}");
        let (veto, lift) = params(vec![]);
        assert_eq!(veto["applied"], false);
        assert_eq!(lift["applied"], false);
        assert_eq!(lift["reason"], "no face confirmed");
    }

    #[test]
    fn skin_boost_lands_where_the_models_saw_skin() {
        // Dark scene with two bright sensor rows, so the global gain stays near 1.
        let mut f = frame(80);
        f.data = Plane::from_vec(
            96,
            72,
            // Large enough that the sharpening's halo (σ 1.5 px) around the bright rows stays
            // out of the measured bands.
            (0..96 * 72)
                .map(|i| if i < 2 * 96 { 1000 } else { 80 })
                .collect(),
        );
        let mut skin = Plane::new(64, 64, 0.0f32);
        skin.data[..64 * 32].fill(0.95);
        let face = |y0, y1| FaceBox {
            x0: 0.2,
            y0,
            x1: 0.8,
            y1,
            score: 0.9,
        };
        let aux = AuxInputs {
            skin: Some(skin),
            faces: vec![face(0.1, 0.4), face(0.6, 0.9)],
            ..Default::default()
        };
        for rotation in [0, 90, 180, 270] {
            let settings = Settings {
                rotation_degrees: rotation,
                ..Settings::default()
            };
            let d = develop(&[f.clone()], &aux, &settings).unwrap();
            let img = d.image.as_rgb16().unwrap();
            let mean = |ys: std::ops::Range<usize>| {
                let (xs, n) = (img.width / 4..img.width * 3 / 4, ys.len() * img.width / 2);
                ys.flat_map(|y| xs.clone().map(move |x| (x, y)))
                    .map(|(x, y)| f32::from(img.get(x, y)[1]))
                    .sum::<f32>()
                    / n as f32
            };
            let (top, bottom) = (
                mean(img.height / 8..img.height / 3),
                mean(img.height * 2 / 3..img.height * 7 / 8),
            );
            assert!(
                top > bottom * 1.3,
                "rotation {rotation}: top {top} bottom {bottom}"
            );
            let step = |name| {
                d.record
                    .steps
                    .iter()
                    .find(|s| s.name == name)
                    .unwrap()
                    .params
                    .clone()
            };
            assert_eq!(step("tone_skin")["applied"], Value::Bool(true));
            assert_eq!(
                (
                    step("tone_skin")["faces_confirmed"].as_u64(),
                    step("tone_skin")["faces_rejected"].as_u64()
                ),
                (Some(1), Some(1))
            );
        }
    }
}
