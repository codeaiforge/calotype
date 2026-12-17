// SPDX-License-Identifier: Apache-2.0
// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
//! Skin colour (#127, ADR-0050): skin as a constraint on white balance, never a target, and a
//! small chroma lift on skin with hue and lightness kept.

use crate::local::sample;
use crate::{Colour, luma};
use calotype_image::{Plane, Rgb16Image, RgbF32Image};
use rayon::prelude::*;

/// Linear sRGB to CIE XYZ (D65), rows X, Y, Z.
const TO_XYZ: [[f32; 3]; 3] = [
    [0.4124, 0.3576, 0.1805],
    [0.2126, 0.7152, 0.0722],
    [0.0193, 0.1192, 0.9505],
];
const WHITE: [f32; 3] = [0.95047, 1.0, 1.08883];
/// Every 7th pixel is enough for a median.
const STEP: usize = 7;
/// Fewer sure-skin samples than this (or than a tiny image has): no skin to speak of.
const MIN_SAMPLES: usize = 64;

/// Skin hue range in CIELAB (D65), degrees. Broad on purpose: the Monk Skin Tone swatches span
/// 49–89°, real skin about 40–70°, the owner's selfies 44–51°. Outside it, skin is green
/// (above) or magenta/blue (below), which no skin tone is.
pub const HUE_MIN: f32 = 20.0;
pub const HUE_MAX: f32 = 95.0;
/// Below this chroma the hue says nothing (near-grey skin, mixed light): no veto.
pub const HUE_MIN_CHROMA: f32 = 5.0;
/// Share of the way the white balance moves towards putting the skin on the range's edge.
pub const VETO_SHARE: f32 = 0.4;
/// Skin pixels: the mask at or above this.
pub const SKIN_SURE: f32 = 0.8;
/// Preferred skin chroma C* (Zeng & Luo 2011: centre about a* 21, b* 24, C* ≈ 32).
pub const LIFT_TARGET: f32 = 31.0;
/// The most chroma is ever multiplied by on skin; the same cap for every skin tone.
pub const LIFT_MAX: f32 = 1.15;
/// Mask values below this are left alone (the lift there would be under 0.25 %).
pub const LIFT_MIN_SKIN: f32 = 1.0 / 64.0;

/// Linear sRGB (D65) to CIELAB (D65 white).
pub fn lab(p: [f32; 3]) -> [f32; 3] {
    let f = |t: f32| {
        if t > 216.0 / 24389.0 {
            t.cbrt()
        } else {
            (24389.0 / 27.0 * t + 16.0) / 116.0
        }
    };
    let [x, y, z] = std::array::from_fn(|r| {
        f((TO_XYZ[r][0] * p[0] + TO_XYZ[r][1] * p[1] + TO_XYZ[r][2] * p[2]) / WHITE[r])
    });
    [116.0 * y - 16.0, 500.0 * (x - y), 200.0 * (y - z)]
}

/// CIELAB (D65) back to linear sRGB.
fn linear_of(l: [f32; 3]) -> [f32; 3] {
    let fy = (l[0] + 16.0) / 116.0;
    let finv = |t: f32| {
        if t > 6.0 / 29.0 {
            t * t * t
        } else {
            3.0 * (6.0f32 / 29.0).powi(2) * (t - 4.0 / 29.0)
        }
    };
    let xyz = [fy + l[1] / 500.0, fy, fy - l[2] / 200.0];
    let xyz: [f32; 3] = std::array::from_fn(|i| finv(xyz[i]) * WHITE[i]);
    // Inverse of TO_XYZ.
    const M: [[f32; 3]; 3] = [
        [3.2406, -1.5372, -0.4986],
        [-0.9689, 1.8758, 0.0415],
        [0.0557, -0.2040, 1.0570],
    ];
    std::array::from_fn(|r| M[r][0] * xyz[0] + M[r][1] * xyz[1] + M[r][2] * xyz[2])
}

fn median(v: &mut [f32]) -> f32 {
    let mid = v.len() / 2;
    *v.select_nth_unstable_by(mid, f32::total_cmp).1
}

fn decode(c: u16) -> f32 {
    let c = c as f32 / 65535.0;
    if c <= 0.04045 {
        c / 12.92
    } else {
        ((c + 0.055) / 1.055).powf(2.4)
    }
}

