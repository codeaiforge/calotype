// SPDX-License-Identifier: Apache-2.0
//! The photo's shape (4:3, 16:9, 1:1), chosen in the app's photo options (#73): a centred crop
//! of the developed photo. It only removes pixels, never adds or upscales any.

use calotype_image::Plane;
use serde_json::{Value, json};

/// A shape as longer side to shorter side; it follows the photo's orientation, so 16:9 on a
/// portrait photo is 9 wide by 16 tall.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Aspect {
    pub long: u32,
    pub short: u32,
}

impl Aspect {
    /// "16:9" or "9:16" (the same shape); None when malformed or zero.
    pub fn parse(s: &str) -> Option<Self> {
        let (a, b) = s.split_once(':')?;
        let (a, b): (u32, u32) = (a.trim().parse().ok()?, b.trim().parse().ok()?);
        (a > 0 && b > 0).then(|| Aspect {
            long: a.max(b),
            short: a.min(b),
        })
    }

    /// The centred window `(x, y, width, height)` of this shape inside a `width` × `height`
    /// image: the largest one, so only the side that is too long is cut.
    pub fn window(self, width: usize, height: usize) -> (usize, usize, usize, usize) {
        let (long, short) = (width.max(height), width.min(height));
        let (want_long, want_short) = (self.long as usize, self.short as usize);
        // Too long for the shape (long / short > want_long / want_short): cut the longer side.
        let (l, s) = if long * want_short > short * want_long {
            ((short * want_long + want_short / 2) / want_short, short)
        } else {
            (long, (long * want_short + want_long / 2) / want_long)
        };
        let (l, s) = (l.clamp(1, long), s.clamp(1, short));
        let (w, h) = if width >= height { (l, s) } else { (s, l) };
        ((width - w) / 2, (height - h) / 2, w, h)
    }
}

impl std::fmt::Display for Aspect {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{}:{}", self.long, self.short)
    }
}

/// `img` cropped to `aspect`, with the record step's params.
pub(crate) fn aspect_crop<T: Copy>(img: &Plane<T>, aspect: Aspect) -> (Plane<T>, Value) {
    let (x0, y0, w, h) = aspect.window(img.width, img.height);
    let data = (y0..y0 + h)
        .flat_map(|y| img.data[y * img.width + x0..][..w].iter().copied())
        .collect();
    let params = json!({
        "aspect": aspect.to_string(),
        "method": "centred crop of the developed photo",
        "from": [img.width, img.height],
        "to": [w, h],
        "offset": [x0, y0],
        "upscaled": false,
    });
    (Plane::from_vec(w, h, data), params)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_either_order_and_rejects_nonsense() {
        let wide = Aspect { long: 16, short: 9 };
        assert_eq!(Aspect::parse("16:9"), Some(wide));
        assert_eq!(Aspect::parse("9:16"), Some(wide));
        assert_eq!(Aspect::parse("0:1"), None);
        assert_eq!(Aspect::parse("4x3"), None);
        assert_eq!(wide.to_string(), "16:9");
    }

    /// The reference phone's 4000 × 3000 RAW, upright (portrait), in each shape.
    #[test]
    fn crops_the_upright_12_mp_photo_to_each_shape_without_upscaling() {
        let four_three = Aspect { long: 4, short: 3 };
        let wide = Aspect { long: 16, short: 9 };
        let square = Aspect { long: 1, short: 1 };
        assert_eq!(four_three.window(3000, 4000), (0, 0, 3000, 4000));
        assert_eq!(wide.window(3000, 4000), (375, 0, 2250, 4000));
        assert_eq!(square.window(3000, 4000), (0, 500, 3000, 3000));
        // Landscape keeps its orientation.
        assert_eq!(wide.window(4000, 3000), (0, 375, 4000, 2250));
        for a in [four_three, wide, square] {
            for (w, h) in [(3000, 4000), (4000, 3000), (17, 5), (1, 1)] {
                let (x, y, cw, ch) = a.window(w, h);
                assert!(
                    cw <= w && ch <= h && x + cw <= w && y + ch <= h,
                    "{a} in {w}x{h}"
                );
            }
        }
    }

    #[test]
    fn crop_keeps_the_centre_pixels() {
        let img = Plane::from_vec(4, 2, (0..8).collect::<Vec<u16>>());
        let (sq, params) = aspect_crop(&img, Aspect { long: 1, short: 1 });
        assert_eq!((sq.width, sq.height), (2, 2));
        assert_eq!(sq.data, vec![1, 2, 5, 6]);
        assert_eq!(params["to"], json!([2, 2]));
        assert_eq!(params["upscaled"], json!(false));
    }
}
