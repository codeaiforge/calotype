// SPDX-License-Identifier: Apache-2.0
//! Portrait mode: the person mask refined to the picture's edges, and the picture blurred with
//! the person left out of the blur. The encode pass blends the blurred layer in behind the
//! person, so the background goes soft like a wide lens while the subject stays sharp (#78).
//! The blur is a disc, so a bright point becomes a round, neutral blob as it does in a lens.

use crate::{Colour, apply_clipped, local, luma};
use calotype_image::{Plane, RgbF32Image};
use rayon::prelude::*;

/// A person under this share of the picture is noise in the mask, not a subject: no blur.
pub const MIN_COVERAGE: f32 = 0.01;
/// How much of the sharp picture stays where the mask says person; the encode pass uses it so
/// the blur never reaches into the subject.
pub const SUBJECT_KEEP: f32 = 0.98;
/// The long edge, in pixels, the mask and the blurred layer are worked at.
pub const WORK_LONG_EDGE: usize = 1000;
/// Blur radius at f/2.8 as a share of the long edge. A 4000 px photo gets a 48 px disc.
pub const K: f32 = 0.012;
/// Radius, in working pixels, of the guided filter that pulls the mask onto the picture's edges.
const GUIDE_RADIUS: usize = 8;
/// Regularisation of the guided filter (luma 0..1, squared): flat areas keep the mask's shape,
/// edges above about 3 % of the range pull it.
const GUIDE_EPS: f32 = 1e-3;
/// The refined mask's soft band is narrowed to these shares: at or below the first a pixel is
/// background (fully blurred), at or above the second it is person (kept whole). A wide soft band
/// mixed the person's edge with the blurred background, a pale fringe along shoulders (#78).
pub const EDGE: (f32, f32) = (0.3, 0.6);
/// Mask share a pixel needs to count as person when measuring coverage.
const PERSON_THRESHOLD: f32 = 0.5;

/// The portrait layer, at working resolution (long edge at most [`WORK_LONG_EDGE`]).
pub struct Layer {
    /// Person share per pixel, 0..=1, refined to follow the picture's edges.
    pub mask: Plane<f32>,
    /// The picture with the background blurred and the person left out of the blur: linear sRGB
    /// after white balance, colour matrix and the highlight blend.
    pub blurred: RgbF32Image,
    /// Blur radius in full-size pixels.
    pub radius_px: f32,
    /// Share of the picture that is person.
    pub coverage: f32,
    /// The background's log2 local-tone gain, blurred with it
    /// ([`crate::ltm::GainMap::background_log_gain`]); set once the tone map exists.
    pub tone: Option<Plane<f32>>,
}

/// What [`prepare`] found.
pub enum Prepared {
    /// There is a person: the layer to blend in.
    Applied(Layer),
    /// Too little person to bother (`coverage` of the picture): leave the picture alone.
    NoPerson { coverage: f32 },
}

/// Blur radius in full-size pixels for a picture with this long edge at this aperture. The
/// aperture is held between f/1.4 and f/8, and the radius grows as it opens.
pub fn radius_px(long_edge: usize, f_number: f32) -> f32 {
    long_edge as f32 * K * 2.8 / f_number.clamp(1.4, 8.0)
}

/// Works out the portrait layer. `img` is the demosaiced camera RGB, full size, sensor
/// orientation; `person` is the person probability, 0..=1, in the same orientation and any size.
pub fn prepare(img: &RgbF32Image, colour: &Colour, person: &Plane<f32>, f_number: f32) -> Prepared {
    let long = img.width.max(img.height);
    let f = (long as f32 / WORK_LONG_EDGE as f32).max(1.0);
    let ww = ((img.width as f32 / f).round() as usize).max(1);
    let wh = ((img.height as f32 / f).round() as usize).max(1);

    let raw = person_at(person, ww, wh);
    let coverage =
        raw.data.iter().filter(|&&m| m >= PERSON_THRESHOLD).count() as f32 / raw.data.len() as f32;
    if coverage < MIN_COVERAGE {
        return Prepared::NoPerson { coverage };
    }

    let work = downsample(img, ww, wh, colour);
    let guide = Plane::from_vec(ww, wh, work.data.iter().map(|&p| luma(p)).collect());
    let mut mask = guided(&guide, &raw);
    // ponytail: a fixed ramp; a per-pixel band from the segmenter's confidence if fringes persist.
    mask.data.iter_mut().for_each(|m| *m = edge(*m));
    let radius = radius_px(long, f_number);
    let blurred = disc_blur(&work, &mask, radius / f);
    Prepared::Applied(Layer {
        mask,
        blurred,
        radius_px: radius,
        coverage,
        tone: None,
    })
}

