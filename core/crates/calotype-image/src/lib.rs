// SPDX-License-Identifier: Apache-2.0
//! Image and metadata types shared by every pipeline stage.

use rayon::prelude::*;

/// A row-major 2-D buffer of `T`.
#[derive(Clone, Debug, PartialEq)]
pub struct Plane<T> {
    pub width: usize,
    pub height: usize,
    pub data: Vec<T>,
}

impl<T: Copy> Plane<T> {
    pub fn new(width: usize, height: usize, fill: T) -> Self {
        Self {
            width,
            height,
            data: vec![fill; width * height],
        }
    }

    /// Wraps `data`; panics if its length is not `width * height`.
    pub fn from_vec(width: usize, height: usize, data: Vec<T>) -> Self {
        assert_eq!(data.len(), width * height, "plane size mismatch");
        Self {
            width,
            height,
            data,
        }
    }

    #[inline]
    pub fn get(&self, x: usize, y: usize) -> T {
        self.data[y * self.width + x]
    }

    #[inline]
    pub fn set(&mut self, x: usize, y: usize, v: T) {
        self.data[y * self.width + x] = v;
    }

    /// Value at (x, y) with coordinates clamped to the plane.
    #[inline]
    pub fn get_clamped(&self, x: isize, y: isize) -> T {
        let x = x.clamp(0, self.width as isize - 1) as usize;
        let y = y.clamp(0, self.height as isize - 1) as usize;
        self.get(x, y)
    }

    /// The plane rotated clockwise by `degrees` (0, 90, 180 or 270). Lossless.
    pub fn rotated(&self, degrees: u16) -> Plane<T>
    where
        T: Send + Sync,
    {
        let (w, h) = (self.width, self.height);
        match degrees % 360 {
            90 => Plane::from_vec(
                h,
                w,
                (0..w * h)
                    .into_par_iter()
                    .map(|i| self.get(i / h, h - 1 - i % h))
                    .collect(),
            ),
            180 => Plane::from_vec(w, h, self.data.par_iter().rev().copied().collect()),
            270 => Plane::from_vec(
                h,
                w,
                (0..w * h)
                    .into_par_iter()
                    .map(|i| self.get(w - 1 - i / h, i % h))
                    .collect(),
            ),
            _ => self.clone(),
        }
    }

    /// The `w` × `h` window whose top-left pixel is (`x`, `y`), copied as is (no resampling).
    /// Panics if the window does not fit.
    pub fn cropped(&self, x: usize, y: usize, w: usize, h: usize) -> Plane<T> {
        assert!(
            x + w <= self.width && y + h <= self.height,
            "crop outside the plane"
        );
        Plane::from_vec(
            w,
            h,
            (y..y + h)
                .flat_map(|r| &self.data[r * self.width + x..r * self.width + x + w])
                .copied()
                .collect(),
        )
    }

    pub fn map<U: Copy>(&self, f: impl Fn(T) -> U) -> Plane<U> {
        Plane {
            width: self.width,
            height: self.height,
            data: self.data.iter().map(|&v| f(v)).collect(),
        }
    }
}

/// A Bayer mosaic: one sample per pixel, colour given by the [`Cfa`].
pub type BayerPlane<T> = Plane<T>;

/// Colour of a Bayer site.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Channel {
    R,
    G,
    B,
}

/// The 2×2 colour filter pattern, named by its top-left quad read row by row.
#[derive(Clone, Copy, Debug, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
pub enum Cfa {
    Rggb,
    Grbg,
    Gbrg,
    Bggr,
}

impl Cfa {
    /// From the DNG `CFAPattern` values (0 = R, 1 = G, 2 = B) of a 2×2 repeat.
    pub fn from_dng(pattern: [u8; 4]) -> Option<Self> {
        match pattern {
            [0, 1, 1, 2] => Some(Cfa::Rggb),
            [1, 0, 2, 1] => Some(Cfa::Grbg),
            [1, 2, 0, 1] => Some(Cfa::Gbrg),
            [2, 1, 1, 0] => Some(Cfa::Bggr),
            _ => None,
        }
    }

    pub fn to_dng(self) -> [u8; 4] {
        match self {
            Cfa::Rggb => [0, 1, 1, 2],
            Cfa::Grbg => [1, 0, 2, 1],
            Cfa::Gbrg => [1, 2, 0, 1],
            Cfa::Bggr => [2, 1, 1, 0],
        }
    }

    /// Colour of the site at (x, y).
    #[inline]
    pub fn channel(self, x: usize, y: usize) -> Channel {
        let idx = (y & 1) * 2 + (x & 1);
        match self.to_dng()[idx] {
            0 => Channel::R,
            1 => Channel::G,
            _ => Channel::B,
        }
    }

