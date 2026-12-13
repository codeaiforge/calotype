// SPDX-License-Identifier: Apache-2.0
//! The developed photo's pixels, in the layout its consumer takes (#93): 16-bit for a PNG or
//! further work, or the 8 bits a JPEG encoder takes, written straight from the last finishing
//! pass, so no full-size 16-bit image is converted afterwards.

use calotype_image::{Plane, Rgb16Image};

/// How [`crate::Developed::image`] is laid out. The 8-bit layouts are the high byte of the 16-bit
/// one, bit for bit.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum PixelFormat {
    /// sRGB, 16 bits per channel.
    #[default]
    Rgb16,
    /// sRGB, 8 bits per channel.
    Rgb8,
    /// sRGB, 8 bits per channel, opaque alpha: Android's `RGBA_8888` bitmap layout.
    Rgba8,
}

#[inline]
pub(crate) fn to_rgb8(p: [u16; 3]) -> [u8; 3] {
    p.map(|v| (v >> 8) as u8)
}

#[inline]
pub(crate) fn to_rgba8(p: [u16; 3]) -> [u8; 4] {
    [(p[0] >> 8) as u8, (p[1] >> 8) as u8, (p[2] >> 8) as u8, 255]
}

/// sRGB-encoded pixels in one of the [`PixelFormat`]s.
#[derive(Clone, Debug, PartialEq)]
pub enum Pixels {
    Rgb16(Rgb16Image),
    Rgb8(Plane<[u8; 3]>),
    Rgba8(Plane<[u8; 4]>),
}

/// `$e` applied to the plane inside `$p`, whatever its format, as the same format.
macro_rules! each {
    ($p:expr, $v:ident => $e:expr) => {
        match $p {
            Pixels::Rgb16($v) => Pixels::Rgb16($e),
            Pixels::Rgb8($v) => Pixels::Rgb8($e),
            Pixels::Rgba8($v) => Pixels::Rgba8($e),
        }
    };
}
pub(crate) use each;

impl Pixels {
    /// `img` in `format`.
    pub fn from_rgb16(img: Rgb16Image, format: PixelFormat) -> Self {
        match format {
            PixelFormat::Rgb16 => Pixels::Rgb16(img),
            PixelFormat::Rgb8 => Pixels::Rgb8(img.map(to_rgb8)),
            PixelFormat::Rgba8 => Pixels::Rgba8(img.map(to_rgba8)),
        }
    }

    pub fn format(&self) -> PixelFormat {
        match self {
            Pixels::Rgb16(_) => PixelFormat::Rgb16,
            Pixels::Rgb8(_) => PixelFormat::Rgb8,
            Pixels::Rgba8(_) => PixelFormat::Rgba8,
        }
    }

    pub fn width(&self) -> usize {
        match self {
            Pixels::Rgb16(p) => p.width,
            Pixels::Rgb8(p) => p.width,
            Pixels::Rgba8(p) => p.width,
        }
    }

    pub fn height(&self) -> usize {
        match self {
            Pixels::Rgb16(p) => p.height,
            Pixels::Rgb8(p) => p.height,
            Pixels::Rgba8(p) => p.height,
        }
    }

    /// The 16-bit pixels, if that is the format.
    pub fn as_rgb16(&self) -> Option<&Rgb16Image> {
        match self {
            Pixels::Rgb16(p) => Some(p),
            _ => None,
        }
    }

    /// Packed 8-bit RGB rows (what a JPEG encoder takes), from any format.
    pub fn to_rgb8_bytes(&self) -> Vec<u8> {
        match self {
            Pixels::Rgb16(p) => p.data.iter().flat_map(|&v| to_rgb8(v)).collect(),
            Pixels::Rgb8(p) => p.data.iter().flatten().copied().collect(),
            Pixels::Rgba8(p) => p.data.iter().flat_map(|v| [v[0], v[1], v[2]]).collect(),
        }
    }

    /// Turned clockwise by `degrees` (0, 90, 180 or 270). Lossless.
    pub fn rotated(&self, degrees: u16) -> Self {
        each!(self, p => p.rotated(degrees))
    }

    /// The `w` × `h` window whose top-left pixel is (`x`, `y`).
    pub fn cropped(&self, x: usize, y: usize, w: usize, h: usize) -> Self {
        each!(self, p => p.cropped(x, y, w, h))
    }
}