/// Smoothstep over [`EDGE`]: 0 at or below its first share, 1 at or above its second.
fn edge(m: f32) -> f32 {
    let t = ((m - EDGE.0) / (EDGE.1 - EDGE.0)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}

/// The mask resampled (bilinear) to `w` × `h`, clamped to 0..=1.
fn person_at(person: &Plane<f32>, w: usize, h: usize) -> Plane<f32> {
    let mut data = vec![0.0; w * h];
    data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, o) in row.iter_mut().enumerate() {
            *o = local::sample(person, x, y, w, h).clamp(0.0, 1.0);
        }
    });
    Plane::from_vec(w, h, data)
}

/// `img` box-averaged to `w` × `h` in camera RGB, then through white balance, colour matrix and
/// the highlight blend. Averaging first keeps a clipped point clipped in the blend's eyes.
fn downsample(img: &RgbF32Image, w: usize, h: usize, colour: &Colour) -> RgbF32Image {
    let span = |i: usize, n: usize, size: usize| {
        let lo = i * size / n;
        (lo, ((i + 1) * size / n).max(lo + 1).min(size))
    };
    let mut data = vec![[0.0f32; 3]; w * h];
    data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        let (y0, y1) = span(y, h, img.height);
        for (x, o) in row.iter_mut().enumerate() {
            let (x0, x1) = span(x, w, img.width);
            let mut s = [0.0f32; 3];
            for sy in y0..y1 {
                for p in &img.data[sy * img.width + x0..sy * img.width + x1] {
                    for c in 0..3 {
                        s[c] += p[c];
                    }
                }
            }
            let n = ((y1 - y0) * (x1 - x0)) as f32;
            *o = apply_clipped(colour, &s.map(|v| v / n));
        }
    });
    Plane::from_vec(w, h, data)
}

/// Mean over the `(2r+1)²` window, clamped at the edges: the same values as `look::box_mean`,
/// from a summed-area table, so each pixel costs four lookups whatever `r` is.
fn sat_mean(p: &Plane<f32>, r: usize) -> Plane<f32> {
    let (w, h) = (p.width, p.height);
    let stride = w + 1;
    let mut sat = vec![0.0f64; stride * (h + 1)];
    for y in 0..h {
        let mut run = 0.0f64;
        for x in 0..w {
            run += f64::from(p.data[y * w + x]);
            sat[(y + 1) * stride + x + 1] = sat[y * stride + x + 1] + run;
        }
    }
    let mut data = vec![0.0f32; w * h];
    data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        let (y0, y1) = (y.saturating_sub(r), (y + r + 1).min(h));
        for (x, o) in row.iter_mut().enumerate() {
            let (x0, x1) = (x.saturating_sub(r), (x + r + 1).min(w));
            let s = sat[y1 * stride + x1] - sat[y0 * stride + x1] - sat[y1 * stride + x0]
                + sat[y0 * stride + x0];
            *o = (s / ((y1 - y0) * (x1 - x0)) as f64) as f32;
        }
    });
    Plane::from_vec(w, h, data)
}

