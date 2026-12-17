// SPDX-License-Identifier: Apache-2.0
//! Deterministic synthetic scenes and bursts for tests, goldens and benches.
//! Scenes are analytic functions, so a shifted frame is rendered exactly, not resampled.

use crate::{Cfa, Plane, RawFrame};

/// Small xorshift PRNG; deterministic across platforms.
pub struct Rng(u64);

impl Rng {
    pub fn new(seed: u64) -> Self {
        Self(seed.wrapping_mul(0x9E37_79B9_7F4A_7C15) | 1)
    }
    pub fn next_u64(&mut self) -> u64 {
        let mut x = self.0;
        x ^= x << 13;
        x ^= x >> 7;
        x ^= x << 17;
        self.0 = x;
        x
    }
    /// Uniform in [0, 1).
    pub fn uniform(&mut self) -> f32 {
        (self.next_u64() >> 40) as f32 / (1u64 << 24) as f32
    }
    /// Standard normal (Box–Muller).
    pub fn normal(&mut self) -> f32 {
        let u1 = self.uniform().max(1e-7);
        let u2 = self.uniform();
        (-2.0 * u1.ln()).sqrt() * (std::f32::consts::TAU * u2).cos()
    }
}

/// A scene: linear camera RGB in 0..=1 at continuous coordinates (in Bayer pixels).
pub trait Scene: Sync {
    fn rgb(&self, x: f32, y: f32) -> [f32; 3];
}

/// Smooth texture made of random sinusoids: good for alignment tests.
pub struct Waves {
    waves: Vec<([f32; 2], f32, f32)>, // (frequency vector, phase, amplitude)
}

impl Waves {
    pub fn new(seed: u64) -> Self {
        let mut r = Rng::new(seed);
        // Many directions and frequencies, so every 16 px tile has 2-D texture
        // (no aperture problem) at every pyramid level.
        let waves = (0..32)
            .map(|_| {
                let f = 0.015 + 0.1 * r.uniform();
                let a = std::f32::consts::TAU * r.uniform();
                (
                    [f * a.cos(), f * a.sin()],
                    std::f32::consts::TAU * r.uniform(),
                    0.5 + r.uniform(),
                )
            })
            .collect();
        Self { waves }
    }
}

impl Scene for Waves {
    fn rgb(&self, x: f32, y: f32) -> [f32; 3] {
        let (mut v, mut norm) = (0.0, 0.0);
        for (f, p, a) in &self.waves {
            v += a * (std::f32::consts::TAU * (f[0] * x + f[1] * y) + p).sin();
            norm += a;
        }
        let l = 0.45 + 0.35 * v / norm;
        [l * 0.9, l, l * 0.8]
    }
}

/// A test chart: grey ramp, colour patches and sharp edges, on a mid-grey background.
pub struct Chart {
    pub width: f32,
    pub height: f32,
}

impl Scene for Chart {
    fn rgb(&self, x: f32, y: f32) -> [f32; 3] {
        let (u, v) = (x / self.width, y / self.height);
        if v < 0.25 {
            let g = (u * 0.9 + 0.02).clamp(0.0, 1.0);
            return [g; 3];
        }
        if v < 0.6 {
            const PATCHES: [[f32; 3]; 6] = [
                [0.6, 0.1, 0.1],
                [0.1, 0.5, 0.1],
                [0.1, 0.1, 0.6],
                [0.6, 0.6, 0.1],
                [0.1, 0.5, 0.6],
                [0.5, 0.1, 0.5],
            ];
            return PATCHES[((u * 6.0) as usize).min(5)];
        }
        // Siemens-star-like sectors: sharp edges at many angles.
        let (cx, cy) = (x - self.width * 0.5, y - self.height * 0.8);
        let sector = ((cy.atan2(cx) / std::f32::consts::PI * 8.0).floor() as i32).rem_euclid(2);
        let g = if sector == 0 { 0.15 } else { 0.7 };
        [g; 3]
    }
}

/// Burst rendering parameters.
pub struct BurstSpec {
    pub width: usize,
    pub height: usize,
    pub frames: usize,
    pub cfa: Cfa,
    /// Maximum hand shake in Bayer pixels (uniform in ±max, sub-pixel).
    pub max_shift: f32,
    /// Exposure scale applied to the scene (dark scenes use < 1).
    pub exposure: f32,
    /// Noise model on normalised samples: variance = s * x + o.
    pub noise: [f32; 2],
    pub seed: u64,
    /// A square that moves between frames, to exercise ghost rejection.
    pub moving_square: bool,
}

pub const BLACK: f32 = 64.0;
pub const WHITE: f32 = 1023.0;
/// Camera response to a neutral (grey) surface; white balance must undo it.
pub const NEUTRAL: [f32; 3] = [0.9, 1.0, 0.8];
/// XYZ (D65) → linear sRGB, so the synthetic camera space is linear sRGB and the colour
/// matrix stage is an identity: greys must come out grey and chart colours unchanged.
pub const XYZ_TO_SRGB: [f32; 9] = [
    3.240_454_2,
    -1.537_138_5,
    -0.498_531_4,
    -0.969_266,
    1.876_010_8,
    0.041_556,
    0.055_643_4,
    -0.204_025_9,
    1.057_225_2,
];