    /// Index 0..4 of the site within the 2×2 quad (used for per-site black levels).
    #[inline]
    pub fn site(x: usize, y: usize) -> usize {
        (y & 1) * 2 + (x & 1)
    }
}

/// One RAW capture with the metadata the pipeline needs.
#[derive(Clone, Debug)]
pub struct RawFrame {
    pub data: BayerPlane<u16>,
    pub cfa: Cfa,
    /// Black level per 2×2 site, in [`Cfa::site`] order.
    pub black: [f32; 4],
    pub white: f32,
    pub exposure_ns: u64,
    pub iso: u32,
    pub timestamp_ns: u64,
    /// XYZ (D65) → camera, row-major (DNG `ColorMatrix` for a D65 illuminant).
    pub color_matrix: [f32; 9],
    /// Camera-space white of the scene illuminant (DNG `AsShotNeutral`).
    pub as_shot_neutral: [f32; 3],
    /// "Make Model", e.g. "Xiaomi Redmi Note 14 5G/24094RAD4G".
    pub device: String,
    /// Noise model on normalised samples: variance = `s * x + o` (DNG `NoiseProfile`).
    /// `None` when the file has none; the merge then estimates it.
    pub noise: Option<[f32; 2]>,
    /// Where the lens was focused, as a share of its range: 0 = infinity, 1 = its closest focus
    /// (`LENS_FOCUS_DISTANCE` / `LENS_INFO_MINIMUM_FOCUS_DISTANCE`, so it holds on cameras whose
    /// focus distance is uncalibrated); `None` when unknown (e.g. a kept DNG).
    pub focus_position: Option<f32>,
    /// Optical stabilisation was on for this frame (the capture result's mode); `None` unknown.
    pub ois_on: Option<bool>,
    /// Exposure compensation the camera applied, in EV (`CONTROL_AE_EXPOSURE_COMPENSATION` ×
    /// its step); `None` when unknown.
    pub exposure_compensation_ev: Option<f32>,
    /// Where the photographer asked the camera to focus and meter (tap to focus), as (x, y)
    /// shares of the frame from its top-left in sensor orientation; `None` = the camera chose.
    pub metering_point: Option<[f32; 2]>,
    /// With no tap, the camera metered the face it detected itself, biased by this many EV
    /// (included in `exposure_compensation_ev`, #126); `None` = it did not.
    pub face_metering_ev: Option<f32>,
    /// Motion blur the gyroscope predicts for this frame, in full-resolution sensor pixels: the
    /// path the image travelled during the exposure (rolling shutter included). `None` when
    /// unknown (no gyroscope, a kept DNG, desktop files); OIS may have removed part of it.
    pub predicted_blur_px: Option<f32>,
    /// The lens shading map to apply before demosaic; `None` when the camera gave none.
    pub shading: Option<ShadingMap>,
}

/// The camera's lens shading map (Camera2 `STATISTICS_LENS_SHADING_CORRECTION_MAP`, DNG
/// `GainMap`): gains (≥ 1) that undo the lens's darker corners, on a `width` × `height` grid
/// spanning the whole frame, first and last points on its edges. Four gains per point, in
/// Camera2's order: R, G on even rows, G on odd rows, B. RAW is never shading-corrected (#125).
#[derive(Clone, Debug, PartialEq)]
pub struct ShadingMap {
    pub width: usize,
    pub height: usize,
    /// Row-major, `width * height` points.
    pub gains: Vec<[f32; 4]>,
}

impl ShadingMap {
    /// Which of a point's four gains applies to the site at (x, y) of `cfa`.
    pub fn slot(cfa: Cfa, x: usize, y: usize) -> usize {
        match cfa.channel(x, y) {
            Channel::R => 0,
            Channel::G if y & 1 == 0 => 1,
            Channel::G => 2,
            Channel::B => 3,
        }
    }

    /// The gain for the sample at (x, y) of a `w` × `h` mosaic: bilinear between grid points.
    pub fn gain(&self, cfa: Cfa, x: usize, y: usize, w: usize, h: usize) -> f32 {
        let at = |v: usize, n: usize, points: usize| {
            let f = v as f32 / (n.max(2) - 1) as f32 * (points.max(1) - 1) as f32;
            let i = (f as usize).min(points.saturating_sub(2));
            (i, (i + 1).min(points - 1), f - i as f32)
        };
        let (x0, x1, tx) = at(x, w, self.width);
        let (y0, y1, ty) = at(y, h, self.height);
        let s = Self::slot(cfa, x, y);
        let g = |px: usize, py: usize| self.gains[py * self.width + px][s];
        let top = g(x0, y0) + (g(x1, y0) - g(x0, y0)) * tx;
        let bottom = g(x0, y1) + (g(x1, y1) - g(x0, y1)) * tx;
        top + (bottom - top) * ty
    }