/// Guided filter (He et al.): the mask `p` pulled onto the edges of `guide`, clamped to 0..=1.
fn guided(guide: &Plane<f32>, p: &Plane<f32>) -> Plane<f32> {
    // Fast guided filter (He & Sun 2015): the linear coefficients at half size, stretched back.
    let half = |q: &Plane<f32>| {
        let (w, h) = (q.width.div_ceil(2), q.height.div_ceil(2));
        let mut data = vec![0.0f32; w * h];
        data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            let ys = [2 * y, (2 * y + 1).min(q.height - 1)];
            for (x, o) in row.iter_mut().enumerate() {
                let xs = [2 * x, (2 * x + 1).min(q.width - 1)];
                *o = ys
                    .iter()
                    .flat_map(|&yy| xs.iter().map(move |&xx| (xx, yy)))
                    .map(|(xx, yy)| q.get(xx, yy))
                    .sum::<f32>()
                    / 4.0;
            }
        });
        Plane::from_vec(w, h, data)
    };
    let zip = |a: &Plane<f32>, b: &Plane<f32>, f: &(dyn Fn(f32, f32) -> f32 + Sync)| {
        Plane::from_vec(
            a.width,
            a.height,
            a.data
                .par_iter()
                .zip(&b.data)
                .map(|(&x, &y)| f(x, y))
                .collect(),
        )
    };
    let (gi, gp) = (half(guide), half(p));
    let r = GUIDE_RADIUS / 2;
    let mean_i = sat_mean(&gi, r);
    let mean_p = sat_mean(&gp, r);
    let corr_ip = sat_mean(&zip(&gi, &gp, &|a, b| a * b), r);
    let corr_ii = sat_mean(&zip(&gi, &gi, &|a, b| a * b), r);
    let n = gi.data.len();
    let a: Vec<f32> = (0..n)
        .into_par_iter()
        .map(|i| {
            let var = corr_ii.data[i] - mean_i.data[i] * mean_i.data[i];
            let cov = corr_ip.data[i] - mean_i.data[i] * mean_p.data[i];
            cov / (var.max(0.0) + GUIDE_EPS)
        })
        .collect();
    let b: Vec<f32> = (0..n)
        .into_par_iter()
        .map(|i| mean_p.data[i] - a[i] * mean_i.data[i])
        .collect();
    let mean_a = sat_mean(&Plane::from_vec(gi.width, gi.height, a), r);
    let mean_b = sat_mean(&Plane::from_vec(gi.width, gi.height, b), r);
    let (w, h) = (guide.width, guide.height);
    let mut data = vec![0.0f32; w * h];
    data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, o) in row.iter_mut().enumerate() {
            let (sa, sb) = (
                local::sample(&mean_a, x, y, w, h),
                local::sample(&mean_b, x, y, w, h),
            );
            *o = (sa * guide.get(x, y) + sb).clamp(0.0, 1.0);
        }
    });
    Plane::from_vec(w, h, data)
}

