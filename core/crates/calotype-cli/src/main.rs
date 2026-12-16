// SPDX-License-Identifier: Apache-2.0
//! `calotype`: develop, bench and compare RAW bursts on a desktop.

use std::path::PathBuf;

use anyhow::{Context, Result, bail};
use calotype_pipeline::{Aspect, AuxInputs, FaceBox, PixelFormat, Pixels, PortraitLook, Settings};
use clap::{Parser, Subcommand};

mod exposure;

#[derive(Parser)]
#[command(name = "calotype", version, about = "Calotype desktop pipeline")]
struct Cli {
    #[command(subcommand)]
    cmd: Cmd,
}

#[derive(Subcommand)]
enum Cmd {
    /// Develop a burst of DNG frames into one photo.
    Develop {
        /// DNG frames; the first is the alignment reference unless the pipeline picks another.
        #[arg(required = true)]
        inputs: Vec<PathBuf>,
        /// Output image (.png, or .jpg: an Ultra HDR JPEG when the photo has highlights).
        #[arg(short, long)]
        output: PathBuf,
        /// Write the processing record as JSON.
        #[arg(long)]
        record: Option<PathBuf>,
        /// Viewfinder zoom: keep the centre 1/zoom of the photo at its own pixel count.
        #[arg(long, default_value_t = 1.0)]
        zoom: f32,
        /// Crop the photo to this shape, longer side first: 4:3, 16:9 or 1:1 (aspect_crop step).
        #[arg(long, value_parser = parse_aspect)]
        aspect: Option<Aspect>,
        /// Portrait look: blur the background as this f-number would (e.g. 2.8); needs --person-mask.
        #[arg(long, requires = "person_mask")]
        portrait: Option<f32>,
        /// Person mask for --portrait: an image, white = person, upright, any size.
        #[arg(long)]
        person_mask: Option<PathBuf>,
        /// Skin mask, as the phone's segmenter gives it: an image, white = skin, upright, any size
        /// (skin-aware tone and sharpening, #128).
        #[arg(long)]
        skin_mask: Option<PathBuf>,
        /// A face box, x0,y0,x1,y1 as shares of the upright photo; repeat for more faces.
        #[arg(long, value_parser = parse_face)]
        face: Vec<FaceBox>,
    },
    /// What longer or shorter frames would give a real burst, and the exposure rule's choice
    /// (#97, docs/tests/burst-exposure.md).
    Exposure {
        #[arg(required = true)]
        inputs: Vec<PathBuf>,
        /// The hand's motion before the press, deg/s (gyroscope).
        #[arg(long, default_value_t = 2.2)]
        motion: f32,
        /// Optical stabilisation off.
        #[arg(long)]
        no_ois: bool,
    },
    /// Compare two images (same size); prints one line per metric.
    Compare {
        a: PathBuf,
        b: PathBuf,
        /// Comma-separated: psnr, ssim.
        #[arg(long, default_value = "psnr,ssim", value_delimiter = ',')]
        metrics: Vec<String>,
    },
    /// Check a photo's Content Credentials and Ultra HDR gain map (e.g. one pulled from the phone).
    Verify { photo: PathBuf },
    /// Time align (median of three runs) + merge on a synthetic burst (default 12 × 12 MP)
    /// for each backend.
    Bench {
        #[arg(long, default_value_t = 12)]
        frames: usize,
        #[arg(long, default_value_t = 4000)]
        width: usize,
        #[arg(long, default_value_t = 3000)]
        height: usize,
        /// cpu, gpu or all.
        #[arg(long, default_value = "all")]
        backend: String,
    },
}

fn verify(photo: &std::path::Path) -> Result<()> {
    let bytes = std::fs::read(photo).with_context(|| format!("reading {}", photo.display()))?;
    let (state, record) = calotype_c2pa::verify(&bytes)?;
    println!("credentials {state:?}");
    let generative = record.as_ref().map(|r| r["generative"].clone());
    println!("generative {}", generative.unwrap_or_default());
    match calotype_finish::ultra_hdr::gain_map_of(&bytes) {
        Some(gm) => println!("gain map {} bytes", gm.len()),
        None => println!("gain map none"),
    }
    Ok(())
}

fn parse_face(s: &str) -> Result<FaceBox, String> {
    let v: Vec<f32> = s
        .split(',')
        .map(|t| {
            t.trim()
                .parse()
                .map_err(|_| format!("{t:?} is not a number"))
        })
        .collect::<Result<_, _>>()?;
    match v[..] {
        [x0, y0, x1, y1] => Ok(FaceBox {
            x0,
            y0,
            x1,
            y1,
            score: 1.0,
        }),
        _ => Err(format!("{s:?} is not x0,y0,x1,y1")),
    }
}

fn parse_aspect(s: &str) -> Result<Aspect, String> {
    Aspect::parse(s).ok_or_else(|| format!("{s:?} is not a shape like 16:9"))
}

