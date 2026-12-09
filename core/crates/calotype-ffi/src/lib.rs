// SPDX-License-Identifier: Apache-2.0
//! UniFFI bindings for Android (ADR-0003, ADR-0005).
//!
//! RAW frames cross from Kotlin as `HardwareBuffer`s: a JNI function turns each into a native
//! `AHardwareBuffer` handle (no copy of the pixels through the JVM), and [`ingest_hardware_buffers`]
//! locks each buffer and copies it into Rust memory for [`CopiedFrames::develop`]. Control data (metadata, results) goes through UniFFI.

uniffi::setup_scaffolding!();

use calotype_image::{Cfa, Plane, RawFrame};
use calotype_pipeline::{AuxInputs, Settings};

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("invalid input: {msg}")]
    InvalidInput { msg: String },
    #[error("buffer: {msg}")]
    Buffer { msg: String },
    #[error("develop failed: {msg}")]
    Develop { msg: String },
}

fn invalid(msg: impl Into<String>) -> FfiError {
    FfiError::InvalidInput { msg: msg.into() }
}

/// Pipeline version, as written into every processing record.
#[uniffi::export]
pub fn version() -> String {
    calotype_pipeline::pipeline_version()
}

/// Which compute backend the pipeline will use on this device, and why.
#[derive(Debug, Clone, uniffi::Record)]
pub struct GpuReport {
    pub backend: String,
    pub adapter: Option<String>,
    pub self_test_passed: bool,
    pub max_rel_error: Option<f32>,
    pub reason: Option<String>,
}

/// Runs the GPU self-test on first call (ADR-0004).
#[uniffi::export]
pub fn capabilities() -> GpuReport {
    let r = calotype_pipeline::gpu_report();
    GpuReport {
        backend: r.backend.clone(),
        adapter: r.adapter.clone(),
        self_test_passed: r.self_test_passed,
        max_rel_error: r.max_rel_error,
        reason: r.reason.clone(),
    }
}

