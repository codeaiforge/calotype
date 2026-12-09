// SPDX-License-Identifier: Apache-2.0
//! Golden tests: synthetic bursts → calotype develop → compared with testdata/golden/<scene>.png.
//!
//! Bursts are generated from a fixed seed (ADR-0013 #5). Pass threshold: SSIM ≥ 0.98 on luma.
//! Regenerate deliberately with `tools/scripts/golden-update.sh` (sets CALOTYPE_UPDATE_GOLDENS=1)
//! and review the image diff like code.

use std::path::{Path, PathBuf};
use std::process::Command;

use calotype_image::Cfa;
use calotype_image::synth::{self, BurstSpec, Chart, Scene, Waves};

const MIN_SSIM: f32 = 0.98;

fn golden_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../testdata/golden")
}

fn spec(seed: u64, moving_square: bool) -> BurstSpec {
    BurstSpec {
        width: 320,
        height: 240,
        frames: 8,
        cfa: Cfa::Gbrg,
        max_shift: 5.0,
        exposure: 0.25,
        noise: [0.002, 0.0002],
        seed,
        moving_square,
    }
}

/// Writes the burst as DNGs and runs the real `calotype develop` binary on them.
fn develop(scene_name: &str, scene: &dyn Scene, spec: &BurstSpec) -> PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "calotype-golden-{scene_name}-{}",
        std::process::id()
    ));
    std::fs::create_dir_all(&dir).unwrap();
    let (frames, _) = synth::burst(scene, spec);
    let mut args = vec!["develop".to_string()];
    for (i, f) in frames.iter().enumerate() {
        let p = dir.join(format!("{i:02}.dng"));
        calotype_dng::write_dng(&p, f).unwrap();
        args.push(p.to_string_lossy().into_owned());
    }
    let out = dir.join("out.png");
    args.extend(["-o".into(), out.to_string_lossy().into_owned()]);
    let st = Command::new(env!("CARGO_BIN_EXE_calotype"))
        .args(&args)
        .status()
        .unwrap();
    assert!(st.success(), "calotype develop failed for {scene_name}");
    out
}

fn check(scene_name: &str, scene: &dyn Scene, spec: BurstSpec) {
    let out = develop(scene_name, scene, &spec);
    let golden = golden_dir().join(format!("{scene_name}.png"));
    if std::env::var_os("CALOTYPE_UPDATE_GOLDENS").is_some() {
        // Goldens are 8-bit: small in git, and SSIM on luma does not need more.
        image::open(&out).unwrap().to_rgb8().save(&golden).unwrap();
        eprintln!("updated {}", golden.display());
        return;
    }
    assert!(
        golden.exists(),
        "missing golden {}; run tools/scripts/golden-update.sh",
        golden.display()
    );
    let o = Command::new(env!("CARGO_BIN_EXE_calotype"))
        .args([
            "compare",
            out.to_str().unwrap(),
            golden.to_str().unwrap(),
            "--metrics",
            "ssim",
        ])
        .output()
        .unwrap();
    assert!(o.status.success(), "{}", String::from_utf8_lossy(&o.stderr));
    let ssim: f32 = String::from_utf8_lossy(&o.stdout)
        .trim()
        .trim_start_matches("ssim ")
        .parse()
        .unwrap();
    eprintln!("{scene_name}: ssim {ssim:.5}");
    assert!(
        ssim >= MIN_SSIM,
        "{scene_name}: SSIM {ssim:.4} < {MIN_SSIM}"
    );
    std::fs::remove_dir_all(out.parent().unwrap()).ok();
}

#[test]
fn golden_chart() {
    check(
        "chart",
        &Chart {
            width: 320.0,
            height: 240.0,
        },
        spec(11, false),
    );
}

#[test]
fn golden_motion() {
    check("motion", &Waves::new(21), spec(22, true));
}
