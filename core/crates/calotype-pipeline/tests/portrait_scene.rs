// SPDX-License-Identifier: Apache-2.0
//! The portrait look on a synthetic scene (#78): a textured background, a flat "person"
//! ellipse and four round highlights, developed with and without the look.

use calotype_image::{Cfa, Plane, RawFrame};
use calotype_pipeline::{AuxInputs, PortraitLook, Settings, develop};

const W: usize = 640;
const H: usize = 480;
const CENTRE: (f32, f32) = (320.0, 240.0);
const SEMI: (f32, f32) = (200.0, 170.0);
/// The person is compared this far inside the outline. Look clarity and chroma denoise work on
/// reduced-size planes after encode, so pixels nearer than that differ slightly (measured: the
/// first 100 px or so, on this frame).
const GROW: f32 = -110.0;
/// The bright points, in the background.
const POINTS: [(usize, usize); 4] = [(70, 70), (570, 70), (70, 410), (570, 410)];

/// Inside the person ellipse grown (or, negative, eroded) by `grow` pixels.
fn in_ellipse(x: usize, y: usize, grow: f32) -> bool {
    let dx = (x as f32 - CENTRE.0) / (SEMI.0 + grow);
    let dy = (y as f32 - CENTRE.1) / (SEMI.1 + grow);
    dx * dx + dy * dy <= 1.0
}

/// A grey scene: a soft checker, a flat person, and four round highlights.
fn scene_value(x: usize, y: usize) -> u16 {
    if in_ellipse(x, y, 0.0) {
        return 500;
    }
    // A soft checker, period 16 px: texture without hard edges the demosaic would fringe.
    let tau = std::f32::consts::TAU;
    let t = (x as f32 * tau / 16.0).sin() * (y as f32 * tau / 16.0).sin();
    let mut v = 450.0 + 250.0 * t;
    // Each bright point is a small round highlight, as a lens draws it, rising to near-white.
    for (px, py) in POINTS {
        let d2 = (x as f32 - px as f32).powi(2) + (y as f32 - py as f32).powi(2);
        v = v.max(450.0 + 560.0 * (-d2 / 18.0).exp());
    }
    v as u16
}

fn frame() -> RawFrame {
    let mut data = Plane::new(W, H, 0u16);
    for y in 0..H {
        for x in 0..W {
            data.set(x, y, scene_value(x, y));
        }
    }
    RawFrame {
        data,
        cfa: Cfa::Rggb,
        black: [64.0; 4],
        white: 1023.0,
        exposure_ns: 10_000_000,
        iso: 100,
        timestamp_ns: 0,
        // D65 white (0.9505, 1, 1.089) maps to camera (1, 1, 1): a grey scene is neutral.
        color_matrix: [1.0 / 0.9505, 0., 0., 0., 1., 0., 0., 0., 1.0 / 1.089],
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

fn person_mask() -> Plane<f32> {
    let mut m = Plane::new(W, H, 0.0f32);
    for y in 0..H {
        for x in 0..W {
            if in_ellipse(x, y, 0.0) {
                m.set(x, y, 1.0);
            }
        }
    }
    m
}

fn luma(p: [u16; 3]) -> f32 {
    0.2126 * f32::from(p[0]) + 0.7152 * f32::from(p[1]) + 0.0722 * f32::from(p[2])
}

#[test]
fn synthetic_scene_blurs_background_only() {
    let burst = vec![frame(), frame(), frame()];
    let aux = AuxInputs {
        person: Some(person_mask()),
        ..Default::default()
    };
    let plain = develop(&burst, &aux, &Settings::default()).unwrap();
    let look = Settings {
        portrait: Some(PortraitLook { f_number: 2.8 }),
        ..Settings::default()
    };
    let blurred = develop(&burst, &aux, &look).unwrap();
    assert_eq!(
        blurred
            .record
            .steps
            .iter()
            .find(|s| s.name == "portrait")
            .unwrap()
            .params["applied"],
        true
    );
    let (a, b) = (
        plain.image.as_rgb16().unwrap(),
        blurred.image.as_rgb16().unwrap(),
    );
    assert_eq!((a.width, a.height), (W, H));

    // The person: identical well inside the outline (see GROW).
    let mut checked = 0;
    for y in 0..H {
        for x in 0..W {
            if in_ellipse(x, y, GROW) {
                assert_eq!(
                    a.data[y * W + x],
                    b.data[y * W + x],
                    "person pixel ({x}, {y})"
                );
                checked += 1;
            }
        }
    }
    assert!(checked > 10_000, "only {checked} person pixels compared");

    // The background: horizontal high-frequency energy falls by at least 60 %, measured away
    // from the person's edge, the frame's edge and the bright points.
    let near_point = |x: usize, y: usize| {
        POINTS
            .iter()
            .any(|&(px, py)| x.abs_diff(px) <= 12 && y.abs_diff(py) <= 12)
    };
    let energy = |img: &calotype_image::Rgb16Image| {
        let mut sum = 0.0f64;
        let mut n = 0usize;
        for y in 40..H - 40 {
            for x in 40..W - 41 {
                if in_ellipse(x, y, 64.0) || near_point(x, y) || near_point(x + 1, y) {
                    continue;
                }
                let d = luma(img.data[y * W + x + 1]) - luma(img.data[y * W + x]);
                sum += f64::from(d.abs());
                n += 1;
            }
        }
        sum / n as f64
    };
    let (ea, eb) = (energy(a), energy(b));
    assert!(ea > 0.0 && eb <= 0.4 * ea, "background energy {ea} -> {eb}");

    // Each bright point's neighbourhood stays neutral: no pixel's channels differ by > 5 %.
    for (px, py) in POINTS {
        let mut worst = 1.0f32;
        for y in py - 7..=py + 7 {
            for x in px - 7..=px + 7 {
                let p = b.data[y * W + x].map(|v| f32::from(v).max(1.0));
                let (hi, lo) = (p[0].max(p[1]).max(p[2]), p[0].min(p[1]).min(p[2]));
                worst = worst.max(hi / lo);
            }
        }
        assert!(worst <= 1.05, "point ({px}, {py}) channel ratio {worst}");
    }
}
