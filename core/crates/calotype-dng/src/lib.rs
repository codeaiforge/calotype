// SPDX-License-Identifier: Apache-2.0
//! Reads and writes the DNG subset Android's `DngCreator` produces:
//! uncompressed 16-bit CFA data in strips, in IFD0 or in a SubIFD.
//!
//! ponytail: a hand-rolled TIFF parser (~200 lines) instead of a raw-decoding crate.
//! The mature one (rawloader) is LGPL, which deny.toml rejects. Compressed (lossless JPEG)
//! DNGs from desktop converters are refused with a clear error; add a decoder when needed.

use std::path::Path;

use calotype_image::{Cfa, Plane, RawFrame, ShadingMap};

#[derive(Debug, thiserror::Error)]
pub enum DngError {
    #[error("i/o: {0}")]
    Io(#[from] std::io::Error),
    #[error("not a TIFF/DNG file")]
    NotTiff,
    #[error("truncated or corrupt file at offset {0}")]
    Corrupt(usize),
    #[error("missing tag {0}")]
    MissingTag(&'static str),
    #[error("unsupported: {0}")]
    Unsupported(String),
}

type Result<T> = std::result::Result<T, DngError>;

mod tag {
    pub const NEW_SUBFILE_TYPE: u16 = 254;
    pub const WIDTH: u16 = 256;
    pub const HEIGHT: u16 = 257;
    pub const BITS_PER_SAMPLE: u16 = 258;
    pub const COMPRESSION: u16 = 259;
    pub const PHOTOMETRIC: u16 = 262;
    pub const MAKE: u16 = 271;
    pub const MODEL: u16 = 272;
    pub const STRIP_OFFSETS: u16 = 273;
    pub const SAMPLES_PER_PIXEL: u16 = 277;
    pub const ROWS_PER_STRIP: u16 = 278;
    pub const STRIP_BYTE_COUNTS: u16 = 279;
    pub const SUB_IFDS: u16 = 330;
    pub const CFA_REPEAT_DIM: u16 = 33421;
    pub const CFA_PATTERN: u16 = 33422;
    pub const EXPOSURE_TIME: u16 = 33434;
    pub const EXIF_IFD: u16 = 34665;
    pub const ISO: u16 = 34855;
    pub const DNG_VERSION: u16 = 50706;
    pub const UNIQUE_CAMERA_MODEL: u16 = 50708;
    pub const BLACK_LEVEL_REPEAT_DIM: u16 = 50713;
    pub const BLACK_LEVEL: u16 = 50714;
    pub const WHITE_LEVEL: u16 = 50717;
    pub const COLOR_MATRIX_1: u16 = 50721;
    pub const COLOR_MATRIX_2: u16 = 50722;
    pub const AS_SHOT_NEUTRAL: u16 = 50728;
    pub const ILLUMINANT_1: u16 = 50778;
    pub const ILLUMINANT_2: u16 = 50779;
    pub const OPCODE_LIST_2: u16 = 51009;
    pub const NOISE_PROFILE: u16 = 51041;
}

const PHOTOMETRIC_CFA: u64 = 32803;
const ILLUMINANT_D65: u64 = 21;

#[derive(Clone, Debug)]
struct Entry {
    tag: u16,
    typ: u16,
    count: usize,
    /// Offset of the value bytes within the file.
    at: usize,
}

struct Tiff<'a> {
    b: &'a [u8],
    le: bool,
}

impl<'a> Tiff<'a> {
    fn bytes(&self, at: usize, n: usize) -> Result<&'a [u8]> {
        self.b
            .get(at..at.checked_add(n).ok_or(DngError::Corrupt(at))?)
            .ok_or(DngError::Corrupt(at))
    }
    fn u16(&self, at: usize) -> Result<u16> {
        let s: [u8; 2] = self.bytes(at, 2)?.try_into().unwrap();
        Ok(if self.le {
            u16::from_le_bytes(s)
        } else {
            u16::from_be_bytes(s)
        })
    }
    fn u64(&self, at: usize) -> Result<u64> {
        let s: [u8; 8] = self.bytes(at, 8)?.try_into().unwrap();
        Ok(if self.le {
            u64::from_le_bytes(s)
        } else {
            u64::from_be_bytes(s)
        })
    }
    fn u32(&self, at: usize) -> Result<u32> {
        let s: [u8; 4] = self.bytes(at, 4)?.try_into().unwrap();
        Ok(if self.le {
            u32::from_le_bytes(s)
        } else {
            u32::from_be_bytes(s)
        })
    }

