// SPDX-License-Identifier: Apache-2.0
//! Each burst frame's exposure, chosen for the merge rather than for the viewfinder (#97,
//! ADR-0035, docs/tests/burst-exposure.md).
//!
//! In dim light the camera's auto-exposure stops at the preview's frame time (70 ms on the Redmi)
//! and raises the ISO. Shadow noise in a merge is shot noise (the DNG noise profiles: read noise
//! is under 1/30 of it at ISO 1000 and above), so it depends only on the light the whole burst
//! collects: twelve frames of 70 ms collect 0.84 s of it. Longer frames, taken after the shutter
//! press, collect more, up to [`CAPTURE_BUDGET_NS`]; how long each frame may be is set by the
//! hand's motion, measured by the gyroscope just before the press.

use serde::{Deserialize, Serialize};

/// What the camera reported just before the shutter, and the hand's motion.
#[derive(Clone, Debug, PartialEq)]
pub struct Scene {
    /// The camera's auto-exposure for the newest frame.
    pub ae_exposure_ns: u64,
    pub ae_iso: u32,
    /// The preview's frame time (`SENSOR_FRAME_DURATION`): the longest frame the ring can hold.
    pub frame_time_ns: u64,
    /// Mean angular speed of the phone (about the axes across the lens) over the last ~0.5 s
    /// before the press, degrees per second; `None` without a gyroscope.
    pub motion_deg_s: Option<f32>,
    /// Optical stabilisation is on for the frames.
    pub ois_on: bool,
    /// Focal length in RAW pixels.
    pub focal_px: f32,
    /// The sensor's lowest ISO and longest exposure.
    pub iso_min: u32,
    pub exposure_max_ns: u64,
    /// Photo (the dim-light rule) or Night (#76).
    pub mode: Mode,
}

/// Which rule plans the burst.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mode {
    /// Photo mode: frames after the press only when dim and steady, within 2 s.
    Photo,
    /// Night mode (#76, docs/superpowers/specs/2026-12-14-night-mode-design.md): always after the
    /// press, up to 4 s handheld or 16 s on a tripod.
    Night,
}

/// Night: a phone moving at most this (mean over the last 1 s) is on a tripod or resting.
pub const NIGHT_TRIPOD_DEG_S: f32 = 0.25;
/// Night on a tripod: 12 frames within this.
pub const NIGHT_TRIPOD_BUDGET_NS: u64 = 16_000_000_000;
/// Night in the hand: 12 frames within this.
pub const NIGHT_HANDHELD_BUDGET_NS: u64 = 4_000_000_000;

/// Where the burst's frames come from.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Source {
    /// The zero-shutter-lag ring, at the camera's own exposure.
    Ring,
    /// A manual sequence taken after the press ("Hold still").
    AfterPress,
}

/// The exposure chosen for a burst and why.
#[derive(Clone, Debug, PartialEq)]
pub struct Plan {
    pub source: Source,
    pub exposure_ns: u64,
    pub iso: u32,
    pub frames: u8,
    /// Blur per frame the rule expects (the hand's motion, less what OIS removes), RAW pixels.
    pub predicted_blur_px: f32,
    /// Shadow noise of the merge relative to the ring's 12 frames at the camera's exposure
    /// (shot noise: √ of the light ratio).
    pub predicted_noise_ratio: f32,
    /// Which branch of the rule decided, in plain words.
    pub rule: &'static str,
    /// Night only: the phone was still enough for tripod frames.
    pub tripod: bool,
}

/// The Redmi Note 14 5G's main camera: 5.243 mm (24 mm equivalent) on a 4000 × 3000 RAW frame,
/// 24 / 43.27 × 5000 px. The phone passes each camera's own; the desktop model uses this.
pub const FOCAL_PX_REDMI_MAIN: f32 = 2770.0;

/// Frames the ring holds and a burst merges at most.
pub const MAX_FRAMES: u64 = 12;
/// Never fewer frames after the press: the merge's own minimum (`crate::MIN_FRAMES`).
pub const MIN_FRAMES: u64 = crate::MIN_FRAMES as u64;