/// Camera2 metadata for one RAW frame (CameraCharacteristics + its CaptureResult).
#[derive(Debug, Clone, uniffi::Record)]
pub struct FrameMeta {
    pub width: u32,
    pub height: u32,
    /// "RGGB", "GRBG", "GBRG" or "BGGR" (SENSOR_INFO_COLOR_FILTER_ARRANGEMENT).
    pub cfa: String,
    /// Per 2×2 site, in row-major quad order (SENSOR_DYNAMIC_BLACK_LEVEL).
    pub black: Vec<f32>,
    pub white: f32,
    pub exposure_ns: u64,
    pub iso: u32,
    pub timestamp_ns: u64,
    /// XYZ (D65) → camera, row-major 3×3 (SENSOR_COLOR_TRANSFORM for the D65 illuminant).
    pub color_matrix: Vec<f32>,
    /// SENSOR_NEUTRAL_COLOR_POINT.
    pub as_shot_neutral: Vec<f32>,
    /// SENSOR_NOISE_PROFILE averaged over the planes as (scale, offset), if known.
    pub noise: Option<Vec<f32>>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DevelopResult {
    pub width: u32,
    pub height: u32,
    /// sRGB JPEG, quality 95.
    pub jpeg: Vec<u8>,
    /// The ProcessingRecord as JSON (ADR-0008, ADR-0010).
    pub record_json: String,
}

/// Builds a [`RawFrame`] from metadata and the frame's samples (row-major, no padding).
fn frame_from_parts(meta: &FrameMeta, data: Vec<u16>, device: &str) -> Result<RawFrame, FfiError> {
    let (w, h) = (meta.width as usize, meta.height as usize);
    if data.len() != w * h {
        return Err(invalid(format!(
            "{} samples for a {w}x{h} frame",
            data.len()
        )));
    }
    let cfa = match meta.cfa.as_str() {
        "RGGB" => Cfa::Rggb,
        "GRBG" => Cfa::Grbg,
        "GBRG" => Cfa::Gbrg,
        "BGGR" => Cfa::Bggr,
        other => return Err(invalid(format!("unsupported CFA {other:?}"))),
    };
    let arr = |v: &[f32], n: usize, what: &str| -> Result<Vec<f32>, FfiError> {
        if v.len() == n {
            Ok(v.to_vec())
        } else {
            Err(invalid(format!("{what}: {} values, expected {n}", v.len())))
        }
    };
    let black = arr(&meta.black, 4, "black")?;
    let cm = arr(&meta.color_matrix, 9, "color_matrix")?;
    let neutral = arr(&meta.as_shot_neutral, 3, "as_shot_neutral")?;
    let noise = match &meta.noise {
        Some(n) => Some(arr(n, 2, "noise")?),
        None => None,
    };
    Ok(RawFrame {
        data: Plane::from_vec(w, h, data),
        cfa,
        black: std::array::from_fn(|i| black[i]),
        white: meta.white,
        exposure_ns: meta.exposure_ns,
        iso: meta.iso,
        timestamp_ns: meta.timestamp_ns,
        color_matrix: std::array::from_fn(|i| cm[i]),
        as_shot_neutral: std::array::from_fn(|i| neutral[i]),
        device: device.to_string(),
        noise: noise.map(|n| [n[0], n[1]]),
    })
}

/// Develops already-built frames and encodes the result; shared by the Android entry point and tests.
fn develop_frames(burst: &[RawFrame], rotation_degrees: u16) -> Result<DevelopResult, FfiError> {
    let settings = Settings {
        rotation_degrees,
        ..Settings::default()
    };
    let dev = calotype_pipeline::develop(burst, &AuxInputs::default(), &settings)
        .map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    let (w, h) = (dev.image.width as u32, dev.image.height as u32);
    let rgb8: Vec<u8> = dev
        .image
        .data
        .iter()
        .flat_map(|p| p.map(|v| (v >> 8) as u8))
        .collect();
    let buf = image::RgbImage::from_raw(w, h, rgb8).ok_or_else(|| FfiError::Develop {
        msg: "image buffer".into(),
    })?;
    let mut jpeg = Vec::new();
    image::codecs::jpeg::JpegEncoder::new_with_quality(&mut jpeg, 95)
        .encode_image(&buf)
        .map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    let record_json =
        serde_json::to_string(&dev.record).map_err(|e| FfiError::Develop { msg: e.to_string() })?;
    Ok(DevelopResult {
        width: w,
        height: h,
        jpeg,
        record_json,
    })
}

/// RAW frames copied out of their HardwareBuffers into Rust memory, ready to develop. Copying
/// first lets the camera have its buffers back within a few hundred milliseconds instead of
/// waiting for the whole develop.
#[derive(uniffi::Object)]
pub struct CopiedFrames {
    frames: Vec<RawFrame>,
}

#[uniffi::export]
impl CopiedFrames {
    pub fn count(&self) -> u32 {
        self.frames.len() as u32
    }

    /// Aligns, merges and finishes the frames into a JPEG plus its processing record, rotated
    /// clockwise by `rotation_degrees` to be upright.
    pub fn develop(&self, rotation_degrees: u16) -> Result<DevelopResult, FfiError> {
        develop_frames(&self.frames, rotation_degrees)
    }
}

/// Copies RAW frames handed over as `AHardwareBuffer` handles (from `HardwareBuffers.use` in
/// Kotlin). The caller keeps ownership of the handles and may close the images afterwards.
#[uniffi::export]
pub fn ingest_hardware_buffers(
    handles: Vec<u64>,
    metas: Vec<FrameMeta>,
    device: String,
) -> Result<std::sync::Arc<CopiedFrames>, FfiError> {
    if handles.is_empty() || handles.len() != metas.len() {
        return Err(invalid(format!(
            "{} buffers, {} metadata entries",
            handles.len(),
            metas.len()
        )));
    }
    let frames = handles
        .iter()
        .zip(&metas)
        .map(|(&h, m)| frame_from_parts(m, hwbuf::read_raw16(h, m.width, m.height)?, &device))
        .collect::<Result<Vec<_>, _>>()?;
    Ok(std::sync::Arc::new(CopiedFrames { frames }))
}

/// Releases a handle from `HardwareBuffers.acquire`.
#[uniffi::export]
pub fn release_hardware_buffer(handle: u64) {
    hwbuf::release(handle);
}

#[cfg(target_os = "android")]
mod hwbuf {
    use super::FfiError;
    use ndk_sys::{AHardwareBuffer, AHardwareBuffer_Desc};