/// Median linear sRGB of the sure skin (after `colour`), every 7th pixel; None without any.
pub fn skin_median(img: &RgbF32Image, colour: &Colour, skin: &Plane<f32>) -> Option<[f32; 3]> {
    let (w, h) = (img.width, img.height);
    let found: Vec<[f32; 3]> = img
        .data
        .par_iter()
        .enumerate()
        .step_by(STEP)
        .filter(|(i, _)| sample(skin, i % w, i / w, w, h) >= SKIN_SURE)
        .map(|(_, p)| colour.apply(p))
        .collect();
    (!found.is_empty() && found.len() >= MIN_SAMPLES.min(w * h / STEP)).then(|| {
        std::array::from_fn(|c| median(&mut found.iter().map(|p| p[c]).collect::<Vec<_>>()))
    })
}

/// What the skin says about the white balance.
#[derive(Debug, Clone, PartialEq)]
pub struct Veto {
    pub hue: f32,
    pub chroma: f32,
    /// Output (linear sRGB) gains that move the skin part way back into the range; None when
    /// the skin is inside it or its hue is uncertain.
    pub gains: Option<[f32; 3]>,
}

/// The veto for skin whose median linear sRGB is `median`.
pub fn veto(median: [f32; 3]) -> Veto {
    // Hue and chroma at a mid-grey brightness, so exposure does not change the verdict.
    let m = median.map(|v| v * 0.18 / luma(median).max(1e-6));
    let l = lab(m);
    let (hue, chroma) = (l[2].atan2(l[1]).to_degrees(), l[1].hypot(l[2]));
    let inside = (HUE_MIN..=HUE_MAX).contains(&hue);
    if inside || chroma < HUE_MIN_CHROMA {
        return Veto {
            hue,
            chroma,
            gains: None,
        };
    }
    // The nearer edge, around the circle.
    let off = |edge: f32| ((hue - edge + 540.0) % 360.0 - 180.0).abs();
    let edge = if off(HUE_MAX) < off(HUE_MIN) {
        HUE_MAX
    } else {
        HUE_MIN
    }
    .to_radians();
    let t = linear_of([l[0], chroma * edge.cos(), chroma * edge.sin()]);
    let k: [f32; 3] = std::array::from_fn(|c| (t[c].max(1e-4) / m[c].max(1e-4)).powf(VETO_SHARE));
    let moved = luma(std::array::from_fn(|c| m[c] * k[c]));
    let keep = 0.18 / moved.max(1e-6);
    Veto {
        hue,
        chroma,
        gains: Some(k.map(|v| v * keep)),
    }
}