    fn ifd(&self, off: usize) -> Result<Vec<Entry>> {
        let n = self.u16(off)? as usize;
        (0..n)
            .map(|i| {
                let e = off + 2 + 12 * i;
                let typ = self.u16(e + 2)?;
                let count = self.u32(e + 4)? as usize;
                let size = type_size(typ)
                    .checked_mul(count)
                    .ok_or(DngError::Corrupt(e))?;
                let at = if size <= 4 {
                    e + 8
                } else {
                    self.u32(e + 8)? as usize
                };
                Ok(Entry {
                    tag: self.u16(e)?,
                    typ,
                    count,
                    at,
                })
            })
            .collect()
    }

    /// All values of an entry as f64 (integers and rationals).
    fn nums(&self, e: &Entry) -> Result<Vec<f64>> {
        (0..e.count)
            .map(|i| {
                Ok(match e.typ {
                    1 | 7 => self.bytes(e.at + i, 1)?[0] as f64,
                    6 => self.bytes(e.at + i, 1)?[0] as i8 as f64,
                    3 => self.u16(e.at + 2 * i)? as f64,
                    8 => self.u16(e.at + 2 * i)? as i16 as f64,
                    4 | 13 => self.u32(e.at + 4 * i)? as f64,
                    9 => self.u32(e.at + 4 * i)? as i32 as f64,
                    5 => {
                        self.u32(e.at + 8 * i)? as f64 / nonzero(self.u32(e.at + 8 * i + 4)? as f64)
                    }
                    10 => {
                        self.u32(e.at + 8 * i)? as i32 as f64
                            / nonzero(self.u32(e.at + 8 * i + 4)? as i32 as f64)
                    }
                    11 => f32::from_bits(self.u32(e.at + 4 * i)?) as f64,
                    12 => f64::from_bits(self.u64(e.at + 8 * i)?),
                    t => {
                        return Err(DngError::Unsupported(format!(
                            "TIFF type {t} in tag {}",
                            e.tag
                        )));
                    }
                })
            })
            .collect()
    }

    fn ascii(&self, e: &Entry) -> Result<String> {
        let s = self.bytes(e.at, e.count)?;
        Ok(String::from_utf8_lossy(s)
            .trim_end_matches('\0')
            .trim()
            .to_string())
    }
}

fn nonzero(d: f64) -> f64 {
    if d == 0.0 { 1.0 } else { d }
}

fn type_size(typ: u16) -> usize {
    match typ {
        3 | 8 => 2,
        4 | 9 | 11 | 13 => 4,
        5 | 10 | 12 | 16 => 8,
        _ => 1,
    }
}

fn find(ifd: &[Entry], t: u16) -> Option<&Entry> {
    ifd.iter().find(|e| e.tag == t)
}

/// Reads a DNG file into a [`RawFrame`].
pub fn read_dng(path: impl AsRef<Path>) -> Result<RawFrame> {
    read_dng_bytes(&std::fs::read(path)?)
}