    /// RAW16 / RAW_SENSOR (HAL_PIXEL_FORMAT_RAW16).
    const FORMAT_RAW16: u32 = 0x20;

    fn err(msg: impl Into<String>) -> FfiError {
        FfiError::Buffer { msg: msg.into() }
    }

    /// Copies a locked RAW16 buffer into a row-major Vec without stride padding.
    pub fn read_raw16(handle: u64, width: u32, height: u32) -> Result<Vec<u16>, FfiError> {
        let hb = handle as usize as *mut AHardwareBuffer;
        if hb.is_null() {
            return Err(err("null buffer handle"));
        }
        let mut desc: AHardwareBuffer_Desc = AHardwareBuffer_Desc {
            width: 0,
            height: 0,
            layers: 0,
            format: 0,
            usage: 0,
            stride: 0,
            rfu0: 0,
            rfu1: 0,
        };
        // SAFETY: `hb` is a handle acquired by `nativeAcquire` and not yet released (the Kotlin
        // wrapper releases only after this call returns); `desc` is a valid out-parameter.
        unsafe { ndk_sys::AHardwareBuffer_describe(hb, &mut desc) };
        if desc.format != FORMAT_RAW16 || desc.width != width || desc.height != height {
            return Err(err(format!(
                "buffer is format 0x{:x} {}x{}, expected RAW16 {width}x{height}",
                desc.format, desc.width, desc.height
            )));
        }
        let mut ptr: *mut std::ffi::c_void = std::ptr::null_mut();
        let usage = ndk_sys::AHardwareBuffer_UsageFlags::AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN.0;
        // SAFETY: same live handle; fence -1 means no fence; a null rect locks the whole buffer;
        // `ptr` receives the mapping, valid until the matching unlock below.
        let rc =
            unsafe { ndk_sys::AHardwareBuffer_lock(hb, usage, -1, std::ptr::null(), &mut ptr) };
        if rc != 0 || ptr.is_null() {
            return Err(err(format!("lock failed ({rc})")));
        }
        let (w, h, stride) = (width as usize, height as usize, desc.stride as usize);
        let mut out = Vec::with_capacity(w * h);
        for y in 0..h {
            // SAFETY: the locked RAW16 mapping holds `height` rows of `stride` u16 samples, and
            // `stride >= width` for a valid buffer, so each row slice is in bounds and aligned.
            let row = unsafe { std::slice::from_raw_parts((ptr as *const u16).add(y * stride), w) };
            out.extend_from_slice(row);
        }
        // SAFETY: unlocks the lock taken above on the same live handle; no fence requested.
        let rc = unsafe { ndk_sys::AHardwareBuffer_unlock(hb, std::ptr::null_mut()) };
        if rc != 0 {
            return Err(err(format!("unlock failed ({rc})")));
        }
        Ok(out)
    }

    pub fn release(handle: u64) {
        let hb = handle as usize as *mut AHardwareBuffer;
        if !hb.is_null() {
            // SAFETY: releases the reference taken by `nativeAcquire`; the handle is not used after.
            unsafe { ndk_sys::AHardwareBuffer_release(hb) };
        }
    }