/// How long the phone must be held still after the press, at most. Within the ring's 2 s span
/// (`MAX_BURST_SPAN_NS`, shared/camera), and long enough for 12 frames of 167 ms.
pub const CAPTURE_BUDGET_NS: u64 = 2_000_000_000;

/// Dim: the camera's exposure is at the preview's frame time (within 10 %) and its ISO at least
/// this. Below it 6 frames already leave invisible noise (docs/tests/frame-count.md).
pub const DIM_ISO: u32 = 800;

/// Blur a frame may carry, in RAW pixels of motion left after OIS. Without OIS it is the
/// gyroscope's prediction, and 6 px is where frames fall below 0.8 of a burst's sharpest
/// (docs/tests/gyro-blur.md).
pub const BLUR_BUDGET_PX: f32 = 6.0;

/// Share of the gyroscope's motion that OIS leaves in the frame. Measured on 8 real dim handheld
/// bursts with OIS (docs/tests/burst-exposure.md): frames twice the ring's 70 ms keep a median
/// 0.79 of the detail, 0.8 at about 137 ms, where the gyroscope's typical 2.2 deg/s predicts
/// 14.6 px: 6 px ÷ 14.6 px.
pub const OIS_RESIDUAL: f32 = 0.4;

/// An exposure this much longer than the ring's is worth a "Hold still"; below it, the ring.
pub const MIN_GAIN: f32 = 1.4;

/// Frames taken after the press for a frame time `exposure_ns`: as many as fit the budget.
pub fn frames_in(exposure_ns: u64) -> u64 {
    (CAPTURE_BUDGET_NS / exposure_ns.max(1)).clamp(MIN_FRAMES, MAX_FRAMES)
}

/// Blur the rule expects for one frame of `exposure_ns` with the scene's motion and OIS.
pub fn blur_px(scene: &Scene, exposure_ns: u64) -> f32 {
    let residual = if scene.ois_on { OIS_RESIDUAL } else { 1.0 };
    scene.motion_deg_s.unwrap_or(0.0).to_radians()
        * scene.focal_px
        * residual
        * exposure_ns as f32
        * 1e-9
}

/// The exposure, ISO and frame count for the burst (see the module docs).
pub fn plan(scene: &Scene) -> Plan {
    let ring = |rule| Plan {
        source: Source::Ring,
        exposure_ns: scene.ae_exposure_ns,
        iso: scene.ae_iso,
        frames: MAX_FRAMES as u8,
        predicted_blur_px: blur_px(scene, scene.ae_exposure_ns),
        predicted_noise_ratio: 1.0,
        rule,
        tripod: false,
    };
    if scene.mode == Mode::Night {
        return plan_night(scene, ring);
    }
    if scene.ae_exposure_ns == 0 || scene.ae_iso == 0 || scene.frame_time_ns == 0 {
        return ring("no exposure reported: the camera's exposure");
    }
    let at_frame_time = scene.ae_exposure_ns as f32 >= 0.9 * scene.frame_time_ns as f32;
    if !at_frame_time || scene.ae_iso < DIM_ISO {
        return ring("not dim: the camera's exposure");
    }
    let Some(motion) = scene.motion_deg_s.filter(|m| m.is_finite()) else {
        return ring("dim, no gyroscope: the camera's exposure");
    };
    // Same brightness: exposure × ISO kept. The longest the motion, the ISO floor, the sensor
    // and the budget for 12 frames allow.
    let light = scene.ae_exposure_ns as f64 * f64::from(scene.ae_iso);
    let per_px = blur_px(
        &Scene {
            motion_deg_s: Some(motion),
            ..scene.clone()
        },
        1_000_000_000,
    );
    let by_motion = if per_px > 0.0 {
        (f64::from(BLUR_BUDGET_PX / per_px) * 1e9) as u64
    } else {
        u64::MAX
    };
    let by_iso = (light / f64::from(scene.iso_min.max(1))) as u64;
    let t = by_motion
        .min(by_iso)
        .min(scene.exposure_max_ns)
        .min(CAPTURE_BUDGET_NS / MAX_FRAMES);
    if t == 0 || (t as f32) < MIN_GAIN * scene.ae_exposure_ns as f32 {
        return ring("dim, moving: short frames from the ring");
    }
    let frames = frames_in(t);
    let ring_light = MAX_FRAMES as f32 * scene.ae_exposure_ns as f32;
    Plan {
        source: Source::AfterPress,
        exposure_ns: t,
        iso: (light / t as f64).round() as u32,
        frames: frames as u8,
        predicted_blur_px: blur_px(scene, t),
        predicted_noise_ratio: (ring_light / (frames * t) as f32).sqrt(),
        rule: if t == by_motion {
            "dim, steady: longest frames the motion allows"
        } else if t == by_iso {
            "dim, steady: longest frames at the lowest ISO"
        } else {
            "dim, steady: 12 frames in the 2 s budget"
        },
        tripod: false,
    }
}