/// Parses DNG bytes into a [`RawFrame`].
pub fn read_dng_bytes(b: &[u8]) -> Result<RawFrame> {
    let le = match b.get(..4) {
        Some(b"II*\0") => true,
        Some(b"MM\0*") => false,
        _ => return Err(DngError::NotTiff),
    };
    let t = Tiff { b, le };
    let ifd0 = t.ifd(t.u32(4)? as usize)?;
    if find(&ifd0, tag::DNG_VERSION).is_none() {
        return Err(DngError::NotTiff);
    }

    // The raw image is the full-resolution (NewSubfileType 0) CFA IFD: IFD0 or a SubIFD.
    let is_raw =
        |ifd: &[Entry]| -> Result<bool> {
            let sub = find(ifd, tag::NEW_SUBFILE_TYPE)
                .map(|e| t.nums(e))
                .transpose()?;
            let photo = find(ifd, tag::PHOTOMETRIC).map(|e| t.nums(e)).transpose()?;
            Ok(sub.is_none_or(|v| v[0] == 0.0)
                && photo.is_some_and(|v| v[0] as u64 == PHOTOMETRIC_CFA))
        };
    let mut raw = if is_raw(&ifd0)? {
        Some(ifd0.clone())
    } else {
        None
    };
    if raw.is_none()
        && let Some(e) = find(&ifd0, tag::SUB_IFDS)
    {
        for off in t.nums(e)? {
            let sub = t.ifd(off as usize)?;
            if is_raw(&sub)? {
                raw = Some(sub);
                break;
            }
        }
    }
    let raw = raw.ok_or(DngError::Unsupported("no CFA raw image in file".into()))?;

    // Tags may sit in the raw IFD, IFD0 or the EXIF IFD; look in that order.
    let exif = match find(&ifd0, tag::EXIF_IFD) {
        Some(e) => t.ifd(t.nums(e)?[0] as usize)?,
        None => Vec::new(),
    };
    let lookup = |tg: u16| {
        find(&raw, tg)
            .or_else(|| find(&ifd0, tg))
            .or_else(|| find(&exif, tg))
    };
    let nums = |tg: u16, name: &'static str| -> Result<Vec<f64>> {
        t.nums(lookup(tg).ok_or(DngError::MissingTag(name))?)
    };
    let num_or = |tg: u16, default: f64| -> Result<f64> {
        Ok(lookup(tg)
            .map(|e| t.nums(e))
            .transpose()?
            .map_or(default, |v| v[0]))
    };

    let width = nums(tag::WIDTH, "ImageWidth")?[0] as usize;
    let height = nums(tag::HEIGHT, "ImageLength")?[0] as usize;
    let bits = nums(tag::BITS_PER_SAMPLE, "BitsPerSample")?[0] as u32;
    let compression = num_or(tag::COMPRESSION, 1.0)? as u32;
    let spp = num_or(tag::SAMPLES_PER_PIXEL, 1.0)? as u32;
    if compression != 1 {
        return Err(DngError::Unsupported(format!(
            "compression {compression}; only uncompressed DNG"
        )));
    }
    if bits != 16 || spp != 1 {
        return Err(DngError::Unsupported(format!(
            "{bits}-bit, {spp} samples per pixel"
        )));
    }

    let repeat = nums(tag::CFA_REPEAT_DIM, "CFARepeatPatternDim")?;
    if repeat != [2.0, 2.0] {
        return Err(DngError::Unsupported("CFA repeat other than 2×2".into()));
    }
    let pat = nums(tag::CFA_PATTERN, "CFAPattern")?;
    let pat: [u8; 4] = std::array::from_fn(|i| pat.get(i).copied().unwrap_or(9.0) as u8);
    let cfa = Cfa::from_dng(pat).ok_or(DngError::Unsupported(format!("CFA pattern {pat:?}")))?;

    // Pixel data: concatenate strips.
    let offsets = nums(tag::STRIP_OFFSETS, "StripOffsets")?;
    let counts = nums(tag::STRIP_BYTE_COUNTS, "StripByteCounts")?;
    let mut data = Vec::with_capacity(width * height);
    for (&o, &c) in offsets.iter().zip(&counts) {
        let s = t.bytes(o as usize, c as usize)?;
        data.extend(s.as_chunks::<2>().0.iter().map(|&p| {
            if le {
                u16::from_le_bytes(p)
            } else {
                u16::from_be_bytes(p)
            }
        }));
    }
    if data.len() < width * height {
        return Err(DngError::Corrupt(
            offsets.first().copied().unwrap_or(0.0) as usize
        ));
    }
    data.truncate(width * height);

    // Black level: one value, or one per site of a 2×2 repeat.
    let black_dim = lookup(tag::BLACK_LEVEL_REPEAT_DIM)
        .map(|e| t.nums(e))
        .transpose()?
        .unwrap_or(vec![1.0, 1.0]);
    let bl = lookup(tag::BLACK_LEVEL)
        .map(|e| t.nums(e))
        .transpose()?
        .unwrap_or(vec![0.0]);
    let black: [f32; 4] = if black_dim == [2.0, 2.0] && bl.len() >= 4 {
        std::array::from_fn(|i| bl[i] as f32)
    } else {
        [bl[0] as f32; 4]
    };
    let white = num_or(tag::WHITE_LEVEL, ((1u32 << bits) - 1) as f64)? as f32;

    // Prefer the colour matrix calibrated for D65.
    let ill1 = num_or(tag::ILLUMINANT_1, 0.0)? as u64;
    let ill2 = num_or(tag::ILLUMINANT_2, 0.0)? as u64;
    let cm_tag = if ill2 == ILLUMINANT_D65
        && ill1 != ILLUMINANT_D65
        && lookup(tag::COLOR_MATRIX_2).is_some()
    {
        tag::COLOR_MATRIX_2
    } else {
        tag::COLOR_MATRIX_1
    };
    let cm = nums(cm_tag, "ColorMatrix1")?;
    if cm.len() != 9 {
        return Err(DngError::Unsupported(
            "colour matrix that is not 3×3".into(),
        ));
    }
    let neutral = lookup(tag::AS_SHOT_NEUTRAL)
        .map(|e| t.nums(e))
        .transpose()?
        .unwrap_or(vec![1.0; 3]);

    // NoiseProfile: (S, O) per colour plane, variance = S·x + O on normalised data.
    // ponytail: one model for all planes (their mean); per-plane noise if colour noise needs it.
    let noise = match lookup(tag::NOISE_PROFILE).map(|e| t.nums(e)).transpose()? {
        Some(v) if v.len() >= 2 && v.len() % 2 == 0 => {
            let n = (v.len() / 2) as f64;
            let s = v.iter().step_by(2).sum::<f64>() / n;
            let o = v.iter().skip(1).step_by(2).sum::<f64>() / n;
            Some([s as f32, o as f32])
        }
        _ => None,
    };

    let make = lookup(tag::MAKE)
        .map(|e| t.ascii(e))
        .transpose()?
        .unwrap_or_default();
    let model = match lookup(tag::MODEL) {
        Some(e) => t.ascii(e)?,
        None => lookup(tag::UNIQUE_CAMERA_MODEL)
            .map(|e| t.ascii(e))
            .transpose()?
            .unwrap_or_default(),
    };

    Ok(RawFrame {
        data: Plane::from_vec(width, height, data),
        cfa,
        black,
        white,
        exposure_ns: (num_or(tag::EXPOSURE_TIME, 0.0)? * 1e9).round() as u64,
        iso: num_or(tag::ISO, 0.0)? as u32,
        timestamp_ns: 0,
        color_matrix: std::array::from_fn(|i| cm[i] as f32),
        as_shot_neutral: std::array::from_fn(|i| neutral.get(i).copied().unwrap_or(1.0) as f32),
        device: format!("{make} {model}").trim().to_string(),
        noise,
        // Not written to kept DNGs: a re-develop records the focus as unknown.
        focus_position: None,
        ois_on: None,
        exposure_compensation_ev: None,
        metering_point: None,
        face_metering_ev: None,
        predicted_blur_px: None,
        shading: match lookup(tag::OPCODE_LIST_2) {
            Some(e) => gain_maps(t.bytes(e.at, e.count)?, cfa, width, height),
            None => None,
        },
    })
}