    /// JNI: `HardwareBuffers.nativeAcquire(HardwareBuffer): Long` in shared/native. Takes a
    /// reference to the buffer behind a Java `HardwareBuffer`, without copying its memory.
    ///
    /// # Safety
    /// Called by the JVM with a valid `JNIEnv` and a non-null `android.hardware.HardwareBuffer`.
    #[unsafe(no_mangle)]
    pub unsafe extern "system" fn Java_com_codeaiforge_calotype_shared_nativebridge_HardwareBuffers_nativeAcquire(
        env: *mut jni_sys::JNIEnv,
        _class: jni_sys::jclass,
        buffer: jni_sys::jobject,
    ) -> i64 {
        // SAFETY: `env` and `buffer` come from the JVM for this call (see # Safety). The returned
        // pointer is borrowed from the Java object, so we take our own reference before returning.
        unsafe {
            let hb = ndk_sys::AHardwareBuffer_fromHardwareBuffer(env, buffer);
            if hb.is_null() {
                return 0;
            }
            ndk_sys::AHardwareBuffer_acquire(hb);
            hb as usize as i64
        }
    }
}

#[cfg(not(target_os = "android"))]
mod hwbuf {
    use super::FfiError;

    pub fn read_raw16(_handle: u64, _width: u32, _height: u32) -> Result<Vec<u16>, FfiError> {
        Err(FfiError::Buffer {
            msg: "HardwareBuffer is only available on Android".into(),
        })
    }

    pub fn release(_handle: u64) {}
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::synth::{self, BurstSpec, Waves};

    fn meta(f: &RawFrame) -> FrameMeta {
        FrameMeta {
            width: f.data.width as u32,
            height: f.data.height as u32,
            cfa: "RGGB".into(),
            black: f.black.to_vec(),
            white: f.white,
            exposure_ns: f.exposure_ns,
            iso: f.iso,
            timestamp_ns: f.timestamp_ns,
            color_matrix: f.color_matrix.to_vec(),
            as_shot_neutral: f.as_shot_neutral.to_vec(),
            noise: f.noise.map(|n| n.to_vec()),
        }
    }

    #[test]
    fn metadata_and_samples_rebuild_the_frame() {
        let spec = BurstSpec {
            width: 64,
            height: 48,
            frames: 1,
            cfa: Cfa::Rggb,
            max_shift: 0.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 1,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(1), &spec);
        let f = &frames[0];
        let g = frame_from_parts(&meta(f), f.data.data.clone(), "Test").unwrap();
        assert_eq!(g.data, f.data);
        assert_eq!(g.cfa, f.cfa);
        assert_eq!(g.noise, f.noise);
    }

    #[test]
    fn rejects_inconsistent_input() {
        let spec = BurstSpec {
            width: 8,
            height: 8,
            frames: 1,
            cfa: Cfa::Rggb,
            max_shift: 0.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 1,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(1), &spec);
        let mut m = meta(&frames[0]);
        assert!(frame_from_parts(&m, vec![0; 10], "x").is_err());
        m.cfa = "XYZW".into();
        assert!(frame_from_parts(&m, frames[0].data.data.clone(), "x").is_err());
        assert!(matches!(
            ingest_hardware_buffers(vec![], vec![], "x".into()),
            Err(FfiError::InvalidInput { .. })
        ));
    }

    #[test]
    fn develops_to_a_jpeg_and_a_non_generative_record() {
        let spec = BurstSpec {
            width: 96,
            height: 64,
            frames: 3,
            cfa: Cfa::Rggb,
            max_shift: 2.0,
            exposure: 0.5,
            noise: [0.002, 0.0004],
            seed: 3,
            moving_square: false,
        };
        let (frames, _) = synth::burst(&Waves::new(2), &spec);
        let r = develop_frames(&frames, 90).unwrap();
        assert_eq!(&r.jpeg[..2], &[0xFF, 0xD8]);
        assert_eq!((r.width, r.height), (64, 96), "rotated to portrait");
        let rec: serde_json::Value = serde_json::from_str(&r.record_json).unwrap();
        assert_eq!(rec["generative"], false);
        assert_eq!(rec["frames_merged"], 3);
    }
}