/// Lifts skin chroma towards [`LIFT_TARGET`] by one factor (from the skin's median chroma, at
/// most [`LIFT_MAX`]), weighted by the mask; lightness and hue stay. Returns (median chroma,
/// factor), or None without sure skin.
pub fn lift(img: &mut Rgb16Image, skin: &Plane<f32>) -> Option<(f32, f32)> {
    let (w, h) = (img.width, img.height);
    static DECODE: std::sync::OnceLock<Vec<f32>> = std::sync::OnceLock::new();
    let lut = DECODE.get_or_init(|| (0..=u16::MAX).map(decode).collect());
    let lin = |p: [u16; 3]| p.map(|c| lut[c as usize]);
    let mut chromas: Vec<f32> = img
        .data
        .par_iter()
        .enumerate()
        .step_by(STEP)
        .filter(|(i, _)| sample(skin, i % w, i / w, w, h) >= SKIN_SURE)
        .map(|(_, &p)| {
            let l = lab(lin(p));
            l[1].hypot(l[2])
        })
        .collect();
    if chromas.is_empty() || chromas.len() < MIN_SAMPLES.min(w * h / STEP) {
        return None;
    }
    let c = median(&mut chromas);
    let f = (LIFT_TARGET / c.max(1e-6)).clamp(1.0, LIFT_MAX);
    if f > 1.0 {
        img.data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            for (x, px) in row.iter_mut().enumerate() {
                let s = sample(skin, x, y, w, h);
                // The mask is a probability, almost never 0: below this the change is < 0.25 %.
                if s < LIFT_MIN_SKIN {
                    continue;
                }
                // Scaled away from the encoded luma, as Cb and Cr would be: on the encoded
                // (roughly perceptual) values this keeps L* and hue within the tests' bounds
                // without a CIELAB round trip per pixel (6× slower on the phone).
                let k = 1.0 + s.min(1.0) * (f - 1.0);
                let p = px.map(|c| c as f32);
                let y = luma(p);
                *px = p.map(|v| (y + k * (v - y)).clamp(0.0, 65535.0).round() as u16);
            }
        });
    }
    Some((c, f))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The Monk Skin Tone Scale's ten swatches (sRGB).
    const MONK: [u32; 10] = [
        0xf6ede4, 0xf3e7db, 0xf7ead0, 0xeadaba, 0xd7bd96, 0xa07e56, 0x825c43, 0x604134, 0x3a312a,
        0x292420,
    ];

    fn linear(hex: u32) -> [f32; 3] {
        [16, 8, 0].map(|s| {
            let c = ((hex >> s) & 0xff) as f32 / 255.0;
            if c <= 0.04045 {
                c / 12.92
            } else {
                ((c + 0.055) / 1.055).powf(2.4)
            }
        })
    }

    fn hue_chroma(l: [f32; 3]) -> (f32, f32) {
        (l[2].atan2(l[1]).to_degrees(), l[1].hypot(l[2]))
    }

    fn srgb16(lin: [f32; 3]) -> [u16; 3] {
        lin.map(|v| (crate::srgb_encode(v) * 65535.0).round() as u16)
    }

    fn back(p: [u16; 3]) -> [f32; 3] {
        p.map(|v| {
            let c = v as f32 / 65535.0;
            if c <= 0.04045 {
                c / 12.92
            } else {
                ((c + 0.055) / 1.055).powf(2.4)
            }
        })
    }

    #[test]
    fn lab_matches_the_reference_values() {
        let w = lab([1.0; 3]);
        assert!(
            (w[0] - 100.0).abs() < 0.05 && w[1].abs() < 0.05 && w[2].abs() < 0.05,
            "{w:?}"
        );
        // Monk 6, computed with the CIE formulas: L 55.1, a 7.8, b 26.7.
        let m = lab(linear(MONK[5]));
        assert!(
            (m[0] - 55.1).abs() < 0.2 && (m[1] - 7.8).abs() < 0.2 && (m[2] - 26.7).abs() < 0.2,
            "{m:?}"
        );
    }

    #[test]
    fn every_skin_tone_keeps_its_white_balance() {
        for hex in MONK {
            assert_eq!(veto(linear(hex)).gains, None, "{hex:06x}");
        }
        // The owner's selfie skin (hue 44–51°).
        assert_eq!(veto(linear(0xc08a70)).gains, None);
    }

    #[test]
    fn green_skin_is_pulled_part_way_back() {
        let green = [0.16, 0.22, 0.10];
        let (h0, _) = hue_chroma(lab(green));
        assert!(h0 > HUE_MAX, "{h0}");
        let k = veto(green).gains.expect("vetoed");
        let fixed = [green[0] * k[0], green[1] * k[1], green[2] * k[2]];
        let (h1, _) = hue_chroma(lab(fixed));
        assert!(h1 < h0 - 5.0 && h1 > HUE_MAX, "part way: {h0} → {h1}");
        assert!(
            (luma(fixed) / luma(green) - 1.0).abs() < 0.01,
            "brightness kept"
        );
        // Blue-magenta skin is pulled the other way.
        let cold = [0.16, 0.14, 0.22];
        let k = veto(cold).gains.expect("vetoed");
        let (hc, _) = hue_chroma(lab([cold[0] * k[0], cold[1] * k[1], cold[2] * k[2]]));
        let (h0, _) = hue_chroma(lab(cold));
        assert!(hc > h0 && hc < HUE_MIN, "{h0} → {hc}");
        // Near-grey skin says nothing.
        assert_eq!(veto([0.18, 0.18, 0.181]).gains, None);
    }

    #[test]
    fn the_lift_is_the_same_rule_for_every_skin_tone() {
        for hex in MONK {
            let lin = linear(hex);
            let mut img = Plane::new(8, 8, srgb16(lin));
            let (c, f) = lift(&mut img, &Plane::new(4, 4, 1.0)).expect("skin");
            let before = lab(back(srgb16(lin)));
            let after = lab(back(img.get(3, 3)));
            let ((h0, c0), (h1, c1)) = (hue_chroma(before), hue_chroma(after));
            assert!((c - c0).abs() < 0.5, "{hex:06x}: median {c} against {c0}");
            assert!((1.0..=LIFT_MAX).contains(&f), "{hex:06x}: factor {f}");
            assert!(
                (f - (LIFT_TARGET / c0).clamp(1.0, LIFT_MAX)).abs() < 0.02,
                "{hex:06x}: one rule"
            );
            assert!((h1 - h0).abs() < 1.5, "{hex:06x}: hue {h0} → {h1}");
            assert!((after[0] - before[0]).abs() < 0.6, "{hex:06x}: lightness");
            assert!(
                c1 >= c0 - 0.1 && c1 <= c0 * LIFT_MAX + 0.6,
                "{hex:06x}: chroma {c0} → {c1}"
            );
        }
    }

    #[test]
    fn off_skin_nothing_changes() {
        let p = srgb16(linear(MONK[6]));
        let mut img = Plane::new(8, 8, p);
        assert_eq!(lift(&mut img, &Plane::new(4, 4, 0.0)), None);
        assert!(img.data.iter().all(|&q| q == p));
    }
}