    /// Multiplies each sample of `mosaic` (black-subtracted) by its gain.
    pub fn apply(&self, mosaic: &mut BayerPlane<f32>, cfa: Cfa) {
        let (w, h) = (mosaic.width, mosaic.height);
        mosaic
            .data
            .par_chunks_mut(w)
            .enumerate()
            .for_each(|(y, row)| {
                for (x, v) in row.iter_mut().enumerate() {
                    *v *= self.gain(cfa, x, y, w, h);
                }
            });
    }
}

impl RawFrame {
    /// Black-subtracted samples scaled to 0..=1 (values may slightly exceed the range).
    pub fn normalized(&self) -> BayerPlane<f32> {
        let p = &self.data;
        let mut out = Plane::new(p.width, p.height, 0.0f32);
        out.data
            .par_chunks_mut(p.width)
            .zip(p.data.par_chunks(p.width))
            .enumerate()
            .for_each(|(y, (o, i))| {
                for (x, (o, &v)) in o.iter_mut().zip(i).enumerate() {
                    let b = self.black[Cfa::site(x, y)];
                    *o = (v as f32 - b) / (self.white - b);
                }
            });
        out
    }

    /// [`bayer::luma_half`] of [`Self::normalized`], straight from the raw samples, without the
    /// full-size float frame. Multiplies by a per-site reciprocal instead of dividing, so it
    /// differs from the normalised path by a few float ulps.
    pub fn luma_half(&self) -> Plane<f32> {
        let p = &self.data;
        let (w, h) = (p.width / 2, p.height / 2);
        // Per site: v * scale + offset == (v - black) / (white - black), with luma's 0.25 folded in.
        let scale = self.black.map(|b| 0.25 / (self.white - b));
        let offset: [f32; 4] = std::array::from_fn(|s| -self.black[s] * scale[s]);
        let mut out = Plane::new(w, h, 0.0f32);
        out.data
            .par_chunks_mut(w.max(1))
            .enumerate()
            .for_each(|(y, row)| {
                let top = &p.data[2 * y * p.width..][..2 * w];
                let bottom = &p.data[(2 * y + 1) * p.width..][..2 * w];
                for ((o, t), b) in row
                    .iter_mut()
                    .zip(top.as_chunks::<2>().0)
                    .zip(bottom.as_chunks::<2>().0)
                {
                    *o = t[0] as f32 * scale[0]
                        + t[1] as f32 * scale[1]
                        + b[0] as f32 * scale[2]
                        + b[1] as f32 * scale[3]
                        + (offset[0] + offset[1] + offset[2] + offset[3]);
                }
            });
        out
    }
}

/// Linear or display RGB, 16 bits per channel.
pub type Rgb16Image = Plane<[u16; 3]>;
/// Linear RGB in floating point; the working format after demosaic.
pub type RgbF32Image = Plane<[f32; 3]>;

pub mod bayer;
pub mod metrics;
pub mod synth;

#[cfg(test)]
mod tests {
    use super::*;

    /// One grid cell (2 × 2 points), each point's four gains distinct, over a 5 × 3 BGGR mosaic.
    fn cell() -> ShadingMap {
        ShadingMap {
            width: 2,
            height: 2,
            gains: vec![
                [1.0, 2.0, 3.0, 4.0],
                [5.0, 6.0, 7.0, 8.0],
                [9.0, 10.0, 11.0, 12.0],
                [13.0, 14.0, 15.0, 16.0],
            ],
        }
    }

    #[test]
    fn shading_gain_picks_the_channel_of_each_bayer_site() {
        let (m, w, h) = (cell(), 5, 3);
        // BGGR: (0,0) B, (1,0) G on an even row, (0,1) G on an odd row, (1,1) R.
        assert_eq!(m.gain(Cfa::Bggr, 0, 0, w, h), 4.0);
        assert_eq!(m.gain(Cfa::Bggr, 4, 0, w, h), 8.0);
        assert_eq!(m.gain(Cfa::Bggr, 4, 2, w, h), 16.0);
        // Halfway down the left edge: between points 0 and 2.
        assert_eq!(m.gain(Cfa::Bggr, 0, 1, w, h), (3.0 + 11.0) / 2.0);
        // Middle of the cell, an R site would average all four R gains.
        let r = |x, y| m.gain(Cfa::Rggb, x, y, w, h);
        assert_eq!(r(2, 0), (1.0 + 5.0) / 2.0);
    }

