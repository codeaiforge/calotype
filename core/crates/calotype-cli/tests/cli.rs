// SPDX-License-Identifier: Apache-2.0
//! End-to-end: a DNG on disk becomes a JPEG and a record through the `calotype` binary.

use std::process::Command;

use calotype_image::{Cfa, Plane, RawFrame};

#[test]
fn develop_writes_jpeg_and_record() {
    let dir = std::env::temp_dir().join(format!("calotype-cli-test-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let (dng, jpg, rec) = (
        dir.join("in.dng"),
        dir.join("out.jpg"),
        dir.join("out.json"),
    );

    // A horizontal ramp, so the output is not trivially flat.
    let (w, h) = (64, 48);
    let data = (0..w * h)
        .map(|i| 64 + ((i % w) * 900 / w) as u16)
        .collect();
    let frame = RawFrame {
        data: Plane::from_vec(w, h, data),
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
    };
    calotype_dng::write_dng(&dng, &frame).unwrap();

    let status = Command::new(env!("CARGO_BIN_EXE_calotype"))
        .args([
            "develop",
            dng.to_str().unwrap(),
            "-o",
            jpg.to_str().unwrap(),
            "--record",
            rec.to_str().unwrap(),
        ])
        .status()
        .unwrap();
    assert!(status.success());
    assert_eq!(
        &std::fs::read(&jpg).unwrap()[..2],
        &[0xFF, 0xD8],
        "not a JPEG"
    );
    let record: serde_json::Value = serde_json::from_slice(&std::fs::read(&rec).unwrap()).unwrap();
    assert_eq!(record["generative"], false);
    assert_eq!(record["device"], "Test Cam");
    std::fs::remove_dir_all(&dir).ok();
}