/// Renders a burst and returns the frames and the true shift of each frame (frame 0 is (0, 0)).
pub fn burst(scene: &dyn Scene, spec: &BurstSpec) -> (Vec<RawFrame>, Vec<[f32; 2]>) {
    let mut rng = Rng::new(spec.seed);
    let shifts: Vec<[f32; 2]> = (0..spec.frames)
        .map(|i| {
            if i == 0 {
                [0.0, 0.0]
            } else {
                [
                    (rng.uniform() * 2.0 - 1.0) * spec.max_shift,
                    (rng.uniform() * 2.0 - 1.0) * spec.max_shift,
                ]
            }
        })
        .collect();
    let frames = shifts
        .iter()
        .enumerate()
        .map(|(i, &s)| {
            let clean = render(scene, spec, s, i);
            let mut data = Vec::with_capacity(clean.data.len());
            for &v in &clean.data {
                let sigma = (spec.noise[0] * v + spec.noise[1]).max(0.0).sqrt();
                let n = (v + sigma * rng.normal()).clamp(-0.05, 1.0);
                data.push((BLACK + n * (WHITE - BLACK)).round().clamp(0.0, 1023.0) as u16);
            }
            frame(Plane::from_vec(spec.width, spec.height, data), spec, i)
        })
        .collect();
    (frames, shifts)
}

/// The noise-free normalised mosaic of frame `index` with `shift`.
pub fn render(scene: &dyn Scene, spec: &BurstSpec, shift: [f32; 2], index: usize) -> Plane<f32> {
    let mut p = Plane::new(spec.width, spec.height, 0.0f32);
    let square = spec.moving_square.then(|| {
        let s = spec.width.min(spec.height) as f32 * 0.15;
        let x0 = spec.width as f32 * 0.2 + index as f32 * s * 0.5;
        (x0, spec.height as f32 * 0.3, s)
    });
    for y in 0..spec.height {
        for x in 0..spec.width {
            // The camera moved by `shift`, so the scene appears displaced by -shift.
            let (sx, sy) = (x as f32 + shift[0], y as f32 + shift[1]);
            let mut rgb = scene.rgb(sx, sy);
            if let Some((qx, qy, s)) = square
                && (x as f32) >= qx
                && (x as f32) < qx + s
                && (y as f32) >= qy
                && (y as f32) < qy + s
            {
                rgb = [0.95, 0.95, 0.2];
            }
            let k = match spec.cfa.channel(x, y) {
                crate::Channel::R => 0,
                crate::Channel::G => 1,
                crate::Channel::B => 2,
            };
            let c = rgb[k] * NEUTRAL[k];
            p.set(x, y, c * spec.exposure);
        }
    }
    p
}

fn frame(data: Plane<u16>, spec: &BurstSpec, i: usize) -> RawFrame {
    RawFrame {
        data,
        cfa: spec.cfa,
        black: [BLACK; 4],
        white: WHITE,
        exposure_ns: 20_000_000,
        iso: 800,
        timestamp_ns: i as u64 * 33_333_333,
        color_matrix: XYZ_TO_SRGB,
        as_shot_neutral: NEUTRAL,
        device: "Synthetic".into(),
        noise: Some(spec.noise),
        focus_position: None,
        ois_on: None,
        exposure_compensation_ev: None,
        metering_point: None,
        face_metering_ev: None,
        predicted_blur_px: None,
        shading: None,
    }
}

/// A large burst made cheaply, for benchmarks: smooth value-noise texture, whole-quad
/// (even-pixel) shifts and Gaussian noise. Not for accuracy tests: use [`burst`] for those.
pub fn fast_burst(width: usize, height: usize, frames: usize, seed: u64) -> Vec<RawFrame> {
    let mut rng = Rng::new(seed);
    const CELL: usize = 8;
    let margin = 16;
    let (gw, gh) = (
        (width + 2 * margin) / CELL + 2,
        (height + 2 * margin) / CELL + 2,
    );
    let grid: Vec<f32> = (0..gw * gh).map(|_| 0.1 + 0.6 * rng.uniform()).collect();
    let base = |x: usize, y: usize| {
        let (gx, gy) = (x / CELL, y / CELL);
        let (fx, fy) = (
            (x % CELL) as f32 / CELL as f32,
            (y % CELL) as f32 / CELL as f32,
        );
        let g = |i: usize, j: usize| grid[(gy + j) * gw + gx + i];
        (g(0, 0) * (1.0 - fx) + g(1, 0) * fx) * (1.0 - fy)
            + (g(0, 1) * (1.0 - fx) + g(1, 1) * fx) * fy
    };
    let spec = BurstSpec {
        width,
        height,
        frames,
        cfa: Cfa::Rggb,
        max_shift: 0.0,
        exposure: 1.0,
        noise: [0.002, 0.0004],
        seed,
        moving_square: false,
    };
    (0..frames)
        .map(|i| {
            let (sx, sy) = if i == 0 {
                (0, 0)
            } else {
                (
                    2 * (rng.next_u64() % 8) as usize,
                    2 * (rng.next_u64() % 8) as usize,
                )
            };
            let mut data = Vec::with_capacity(width * height);
            for y in 0..height {
                for x in 0..width {
                    let v = base(x + sx, y + sy);
                    let n = v + (spec.noise[0] * v + spec.noise[1]).sqrt() * rng.normal();
                    data.push((BLACK + n.clamp(0.0, 1.0) * (WHITE - BLACK)) as u16);
                }
            }
            frame(Plane::from_vec(width, height, data), &spec, i)
        })
        .collect()
}
