// SPDX-License-Identifier: Apache-2.0
//! The finishing chain on a 12 MP frame, step by step (#93): one dark synthetic frame (so local
//! tone mapping applies), a skin mask with a face (so the mask-guided paths run), turned 90°.
//! Prints each step's median over the runs from the ProcessingRecord, and a hash of the developed
//! pixels so a change to the chain can be checked to leave the output identical.
//!
//! `cargo bench -p calotype-pipeline --bench finish [-- runs]`; RAYON_NUM_THREADS=8 is closer to
//! the phone's core count.

use calotype_image::Plane;
use calotype_pipeline::{
    AuxInputs, BackendChoice, FaceBox, PixelFormat, Pixels, Settings, develop,
};
use rayon::prelude::*;

fn main() {
    let runs: usize = std::env::args()
        .skip(1)
        .find_map(|a| a.parse().ok())
        .unwrap_or(7);
    let mut frame = calotype_image::synth::fast_burst(4000, 3000, 1, 1).remove(0);
    // A window and a dim room: the top rows bright, the rest in shadow that needs lifting.
    frame
        .data
        .data
        .iter_mut()
        .skip(4000 * 500)
        .for_each(|v| *v = 64 + (*v - 64) / 12);
    let mut skin = Plane::new(256, 192, 0.0f32);
    skin.data[256 * 40..256 * 100].fill(0.95);
    let aux = AuxInputs {
        skin: Some(skin),
        faces: vec![FaceBox {
            x0: 0.2,
            y0: 0.25,
            x1: 0.7,
            y1: 0.5,
            score: 0.9,
        }],
        ..Default::default()
    };
    let rgb16 = std::env::var_os("CALOTYPE_RGB16").is_some();
    let settings = Settings {
        backend: BackendChoice::Cpu,
        rotation_degrees: 90,
        // As the app develops: CALOTYPE_ROTATE_PIXELS=1 turns the pixels instead.
        exif_orientation: std::env::var_os("CALOTYPE_ROTATE_PIXELS").is_none(),
        // As the app develops: CALOTYPE_NO_HDR=1 leaves the gain map out (#110).
        hdr_gain_map: std::env::var_os("CALOTYPE_NO_HDR").is_none(),
        // As the app develops (the 8-bit RGBA the platform's JPEG encoder takes):
        // CALOTYPE_RGB16=1 keeps 16 bits, as before #93's finishing rework, and also times the
        // conversion to 8-bit RGBA the app's "jpeg" step then made.
        output: if rgb16 {
            PixelFormat::Rgb16
        } else {
            PixelFormat::Rgba8
        },
        ..Settings::default()
    };
    let mut times: Vec<(String, Vec<f64>)> = Vec::new();
    let mut hash = 0;
    for run in 0..runs {
        let d = develop(std::slice::from_ref(&frame), &aux, &settings).expect("develop");
        if run == 0 {
            let encode = d.record.steps.iter().find(|s| s.name == "encode");
            println!(
                "encode applies {}",
                encode.map_or("?".into(), |s| s.params["applies"].to_string())
            );
            if let Some(m) = &d.gain_map {
                // What the Ultra HDR container adds to the photo's JPEG (#110).
                let rgb = d.image.to_rgb8_bytes();
                let mut sdr = Vec::new();
                image::codecs::jpeg::JpegEncoder::new_with_quality(&mut sdr, 95)
                    .encode(
                        &rgb,
                        d.image.width() as u32,
                        d.image.height() as u32,
                        image::ExtendedColorType::Rgb8,
                    )
                    .expect("jpeg");
                let t = std::time::Instant::now();
                let gm = calotype_finish::ultra_hdr::encode_gain_map(m).expect("gain map");
                let file =
                    calotype_finish::ultra_hdr::assemble(&sdr, &gm, m.max_log2).expect("ultra hdr");
                println!(
                    "ultra hdr: gain map {}x{}, up to {:.2}x, container {:.1} ms, +{} bytes on {} ({:.2} %)",
                    m.image.width,
                    m.image.height,
                    m.max_log2.exp2(),
                    t.elapsed().as_secs_f64() * 1e3,
                    file.len() - sdr.len(),
                    sdr.len(),
                    (file.len() - sdr.len()) as f64 / sdr.len() as f64 * 100.0
                );
            }
        }
        for s in &d.record.steps {
            match times.iter_mut().find(|(n, _)| *n == s.name) {
                Some((_, v)) => v.push(s.duration_ms),
                None => times.push((s.name.clone(), vec![s.duration_ms])),
            }
        }
        if let Some(img) = d.image.as_rgb16() {
            // What the app's "jpeg" step did before the finishing pass wrote 8 bits itself.
            let t = std::time::Instant::now();
            let rgba: Vec<[u8; 4]> = img
                .data
                .par_iter()
                .map(|p| [(p[0] >> 8) as u8, (p[1] >> 8) as u8, (p[2] >> 8) as u8, 255])
                .collect();
            std::hint::black_box(rgba);
            let ms = t.elapsed().as_secs_f64() * 1e3;
            match times.iter_mut().find(|(n, _)| n == "(to_rgba8)") {
                Some((_, v)) => v.push(ms),
                None => times.push(("(to_rgba8)".into(), vec![ms])),
            }
        }
        // FNV-1a over the pixels: 16-bit values, or 8-bit ones.
        let fnv = |h: u64, v: u64| (h ^ v).wrapping_mul(0x100_0000_01b3);
        let seed = 0xcbf2_9ce4_8422_2325u64;
        hash = match &d.image {
            Pixels::Rgb16(p) => p.data.iter().flatten().fold(seed, |h, &v| fnv(h, v.into())),
            Pixels::Rgb8(p) => p.data.iter().flatten().fold(seed, |h, &v| fnv(h, v.into())),
            Pixels::Rgba8(p) => p.data.iter().flatten().fold(seed, |h, &v| fnv(h, v.into())),
        };
    }
    // The fastest run is the least disturbed by other work on the machine; the median is shown too.
    let (mut fastest, mut middle) = (0.0, 0.0);
    for (name, v) in &mut times {
        v.sort_by(f64::total_cmp);
        let (lo, mid) = (v[0], v[v.len() / 2]);
        (fastest, middle) = (fastest + lo, middle + mid);
        println!("{name:>20} {lo:8.1} ms  (median {mid:.1})");
    }
    println!(
        "{:>20} {fastest:8.1} ms  (median {middle:.1}; {runs} runs)",
        "total"
    );
    println!("pixels fnv1a {hash:016x}");
}