/// Disc blur of `img` by `radius` pixels: `sum(w·c) / sum(w)`, with weight `w = (1 − 2·mask)`
/// clamped to 0..=1. Only pixels that are confidently background count; uncertain edge pixels
/// (mask 0.5 and up) are left out so the person's colour cannot leak into the blur.
/// Where nothing but person is in reach, the sharp pixel stays.
/// Each row of the disc is one lookup in a running sum along the row.
fn disc_blur(img: &RgbF32Image, mask: &Plane<f32>, radius: f32) -> RgbF32Image {
    let (w, h) = (img.width, img.height);
    let r = radius.max(0.0);
    let ri = r.floor() as isize;
    // Running sums along each row of w·c and w, with a leading zero: [r, g, b, w].
    let mut sums = vec![[0.0f32; 4]; (w + 1) * h];
    sums.par_chunks_mut(w + 1).enumerate().for_each(|(y, row)| {
        for x in 0..w {
            let wt = (1.0 - 2.0 * mask.get(x, y)).clamp(0.0, 1.0);
            let c = img.get(x, y);
            let prev = row[x];
            row[x + 1] = [
                prev[0] + wt * c[0],
                prev[1] + wt * c[1],
                prev[2] + wt * c[2],
                prev[3] + wt,
            ];
        }
    });
    // Half-width of the disc at each row offset.
    let half: Vec<isize> = (-ri..=ri)
        .map(|dy| ((r * r - (dy * dy) as f32).max(0.0)).sqrt().floor() as isize)
        .collect();
    let mut data = vec![[0.0f32; 3]; w * h];
    data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, o) in row.iter_mut().enumerate() {
            let mut t = [0.0f32; 4];
            for (k, &hw) in half.iter().enumerate() {
                let sy = y as isize + k as isize - ri;
                if sy < 0 || sy >= h as isize {
                    continue;
                }
                let lo = (x as isize - hw).max(0) as usize;
                let hi = ((x as isize + hw + 1) as usize).min(w);
                let base = sy as usize * (w + 1);
                let (a, b) = (sums[base + lo], sums[base + hi]);
                for c in 0..4 {
                    t[c] += b[c] - a[c];
                }
            }
            *o = if t[3] < 1e-6 {
                img.get(x, y)
            } else {
                [t[0] / t[3], t[1] / t[3], t[2] / t[3]]
            };
        }
    });
    Plane::from_vec(w, h, data)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn colour() -> Colour {
        Colour::new(
            [1.0, 1.0, 1.0],
            &[1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0],
        )
    }

    fn grey(w: usize, h: usize, v: f32) -> RgbF32Image {
        Plane::new(w, h, [v; 3])
    }

    fn applied(p: Prepared) -> Layer {
        match p {
            Prepared::Applied(l) => l,
            Prepared::NoPerson { coverage } => panic!("no person, coverage {coverage}"),
        }
    }

    /// A person pixel the segmenter is fairly sure of (0.65) must stay fully sharp, not be mixed
    /// with the blurred background: that mix is the pale fringe along a shoulder (#78, phone).
    #[test]
    fn likely_person_is_kept_whole_and_likely_background_fully_blurred() {
        let (w, h) = (400, 300);
        let img = grey(w, h, 0.5);
        let mut m = Plane::new(w, h, 0.0f32);
        for y in 0..h {
            for x in 0..w / 2 {
                m.set(x, y, 0.65);
            }
            for x in w / 2..w * 3 / 4 {
                m.set(x, y, 0.25);
            }
        }
        let l = applied(prepare(&img, &colour(), &m, 2.0));
        assert_eq!(l.mask.get(20, 150), 1.0);
        assert_eq!(l.mask.get(290, 150), 0.0);
    }

    /// The summed-area box mean gives the same window means as `look::box_mean`, edges included.
    #[test]
    fn sat_mean_matches_box_mean() {
        let (w, h) = (97, 61);
        let p = Plane::from_vec(
            w,
            h,
            (0..w * h)
                .map(|i| ((i * 7919) % 1000) as f32 / 1000.0)
                .collect(),
        );
        let (a, b) = (sat_mean(&p, 8), crate::look::box_mean(&p, 8));
        for (x, y) in a.data.iter().zip(&b.data) {
            assert!((x - y).abs() < 1e-5, "{x} vs {y}");
        }
    }

    #[test]
    fn radius_follows_f_number() {
        assert_eq!(radius_px(4000, 2.8), 48.0);
        assert_eq!(radius_px(4000, 1.4), 96.0);
        assert_eq!(radius_px(4000, 20.0), radius_px(4000, 8.0));
    }

    #[test]
    fn no_person_below_one_percent() {
        let img = grey(400, 300, 0.5);
        let mut m = Plane::new(400, 300, 0.0f32);
        m.data[..600].fill(1.0);
        match prepare(&img, &colour(), &m, 2.0) {
            Prepared::NoPerson { coverage } => assert!(coverage < 0.01),
            Prepared::Applied(_) => panic!("expected NoPerson"),
        }
    }

    #[test]
    fn background_blur_does_not_take_person_colour() {
        let (w, h) = (400, 300);
        let mut img = grey(w, h, 0.4);
        let mut m = Plane::new(w, h, 0.0f32);
        for y in 0..h {
            for x in 0..w / 2 {
                img.set(x, y, [0.8, 0.1, 0.1]);
                m.set(x, y, 1.0);
            }
        }
        let l = applied(prepare(&img, &colour(), &m, 1.4));
        for y in 100..200 {
            for x in w / 2 + 2..w / 2 + 20 {
                let p = l.blurred.get(x, y);
                assert!((p[0] - p[1]).abs() < 0.02 * p[1], "x {x}: {p:?}");
            }
        }
    }

    #[test]
    fn bright_point_becomes_neutral_disc() {
        let (w, h) = (400, 300);
        let mut img = grey(w, h, 0.05);
        img.set(300, 150, [1.0, 1.0, 0.6]);
        let mut m = Plane::new(w, h, 0.0f32);
        for y in 0..h {
            for x in 0..60 {
                m.set(x, y, 1.0);
            }
        }
        let l = applied(prepare(&img, &colour(), &m, 1.4));
        let r = (l.radius_px / (w.max(h) as f32 / WORK_LONG_EDGE as f32).max(1.0)) as usize;
        assert!(r >= 4);
        // The blur tints nothing: where it adds light, the light is neutral.
        for y in 0..h {
            for x in 100..w {
                let p = l.blurred.get(x, y);
                assert!((p[0] - p[2]).abs() <= 0.03 * p[1], "({x},{y}): {p:?}");
            }
        }
        // And it is spread over the disc, not left in one pixel.
        let lit = (150 - r + 1..150 + r)
            .flat_map(|y| (300 - r + 1..300 + r).map(move |x| (x, y)))
            .filter(|&(x, y)| l.blurred.get(x, y)[1] > 0.05 + 1e-4)
            .count();
        assert!(lit >= r * r, "lit {lit}, r {r}");
    }

    #[test]
    fn all_person_mask_gives_no_nan_and_no_change() {
        let img = grey(400, 300, 0.3);
        let m = Plane::new(400, 300, 1.0f32);
        let l = applied(prepare(&img, &colour(), &m, 2.0));
        assert_eq!(l.coverage, 1.0);
        assert!(
            l.blurred
                .data
                .iter()
                .all(|p| p.iter().all(|v| v.is_finite()))
        );
        assert!(l.blurred.data.iter().all(|p| (p[1] - 0.3).abs() < 1e-3));
    }

    #[test]
    fn refined_mask_follows_luma_edge() {
        let (w, h) = (400, 300);
        let mut img = grey(w, h, 0.0);
        let mut m = Plane::new(w, h, 0.0f32);
        for y in 0..h {
            for x in 0..w {
                if x >= 200 {
                    img.set(x, y, [1.0; 3]);
                }
                m.set(x, y, ((x as f32 - 150.0) / 100.0).clamp(0.0, 1.0));
            }
        }
        let l = applied(prepare(&img, &colour(), &m, 2.0));
        let y = 150;
        let x = (0..l.mask.width - 1)
            .find(|&x| l.mask.get(x, y) < 0.5 && l.mask.get(x + 1, y) >= 0.5)
            .expect("a crossing");
        assert!((x as f32 - 200.0).abs() <= 6.0, "crossing at {x}");
    }
    /// The shipping geometry: a 256 x 256 mask stretched over a 1600 x 1200 picture, worked on at
    /// 1000 x 750.
    #[test]
    fn small_mask_on_a_large_picture_is_stretched_to_the_work_size() {
        let (w, h) = (1600, 1200);
        let mut img = grey(w, h, 0.0);
        for y in 0..h {
            for x in 0..w {
                let v = if (x / 8 + y / 8) % 2 == 0 { 0.8 } else { 0.2 };
                img.set(x, y, [v; 3]);
            }
        }
        let n = 256;
        let mut m = Plane::new(n, n, 0.0f32);
        for y in 0..n {
            for x in 0..n {
                let (dx, dy) = ((x as f32 - 127.5) / 60.0, (y as f32 - 127.5) / 90.0);
                if dx * dx + dy * dy <= 1.0 {
                    m.set(x, y, 1.0);
                }
            }
        }
        let l = applied(prepare(&img, &colour(), &m, 2.0));
        assert_eq!((l.mask.width, l.mask.height), (1000, 750));
        assert!(
            l.blurred
                .data
                .iter()
                .all(|p| p.iter().all(|v| v.is_finite()))
        );
        let work = downsample(&img, 1000, 750, &colour());
        // The person's centre is the picture's own; the background corner is blurred flat.
        assert_eq!(l.blurred.get(500, 375), work.get(500, 375));
        let bg = l.blurred.get(40, 40);
        assert!((bg[1] - 0.5).abs() < 0.1, "background blurred: {bg:?}");
    }
}