fn main() -> Result<()> {
    match Cli::parse().cmd {
        Cmd::Develop {
            inputs,
            output,
            record,
            zoom,
            aspect,
            portrait,
            person_mask,
            skin_mask,
            face,
        } => develop(
            &inputs,
            &output,
            record.as_deref(),
            zoom,
            aspect,
            portrait,
            AuxInputs {
                person: person_mask.as_deref().map(load_mask).transpose()?,
                skin: skin_mask.as_deref().map(load_mask).transpose()?,
                faces: face,
                ..AuxInputs::default()
            },
        ),
        Cmd::Exposure {
            inputs,
            motion,
            no_ois,
        } => exposure::run(&inputs, motion, !no_ois),
        Cmd::Compare { a, b, metrics } => compare(&a, &b, &metrics),
        Cmd::Verify { photo } => verify(&photo),
        Cmd::Bench {
            frames,
            width,
            height,
            backend,
        } => bench(frames, width, height, &backend),
    }
}

fn develop(
    inputs: &[PathBuf],
    output: &std::path::Path,
    record: Option<&std::path::Path>,
    zoom: f32,
    aspect: Option<Aspect>,
    portrait: Option<f32>,
    aux: AuxInputs,
) -> Result<()> {
    let burst = inputs
        .iter()
        .map(|p| calotype_dng::read_dng(p).with_context(|| format!("reading {}", p.display())))
        .collect::<Result<Vec<_>>>()?;
    let is_jpeg = matches!(
        output
            .extension()
            .and_then(|e| e.to_str())
            .map(str::to_ascii_lowercase)
            .as_deref(),
        Some("jpg" | "jpeg")
    );
    let settings = Settings {
        crop_zoom: zoom,
        aspect,
        portrait: portrait.map(|f_number| PortraitLook { f_number }),
        hdr_gain_map: is_jpeg,
        // A JPEG takes 8 bits, which the last finishing pass writes itself (#93); a PNG keeps 16.
        output: if is_jpeg {
            PixelFormat::Rgb8
        } else {
            PixelFormat::Rgb16
        },
        ..Settings::default()
    };
    let dev = calotype_pipeline::develop(&burst, &aux, &settings)?;
    write_image(&dev.image, output)?;
    // As on the phone (ADR-0034): the SDR JPEG as written, with the gain map added around it.
    if let Some(m) = &dev.gain_map {
        let gm = calotype_finish::ultra_hdr::encode_gain_map(m)?;
        let sdr = std::fs::read(output)?;
        let file = calotype_finish::ultra_hdr::assemble(&sdr, &gm, m.max_log2)
            .context("Ultra HDR container")?;
        std::fs::write(output, &file)?;
        eprintln!(
            "Ultra HDR: gain map {}×{}, up to {:.2}×, +{} bytes ({:.1} %)",
            m.image.width,
            m.image.height,
            m.max_log2.exp2(),
            file.len() - sdr.len(),
            (file.len() - sdr.len()) as f64 / sdr.len() as f64 * 100.0
        );
    }
    if let Some(r) = record {
        std::fs::write(r, serde_json::to_string_pretty(&dev.record)?)
            .with_context(|| format!("writing {}", r.display()))?;
    }
    let total: f64 = dev.record.steps.iter().map(|s| s.duration_ms).sum();
    eprintln!(
        "{} → {} ({}×{}, {} of {} frames merged, {total:.0} ms)",
        inputs.len(),
        output.display(),
        dev.image.width(),
        dev.image.height(),
        dev.record.frames_merged,
        dev.record.frames_captured
    );
    Ok(())
}

fn write_image(img: &Pixels, path: &std::path::Path) -> Result<()> {
    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(str::to_ascii_lowercase);
    let (w, h) = (img.width() as u32, img.height() as u32);
    match ext.as_deref() {
        Some("jpg" | "jpeg") => {
            let bytes = img.to_rgb8_bytes();
            let buf = image::RgbImage::from_raw(w, h, bytes).context("image buffer")?;
            let mut f = std::io::BufWriter::new(std::fs::File::create(path)?);
            image::codecs::jpeg::JpegEncoder::new_with_quality(&mut f, 95).encode_image(&buf)?;
        }
        Some("png") => {
            let img = img
                .as_rgb16()
                .context("a PNG is written from 16-bit pixels")?;
            let data: Vec<u16> = img.data.iter().flat_map(|p| *p).collect();
            let buf = image::ImageBuffer::<image::Rgb<u16>, _>::from_raw(w, h, data)
                .context("image buffer")?;
            buf.save(path)?;
        }
        _ => bail!("output must end in .jpg or .png"),
    }
    Ok(())
}