const GAIN_MAP: u32 = 9;

/// The OpcodeList2 bytes of `map`: one GainMap per Bayer site, each covering the whole image
/// with a pitch of 2, as Android's DngCreator writes them (DNG 1.4 §6, big-endian).
fn gain_map_opcodes(map: &ShadingMap, cfa: Cfa, w: u32, h: u32) -> Vec<u8> {
    let (mw, mh) = (map.width as u32, map.height as u32);
    let mut b = 4u32.to_be_bytes().to_vec();
    for (y, x) in [(0, 0), (0, 1), (1, 0), (1, 1)] {
        let slot = ShadingMap::slot(cfa, x, y);
        let mut p: Vec<u8> = [y as u32, x as u32, h, w, 0, 1, 2, 2, mh, mw]
            .iter()
            .flat_map(|v| v.to_be_bytes())
            .collect();
        let spacing = |n: u32| 1.0 / f64::from(n.max(2) - 1);
        for v in [spacing(mh), spacing(mw), 0.0, 0.0] {
            p.extend(v.to_be_bytes());
        }
        p.extend(1u32.to_be_bytes());
        p.extend(map.gains.iter().flat_map(|g| g[slot].to_be_bytes()));
        for v in [GAIN_MAP, 0x0103_0000, 0, p.len() as u32] {
            b.extend(v.to_be_bytes());
        }
        b.extend(p);
    }
    b
}