/// Night (#76): no dim test; the motion over the last 1 s picks tripod or handheld, and the
/// frames are the longest the motion, the ISO floor, the sensor and that budget allow.
fn plan_night(scene: &Scene, ring: impl Fn(&'static str) -> Plan) -> Plan {
    if scene.ae_exposure_ns == 0 || scene.ae_iso == 0 {
        return ring("night, no exposure reported: the camera's exposure");
    }
    let Some(motion) = scene.motion_deg_s.filter(|m| m.is_finite()) else {
        return ring("night, no gyroscope: the camera's exposure");
    };
    let tripod = motion <= NIGHT_TRIPOD_DEG_S;
    let budget = if tripod {
        NIGHT_TRIPOD_BUDGET_NS
    } else {
        NIGHT_HANDHELD_BUDGET_NS
    } / MAX_FRAMES;
    let light = scene.ae_exposure_ns as f64 * f64::from(scene.ae_iso);
    let per_px = blur_px(scene, 1_000_000_000);
    let by_motion = if per_px > 0.0 {
        (f64::from(BLUR_BUDGET_PX / per_px) * 1e9) as u64
    } else {
        u64::MAX
    };
    let by_iso = (light / f64::from(scene.iso_min.max(1))) as u64;
    let t = by_motion.min(by_iso).min(scene.exposure_max_ns).min(budget);
    if t == 0 {
        return ring("night, no exposure possible: the camera's exposure");
    }
    // Moving too much for even the camera's own frames: shorter ones would need an ISO above
    // the camera's, darker and noisier than Photo's ring.
    if t < scene.ae_exposure_ns {
        return ring("night, moving: the camera's exposure");
    }
    let ring_light = MAX_FRAMES as f32 * scene.ae_exposure_ns as f32;
    let rule = match (tripod, t) {
        (true, t) if t == budget => "night, tripod: 12 frames in the 16 s budget",
        (false, t) if t == budget => "night, handheld: 12 frames in the 4 s budget",
        (true, t) if t == by_iso => "night, tripod: longest frames at the lowest ISO",
        (false, t) if t == by_iso => "night, handheld: longest frames at the lowest ISO",
        (true, t) if t == by_motion => "night, tripod: longest frames the motion allows",
        (false, t) if t == by_motion => "night, handheld: longest frames the motion allows",
        (true, _) => "night, tripod: the sensor's longest exposure",
        (false, _) => "night, handheld: the sensor's longest exposure",
    };
    Plan {
        source: Source::AfterPress,
        exposure_ns: t,
        iso: (light / t as f64).round().max(1.0) as u32,
        frames: MAX_FRAMES as u8,
        predicted_blur_px: blur_px(scene, t),
        predicted_noise_ratio: (ring_light / (MAX_FRAMES * t) as f32).sqrt(),
        rule,
        tripod,
    }
}

/// What the record says about the burst's exposure (#97).
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct BurstExposure {
    /// "ring" or "after_press".
    pub source: Source,
    pub exposure_ns: u64,
    pub iso: u32,
    /// The camera's own choice the rule started from.
    pub ae_exposure_ns: u64,
    pub ae_iso: u32,
    /// The hand's motion before the press, deg/s; `None` without a gyroscope.
    pub motion_deg_s: Option<f32>,
    pub ois_on: bool,
    pub predicted_blur_px: f32,
    pub predicted_noise_ratio: f32,
    pub rule: String,
    /// Night (#76): taken as tripod frames; absent otherwise.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub tripod: Option<bool>,
    /// Night: the user stopped the exposure after this many frames; absent otherwise.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub stopped_after: Option<u8>,
}

#[cfg(test)]
mod tests {
    use super::*;

    fn dim(motion: Option<f32>, ois: bool) -> Scene {
        Scene {
            ae_exposure_ns: 70_000_000,
            ae_iso: 6000,
            frame_time_ns: 70_000_000,
            motion_deg_s: motion,
            ois_on: ois,
            focal_px: FOCAL_PX_REDMI_MAIN,
            iso_min: 50,
            exposure_max_ns: 16_000_000_000,
            mode: Mode::Photo,
        }
    }

    fn night(ae_ns: u64, iso: u32, motion: Option<f32>, max_ns: u64) -> Scene {
        Scene {
            ae_exposure_ns: ae_ns,
            ae_iso: iso,
            frame_time_ns: 70_000_000,
            motion_deg_s: motion,
            ois_on: true,
            focal_px: FOCAL_PX_REDMI_MAIN,
            iso_min: 50,
            exposure_max_ns: max_ns,
            mode: Mode::Night,
        }
    }

    #[test]
    fn night_tripod_uses_16_s_budget() {
        let p = plan(&night(60_000_000, 3000, Some(0.05), 16_000_000_000));
        assert_eq!(p.source, Source::AfterPress);
        assert_eq!(p.frames, 12);
        assert_eq!(p.exposure_ns, 1_333_333_333);
        assert!(p.tripod);
        assert_eq!(p.rule, "night, tripod: 12 frames in the 16 s budget");
    }

    #[test]
    fn night_handheld_capped_at_333_ms() {
        let p = plan(&night(60_000_000, 3000, Some(0.5), 16_000_000_000));
        assert_eq!(p.source, Source::AfterPress);
        assert!(p.exposure_ns <= 333_333_333, "{}", p.exposure_ns);
        assert!(!p.tripod);
        assert_eq!(p.rule, "night, handheld: 12 frames in the 4 s budget");
    }

    #[test]
    fn night_handheld_motion_sets_length() {
        let p = plan(&night(60_000_000, 3000, Some(1.5), 16_000_000_000));
        let ms = p.exposure_ns as f64 / 1e6;
        assert!((ms - 207.0).abs() / 207.0 < 0.05, "{ms} ms");
        assert!(!p.tripod);
        assert_eq!(p.rule, "night, handheld: longest frames the motion allows");
    }

    #[test]
    fn night_at_threshold_is_tripod() {
        assert!(plan(&night(60_000_000, 3000, Some(0.25), 16_000_000_000)).tripod);
        assert!(!plan(&night(60_000_000, 3000, Some(0.2501), 16_000_000_000)).tripod);
    }

    #[test]
    fn night_bright_scene_keeps_brightness() {
        let p = plan(&night(10_000_000, 100, Some(0.05), 16_000_000_000));
        let kept = p.exposure_ns as f64 * f64::from(p.iso) / (10e6 * 100.0);
        assert!((kept - 1.0).abs() < 0.01, "same brightness: {kept}");
        assert!(p.rule.ends_with("lowest ISO"), "{}", p.rule);
    }

    #[test]
    fn night_never_shorter_than_the_camera() {
        // Walking: the motion allows less than the camera's own 70 ms; Night takes the camera's
        // frames rather than shorter ones at an ISO above the camera's.
        let p = plan(&night(70_000_000, 6000, Some(10.0), 16_000_000_000));
        assert_eq!((p.exposure_ns, p.iso), (70_000_000, 6000));
        assert!(p.rule.contains("moving"), "{}", p.rule);
    }

    #[test]
    fn night_tripod_capped_by_sensor() {
        let p = plan(&night(60_000_000, 3000, Some(0.05), 400_000_000));
        assert_eq!(p.exposure_ns, 400_000_000);
        assert!(p.tripod);
    }

    #[test]
    fn night_no_gyroscope_uses_ring() {
        let p = plan(&night(60_000_000, 3000, None, 16_000_000_000));
        assert_eq!(p.source, Source::Ring);
        assert!(!p.tripod);
        assert_eq!(p.rule, "night, no gyroscope: the camera's exposure");
    }

    #[test]
    fn steady_dim_scene_takes_longer_frames_after_the_press_at_the_same_brightness() {
        let p = plan(&dim(Some(0.5), true));
        assert_eq!(p.source, Source::AfterPress);
        assert!(p.exposure_ns > 70_000_000);
        let kept = p.exposure_ns as f64 * f64::from(p.iso) / (70e6 * 6000.0);
        assert!((kept - 1.0).abs() < 0.01, "same brightness: {kept}");
        assert!(p.frames as u64 * p.exposure_ns <= CAPTURE_BUDGET_NS);
        assert!(p.predicted_noise_ratio < 1.0);
        assert!(p.predicted_blur_px <= BLUR_BUDGET_PX + 1e-3);
    }

    #[test]
    fn a_shaking_hand_keeps_the_ring() {
        assert_eq!(plan(&dim(Some(20.0), true)).source, Source::Ring);
        assert_eq!(plan(&dim(None, true)).source, Source::Ring);
    }

    #[test]
    fn without_ois_the_same_motion_allows_shorter_frames() {
        let with = plan(&dim(Some(2.0), true));
        let without = plan(&dim(Some(2.0), false));
        assert!(without.source == Source::Ring || without.exposure_ns < with.exposure_ns);
    }

    #[test]
    fn bright_or_not_capped_scenes_keep_the_cameras_choice() {
        let mut s = dim(Some(0.1), true);
        s.ae_iso = 50;
        assert_eq!(plan(&s).source, Source::Ring);
        s.ae_iso = 6000;
        s.ae_exposure_ns = 20_000_000;
        assert_eq!(plan(&s).source, Source::Ring);
    }

    #[test]
    fn no_exposure_or_no_frame_time_keeps_the_ring() {
        for (exposure, iso, frame) in [
            (0, 6000, 70_000_000),
            (70_000_000, 0, 70_000_000),
            (0, 6000, 0),
        ] {
            let mut s = dim(Some(0.1), true);
            s.ae_exposure_ns = exposure;
            s.ae_iso = iso;
            s.frame_time_ns = frame;
            let p = plan(&s);
            assert_eq!(
                p.source,
                Source::Ring,
                "{exposure} ns, ISO {iso}, frame {frame} ns"
            );
            assert!(p.predicted_blur_px.is_finite());
        }
        // An exposure so small that no light is kept at the lowest ISO: t = 0, the ring.
        let mut s = dim(Some(0.1), true);
        s.ae_exposure_ns = 1;
        s.frame_time_ns = 1;
        s.ae_iso = 800;
        s.iso_min = 1_000_000;
        assert_eq!(plan(&s).source, Source::Ring);
    }

    #[test]
    fn the_lowest_iso_can_bind() {
        // A fast sensor (10 ms frames) at ISO 800, hand still: 10 ms × 800 ÷ 50 = 160 ms, under
        // the 167 ms budget, so ISO 50 sets the frame length.
        let mut s = dim(Some(0.0), true);
        s.ae_exposure_ns = 10_000_000;
        s.frame_time_ns = 10_000_000;
        s.ae_iso = 800;
        let p = plan(&s);
        assert_eq!(p.source, Source::AfterPress);
        assert_eq!(p.exposure_ns, 160_000_000);
        assert_eq!(p.iso, 50);
        assert_eq!(p.rule, "dim, steady: longest frames at the lowest ISO");
    }

    #[test]
    fn the_longest_sequence_fits_the_rings_span_with_margin() {
        // The ring keeps frames within 2 s of the newest (MAX_BURST_SPAN_NS, shared/camera); a
        // manual sequence is taken by its own start, but stays inside that span anyway.
        let longest = CAPTURE_BUDGET_NS / MAX_FRAMES;
        assert!((MAX_FRAMES - 1) * longest <= 2_000_000_000 * 95 / 100);
        assert_eq!(frames_in(longest), MAX_FRAMES);
    }

    #[test]
    fn never_below_the_sensors_lowest_iso() {
        let mut s = dim(Some(0.0), true);
        s.ae_iso = 1000;
        let p = plan(&s);
        assert!(p.iso >= 50);
        assert!(p.exposure_ns <= CAPTURE_BUDGET_NS / MAX_FRAMES);
    }
}