/// Loads a person mask: the image's luma / 255, so white is person.
fn load_mask(path: &std::path::Path) -> Result<calotype_image::Plane<f32>> {
    let img = image::open(path)
        .with_context(|| format!("reading {}", path.display()))?
        .to_luma8();
    let data = img.pixels().map(|p| f32::from(p.0[0]) / 255.0).collect();
    Ok(calotype_image::Plane::from_vec(
        img.width() as usize,
        img.height() as usize,
        data,
    ))
}

/// Loads an image as 0..=1 luma (Rec. 709 weights on the encoded values).
fn load_luma(path: &std::path::Path) -> Result<calotype_image::Plane<f32>> {
    let img = image::open(path)
        .with_context(|| format!("reading {}", path.display()))?
        .to_rgb32f();
    let (w, h) = (img.width() as usize, img.height() as usize);
    let rgb = calotype_image::Plane::from_vec(w, h, img.pixels().map(|p| p.0).collect());
    Ok(calotype_image::metrics::luma(&rgb))
}

fn compare(a: &std::path::Path, b: &std::path::Path, metrics: &[String]) -> Result<()> {
    let (la, lb) = (load_luma(a)?, load_luma(b)?);
    if (la.width, la.height) != (lb.width, lb.height) {
        bail!(
            "sizes differ: {}x{} vs {}x{}",
            la.width,
            la.height,
            lb.width,
            lb.height
        );
    }
    for m in metrics {
        match m.trim() {
            "psnr" => println!("psnr {:.3}", calotype_image::metrics::psnr(&la, &lb)),
            "ssim" => println!("ssim {:.5}", calotype_image::metrics::ssim(&la, &lb)),
            other => bail!("unknown metric {other:?} (psnr, ssim)"),
        }
    }
    Ok(())
}

fn bench(frames: usize, width: usize, height: usize, which: &str) -> Result<()> {
    use calotype_gpu::Backend;
    use std::time::Instant;
    eprintln!("generating {frames} × {width}×{height} burst…");
    let burst = calotype_image::synth::fast_burst(width, height, frames, 1);
    let lumas: Vec<_> = burst
        .iter()
        .map(calotype_image::RawFrame::luma_half)
        .collect();
    let params = calotype_merge::MergeParams::with_noise([0.002, 0.0004]);
    let mut backends: Vec<Box<dyn Backend>> = Vec::new();
    if matches!(which, "cpu" | "all") {
        backends.push(Box::new(calotype_gpu::CpuBackend));
    }
    if matches!(which, "gpu" | "all") {
        match calotype_gpu::WgpuBackend::new() {
            Ok(g) => backends.push(Box::new(g)),
            Err(e) if which == "gpu" => bail!("no GPU: {e}"),
            Err(e) => eprintln!("GPU skipped: {e}"),
        }
    }
    for b in &backends {
        // Align three times: the first run's time, and the median (the GPU's first run pays
        // for its allocations), with the backend's own split of the last run.
        let mut times = Vec::new();
        let mut run = None;
        for _ in 0..3 {
            let t = Instant::now();
            run = Some(b.align(&lumas, 0, &calotype_align::AlignParams::default()));
            times.push(t.elapsed().as_secs_f64() * 1e3);
        }
        let run = run.expect("three runs");
        let first_ms = times[0];
        times.sort_by(f64::total_cmp);
        let align_ms = times[1];
        let split: Vec<String> = run
            .timings_ms
            .iter()
            .map(|(k, v)| format!("{k} {v:.0}"))
            .collect();
        eprintln!(
            "{}: aligned by {}, first run {first_ms:.0} ms{}{}",
            b.name(),
            run.backend,
            if split.is_empty() { "" } else { "; last run: " },
            split.join(", "),
        );
        let offsets = run.offsets;
        // Merge time includes the sharpness weights (CPU), as in the pipeline's merge step.
        let t = Instant::now();
        let sharp = calotype_merge::sharpness_weights(&lumas, 0, &offsets, &params);
        let sharp_ms = t.elapsed().as_secs_f64() * 1e3;
        let m = b.merge(
            &burst.iter().collect::<Vec<_>>(),
            0,
            &offsets,
            &sharp,
            &params,
        );
        let merge_ms = t.elapsed().as_secs_f64() * 1e3;
        println!(
            "{:<48} align {align_ms:>8.0} ms   merge {merge_ms:>8.0} ms (sharpness weights {sharp_ms:.0} ms)   total {:>8.0} ms   effective frames {:.2}",
            b.name(),
            align_ms + merge_ms,
            m.effective_frames
        );
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn face_box_is_four_shares() {
        let f = parse_face("0.2, 0.3,0.6,0.7").unwrap();
        assert_eq!((f.x0, f.y0, f.x1, f.y1), (0.2, 0.3, 0.6, 0.7));
        assert!(parse_face("0.2,0.3,0.6").is_err());
        assert!(parse_face("a,b,c,d").is_err());
    }
}