/// The shading map from an OpcodeList2: four whole-image, pitch-2 GainMaps of one size, one per
/// Bayer site. Anything else (other opcodes, partial maps, truncated bytes) gives None.
fn gain_maps(b: &[u8], cfa: Cfa, w: usize, h: usize) -> Option<ShadingMap> {
    let u32_at = |at: usize| Some(u32::from_be_bytes(b.get(at..at + 4)?.try_into().ok()?));
    let (mut at, mut size, mut gains) = (4, None, vec![[0.0f32; 4]; 0]);
    let mut seen = [false; 4];
    for _ in 0..u32_at(0)? {
        let (id, len) = (u32_at(at)?, u32_at(at + 12)? as usize);
        let p = at + 16;
        at = p + len;
        if id != GAIN_MAP {
            continue;
        }
        let v: Vec<u32> = (0..10).map(|i| u32_at(p + 4 * i)).collect::<Option<_>>()?;
        let (top, left, bottom, right) = (v[0] as usize, v[1] as usize, v[2] as usize, v[3]);
        let (mh, mw) = (v[8] as usize, v[9] as usize);
        if top > 1 || left > 1 || bottom != h || right as usize != w || v[6] != 2 || v[7] != 2 {
            return None;
        }
        if *size.get_or_insert((mw, mh)) != (mw, mh) || mw == 0 || mh == 0 {
            return None;
        }
        // A map larger than the bytes that hold it is a broken file, not an allocation.
        let n = mw
            .checked_mul(mh)
            .filter(|n| n.saturating_mul(4) <= b.len())?;
        if gains.is_empty() {
            gains = vec![[1.0; 4]; n];
        }
        let slot = ShadingMap::slot(cfa, left, top);
        let g0 = p + 40 + 32 + 4;
        for (i, g) in gains.iter_mut().enumerate() {
            g[slot] = f32::from_bits(u32_at(g0 + 4 * i)?);
        }
        seen[slot] = true;
    }
    let (width, height) = size?;
    seen.iter().all(|&s| s).then_some(ShadingMap {
        width,
        height,
        gains,
    })
}

/// Writes `frame` as a minimal little-endian DNG 1.4 (uncompressed, one strip).
/// Used for tests and to export synthetic bursts; not a full DNG writer.
pub fn write_dng(path: impl AsRef<Path>, frame: &RawFrame) -> Result<()> {
    std::fs::write(path, write_dng_bytes(frame))?;
    Ok(())
}