    #[test]
    fn shading_apply_multiplies_each_sample_by_its_gain() {
        let m = ShadingMap {
            width: 3,
            height: 3,
            gains: vec![[2.0; 4]; 9],
        };
        let mut p = Plane::from_vec(4, 4, vec![0.25f32; 16]);
        m.apply(&mut p, Cfa::Bggr);
        assert!(p.data.iter().all(|&v| v == 0.5));
    }

    #[test]
    fn raw_luma_half_equals_luma_of_normalized() {
        let (w, h) = (10, 6);
        let data = (0..w * h).map(|i| (i * 37 % 1023) as u16).collect();
        let f = RawFrame {
            data: Plane::from_vec(w, h, data),
            cfa: Cfa::Rggb,
            black: [64.0, 63.5, 65.0, 64.25],
            white: 1023.0,
            exposure_ns: 0,
            iso: 100,
            timestamp_ns: 0,
            color_matrix: [1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0],
            as_shot_neutral: [1.0; 3],
            device: String::new(),
            noise: None,
            focus_position: None,
            ois_on: None,
            exposure_compensation_ev: None,
            metering_point: None,
            face_metering_ev: None,
            predicted_blur_px: None,
            shading: None,
        };
        let (a, b) = (f.luma_half(), bayer::luma_half(&f.normalized()));
        let worst = a
            .data
            .iter()
            .zip(&b.data)
            .map(|(x, y)| (x - y).abs())
            .fold(0.0, f32::max);
        assert!(worst <= 1e-6, "max difference {worst}");
    }

    #[test]
    fn cfa_round_trips_through_dng_pattern() {
        for cfa in [Cfa::Rggb, Cfa::Grbg, Cfa::Gbrg, Cfa::Bggr] {
            assert_eq!(Cfa::from_dng(cfa.to_dng()), Some(cfa));
        }
        assert_eq!(Cfa::from_dng([0, 0, 0, 0]), None);
    }

    #[test]
    fn cfa_channel_reads_the_pattern() {
        assert_eq!(Cfa::Gbrg.channel(0, 0), Channel::G);
        assert_eq!(Cfa::Gbrg.channel(1, 0), Channel::B);
        assert_eq!(Cfa::Gbrg.channel(0, 1), Channel::R);
        assert_eq!(Cfa::Gbrg.channel(3, 3), Channel::G);
    }

    #[test]
    fn rotation_turns_clockwise_and_round_trips() {
        // 2×3 plane:  1 2 3
        //             4 5 6
        let p = Plane::from_vec(3, 2, vec![1, 2, 3, 4, 5, 6]);
        assert_eq!(p.rotated(90), Plane::from_vec(2, 3, vec![4, 1, 5, 2, 6, 3]));
        assert_eq!(
            p.rotated(180),
            Plane::from_vec(3, 2, vec![6, 5, 4, 3, 2, 1])
        );
        assert_eq!(
            p.rotated(270),
            Plane::from_vec(2, 3, vec![3, 6, 2, 5, 1, 4])
        );
        assert_eq!(p.rotated(90).rotated(270), p);
        assert_eq!(p.rotated(0), p);
    }

    #[test]
    fn crop_copies_the_window_unchanged() {
        // 4×3 plane, values = index.
        let p = Plane::from_vec(4, 3, (0..12).collect());
        assert_eq!(
            p.cropped(1, 1, 2, 2),
            Plane::from_vec(2, 2, vec![5, 6, 9, 10])
        );
        assert_eq!(p.cropped(0, 0, 4, 3), p);
    }

    #[test]
    fn normalized_subtracts_black_and_scales_to_white() {
        let f = RawFrame {
            data: Plane::from_vec(2, 1, vec![64, 1023]),
            cfa: Cfa::Rggb,
            black: [64.0; 4],
            white: 1023.0,
            exposure_ns: 0,
            iso: 100,
            timestamp_ns: 0,
            color_matrix: [1., 0., 0., 0., 1., 0., 0., 0., 1.],
            as_shot_neutral: [1.0; 3],
            device: String::new(),
            noise: None,
            focus_position: None,
            ois_on: None,
            exposure_compensation_ev: None,
            metering_point: None,
            face_metering_ev: None,
            predicted_blur_px: None,
            shading: None,
        };
        assert_eq!(f.normalized().data, vec![0.0, 1.0]);
    }
}