/// Serialises `frame` as DNG bytes (see [`write_dng`]).
pub fn write_dng_bytes(frame: &RawFrame) -> Vec<u8> {
    enum V {
        Short(Vec<u16>),
        Long(Vec<u32>),
        Byte(Vec<u8>),
        Ascii(String),
        Rational(Vec<(u32, u32)>),
        SRational(Vec<(i32, i32)>),
        Double(Vec<f64>),
        Undefined(Vec<u8>),
    }
    let rat = |v: f64| ((v * 1_000_000.0).round().max(0.0) as u32, 1_000_000u32);
    let srat = |v: f32| ((v as f64 * 65536.0).round() as i32, 65536i32);
    let (w, h) = (frame.data.width as u32, frame.data.height as u32);
    let (make, model) = frame
        .device
        .split_once(' ')
        .unwrap_or((frame.device.as_str(), ""));

    let mut tags: Vec<(u16, V)> = vec![
        (tag::NEW_SUBFILE_TYPE, V::Long(vec![0])),
        (tag::WIDTH, V::Long(vec![w])),
        (tag::HEIGHT, V::Long(vec![h])),
        (tag::BITS_PER_SAMPLE, V::Short(vec![16])),
        (tag::COMPRESSION, V::Short(vec![1])),
        (tag::PHOTOMETRIC, V::Short(vec![PHOTOMETRIC_CFA as u16])),
        (tag::MAKE, V::Ascii(make.into())),
        (tag::MODEL, V::Ascii(model.into())),
        (tag::STRIP_OFFSETS, V::Long(vec![0])), // patched below
        (tag::SAMPLES_PER_PIXEL, V::Short(vec![1])),
        (tag::ROWS_PER_STRIP, V::Long(vec![h])),
        (tag::STRIP_BYTE_COUNTS, V::Long(vec![w * h * 2])),
        (tag::CFA_REPEAT_DIM, V::Short(vec![2, 2])),
        (tag::CFA_PATTERN, V::Byte(frame.cfa.to_dng().to_vec())),
        (
            tag::EXPOSURE_TIME,
            V::Rational(vec![rat(frame.exposure_ns as f64 / 1e9)]),
        ),
        (
            tag::ISO,
            V::Short(vec![frame.iso.min(u16::MAX as u32) as u16]),
        ),
        (tag::DNG_VERSION, V::Byte(vec![1, 4, 0, 0])),
        (tag::BLACK_LEVEL_REPEAT_DIM, V::Short(vec![2, 2])),
        (
            tag::BLACK_LEVEL,
            V::Rational(frame.black.iter().map(|&b| rat(b as f64)).collect()),
        ),
        (tag::WHITE_LEVEL, V::Long(vec![frame.white.round() as u32])),
        (
            tag::COLOR_MATRIX_1,
            V::SRational(frame.color_matrix.iter().map(|&v| srat(v)).collect()),
        ),
        (
            tag::AS_SHOT_NEUTRAL,
            V::Rational(
                frame
                    .as_shot_neutral
                    .iter()
                    .map(|&v| rat(v as f64))
                    .collect(),
            ),
        ),
        (tag::ILLUMINANT_1, V::Short(vec![ILLUMINANT_D65 as u16])),
    ];
    if let Some([ns, no]) = frame.noise {
        let v = [ns as f64, no as f64];
        tags.push((tag::NOISE_PROFILE, V::Double(v.repeat(3))));
    }
    if let Some(map) = &frame.shading {
        tags.push((
            tag::OPCODE_LIST_2,
            V::Undefined(gain_map_opcodes(map, frame.cfa, w, h)),
        ));
    }
    tags.sort_by_key(|(t, _)| *t);

    let ifd_len = 2 + 12 * tags.len() + 4;
    let mut extra: Vec<u8> = Vec::new();
    let extra_base = 8 + ifd_len;
    let mut ifd: Vec<u8> = (tags.len() as u16).to_le_bytes().to_vec();
    let mut strip_entry_value_pos = 0;
    for (t, v) in &tags {
        let (typ, count, bytes): (u16, usize, Vec<u8>) = match v {
            V::Short(x) => (3, x.len(), x.iter().flat_map(|v| v.to_le_bytes()).collect()),
            V::Long(x) => (4, x.len(), x.iter().flat_map(|v| v.to_le_bytes()).collect()),
            V::Byte(x) => (1, x.len(), x.clone()),
            V::Undefined(x) => (7, x.len(), x.clone()),
            V::Ascii(s) => {
                let mut b = s.as_bytes().to_vec();
                b.push(0);
                (2, b.len(), b)
            }
            V::Rational(x) => (
                5,
                x.len(),
                x.iter()
                    .flat_map(|(n, d)| [n.to_le_bytes(), d.to_le_bytes()].concat())
                    .collect(),
            ),
            V::SRational(x) => (
                10,
                x.len(),
                x.iter()
                    .flat_map(|(n, d)| [n.to_le_bytes(), d.to_le_bytes()].concat())
                    .collect(),
            ),
            V::Double(x) => (
                12,
                x.len(),
                x.iter().flat_map(|v| v.to_le_bytes()).collect(),
            ),
        };
        ifd.extend(t.to_le_bytes());
        ifd.extend(typ.to_le_bytes());
        ifd.extend((count as u32).to_le_bytes());
        if *t == tag::STRIP_OFFSETS {
            strip_entry_value_pos = 8 + ifd.len();
        }
        if bytes.len() <= 4 {
            let mut b = bytes;
            b.resize(4, 0);
            ifd.extend(b);
        } else {
            ifd.extend(((extra_base + extra.len()) as u32).to_le_bytes());
            extra.extend(&bytes);
            if extra.len() % 2 == 1 {
                extra.push(0);
            }
        }
    }
    ifd.extend(0u32.to_le_bytes()); // no next IFD

    let mut out = b"II*\0".to_vec();
    out.extend(8u32.to_le_bytes());
    out.extend(ifd);
    out.extend(extra);
    let strip_at = out.len() as u32;
    out[strip_entry_value_pos..strip_entry_value_pos + 4].copy_from_slice(&strip_at.to_le_bytes());
    out.extend(frame.data.data.iter().flat_map(|v| v.to_le_bytes()));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame() -> RawFrame {
        RawFrame {
            data: Plane::from_vec(4, 2, vec![64, 100, 200, 300, 400, 500, 600, 1023]),
            cfa: Cfa::Gbrg,
            black: [64.0, 64.0, 65.0, 64.0],
            white: 1023.0,
            exposure_ns: 69_995_000,
            iso: 12800,
            timestamp_ns: 0,
            color_matrix: [
                0.667, -0.159, -0.086, -0.574, 1.39, 0.143, -0.138, 0.265, 0.604,
            ],
            as_shot_neutral: [0.566, 1.0, 0.704],
            device: "Xiaomi Redmi Note 14 5G/24094RAD4G".into(),
            noise: Some([2.5e-4, 1.2e-6]),
            focus_position: None,
            ois_on: None,
            exposure_compensation_ev: None,
            metering_point: None,
            face_metering_ev: None,
            predicted_blur_px: None,
            shading: None,
        }
    }

    #[test]
    fn write_then_read_round_trips() {
        let f = frame();
        let g = read_dng_bytes(&write_dng_bytes(&f)).unwrap();
        assert_eq!(g.data, f.data);
        assert_eq!(g.cfa, f.cfa);
        assert_eq!(g.black, f.black);
        assert_eq!(g.white, f.white);
        assert_eq!(g.iso, f.iso);
        assert_eq!(g.exposure_ns, f.exposure_ns);
        assert_eq!(g.device, f.device);
        assert_eq!(g.noise, f.noise);
        for (a, b) in g.color_matrix.iter().zip(&f.color_matrix) {
            assert!((a - b).abs() < 1e-4, "{a} vs {b}");
        }
        for (a, b) in g.as_shot_neutral.iter().zip(&f.as_shot_neutral) {
            assert!((a - b).abs() < 1e-5);
        }
    }

    /// #125: the lens shading map is kept as four DNG GainMaps (one per Bayer site) and read back.
    #[test]
    fn shading_map_round_trips_as_gain_maps() {
        let map = calotype_image::ShadingMap {
            width: 3,
            height: 2,
            gains: (0..6)
                .map(|i| {
                    let g = 1.0 + i as f32 / 8.0;
                    [g, g + 0.01, g + 0.02, g + 0.03]
                })
                .collect(),
        };
        let f = RawFrame {
            shading: Some(map.clone()),
            ..frame()
        };
        let g = read_dng_bytes(&write_dng_bytes(&f)).unwrap();
        assert_eq!(g.shading, Some(map));
        assert_eq!(
            read_dng_bytes(&write_dng_bytes(&frame())).unwrap().shading,
            None
        );
    }

    #[test]
    fn rejects_non_tiff_and_truncated_input() {
        assert!(matches!(read_dng_bytes(b"hello"), Err(DngError::NotTiff)));
        let bytes = write_dng_bytes(&frame());
        assert!(read_dng_bytes(&bytes[..bytes.len() - 4]).is_err());
        assert!(read_dng_bytes(&bytes[..20]).is_err());
    }
}
