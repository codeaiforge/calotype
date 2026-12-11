// SPDX-License-Identifier: Apache-2.0
//! Lens calibration (#36): find a printed or on-screen checkerboard in a frame, then fit the
//! radial distortion (`calotype_finish::lens::LensProfile`) that makes its rows and columns
//! straight again (the plumb-line method: straight lines in the world must be straight in the
//! photo). No focal length, board size or pose is needed.
//!
//! Detection: ChESS corner response (Bennett & Lasenby 2014) on a 16-sample ring, non-maximum
//! suppression, gradient-based sub-pixel refinement, then the corners are linked into the board's
//! grid by growing it from a seed, predicting each next corner from the last two.

use std::collections::{HashMap, VecDeque};

use calotype_finish::lens::{Frame, LensProfile};
use calotype_image::Plane;
use rayon::prelude::*;

/// The board: 10 × 7 squares, so 9 × 6 inner corners (docs/board).
pub const BOARD_COLS: usize = 9;
pub const BOARD_ROWS: usize = 6;

/// The board's inner corners in the image, row by row: `rows` rows of `cols` points.
#[derive(Clone, Debug, PartialEq)]
pub struct Grid {
    pub cols: usize,
    pub rows: usize,
    pub points: Vec<[f32; 2]>,
}

impl Grid {
    pub fn at(&self, c: usize, r: usize) -> [f32; 2] {
        self.points[r * self.cols + c]
    }

    /// Every row and every column: the straight lines of the board.
    pub fn lines(&self) -> Vec<Vec<[f32; 2]>> {
        let rows = (0..self.rows).map(|r| (0..self.cols).map(|c| self.at(c, r)).collect());
        let cols = (0..self.cols).map(|c| (0..self.rows).map(|r| self.at(c, r)).collect());
        rows.chain(cols).collect()
    }
}

/// ChESS ring: 16 samples at radius 5, clockwise from the top.
const RING: [(isize, isize); 16] = [
    (0, -5),
    (2, -5),
    (3, -3),
    (5, -2),
    (5, 0),
    (5, 2),
    (3, 3),
    (2, 5),
    (0, 5),
    (-2, 5),
    (-3, 3),
    (-5, 2),
    (-5, 0),
    (-5, -2),
    (-3, -3),
    (-2, -5),
];

/// Corner response; high at an X-junction of two dark and two light squares.
fn chess(luma: &Plane<f32>, x: usize, y: usize) -> f32 {
    let at =
        |dx: isize, dy: isize| luma.get((x as isize + dx) as usize, (y as isize + dy) as usize);
    let i: [f32; 16] = std::array::from_fn(|n| at(RING[n].0, RING[n].1));
    let sum: f32 = (0..4)
        .map(|n| ((i[n] + i[n + 8]) - (i[n + 4] + i[n + 12])).abs())
        .sum();
    let diff: f32 = (0..8).map(|n| (i[n] - i[n + 8]).abs()).sum();
    let ring_mean = i.iter().sum::<f32>() / 16.0;
    let local_mean = (at(0, 0) + at(-1, 0) + at(1, 0) + at(0, -1) + at(0, 1)) / 5.0;
    sum - diff - 16.0 * (ring_mean - local_mean).abs()
}

/// Weakest response kept, in luma units (0..1 images): a board corner scores about 2–4.
const MIN_RESPONSE: f32 = 0.6;
/// Non-maximum suppression radius, px.
const NMS: usize = 4;
const BORDER: usize = 8;

/// Corner candidates: local maxima of the ChESS response, refined to sub-pixel.
pub fn corners(luma: &Plane<f32>) -> Vec<[f32; 2]> {
    let (w, h) = (luma.width, luma.height);
    if w < 2 * BORDER + 1 || h < 2 * BORDER + 1 {
        return Vec::new();
    }
    let response: Vec<f32> = (0..w * h)
        .into_par_iter()
        .map(|i| {
            let (x, y) = (i % w, i / w);
            if x < BORDER || y < BORDER || x >= w - BORDER || y >= h - BORDER {
                0.0
            } else {
                chess(luma, x, y)
            }
        })
        .collect();
    (BORDER..h - BORDER)
        .into_par_iter()
        .flat_map_iter(|y| {
            let response = &response;
            (BORDER..w - BORDER).filter_map(move |x| {
                let v = response[y * w + x];
                if v < MIN_RESPONSE {
                    return None;
                }
                for yy in y - NMS..=y + NMS {
                    for xx in x - NMS..=x + NMS {
                        let o = response[yy * w + xx];
                        // Ties go to the first in scan order.
                        if o > v || (o == v && (yy, xx) < (y, x)) {
                            return None;
                        }
                    }
                }
                Some(refine(luma, [x as f32, y as f32]))
            })
        })
        .collect()
}

/// Sub-pixel corner: the point where every nearby gradient is perpendicular to the direction
/// towards it (Förstner; OpenCV's cornerSubPix), iterated.
fn refine(luma: &Plane<f32>, start: [f32; 2]) -> [f32; 2] {
    const R: isize = 4;
    let mut q = start;
    for _ in 0..6 {
        let (mut a, mut b, mut c, mut bx, mut by) = (0.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32);
        let (qx, qy) = (q[0].round() as isize, q[1].round() as isize);
        for dy in -R..=R {
            for dx in -R..=R {
                let (x, y) = (qx + dx, qy + dy);
                let gx = (luma.get_clamped(x + 1, y) - luma.get_clamped(x - 1, y)) / 2.0;
                let gy = (luma.get_clamped(x, y + 1) - luma.get_clamped(x, y - 1)) / 2.0;
                let wgt = (-((dx * dx + dy * dy) as f32) / (2.0 * 2.5 * 2.5)).exp();
                let (gxx, gxy, gyy) = (gx * gx * wgt, gx * gy * wgt, gy * gy * wgt);
                a += gxx;
                b += gxy;
                c += gyy;
                bx += gxx * x as f32 + gxy * y as f32;
                by += gxy * x as f32 + gyy * y as f32;
            }
        }
        let det = a * c - b * b;
        if det.abs() < 1e-12 {
            break;
        }
        let next = [(c * bx - b * by) / det, (a * by - b * bx) / det];
        if (next[0] - start[0]).abs() > 3.0 || (next[1] - start[1]).abs() > 3.0 {
            break; // ran off: keep the last good estimate
        }
        let moved = (next[0] - q[0]).abs() + (next[1] - q[1]).abs();
        q = next;
        if moved < 0.01 {
            break;
        }
    }
    q
}

/// Finds the board (`cols` × `rows` inner corners) in a luma image, or None.
pub fn detect(luma: &Plane<f32>, cols: usize, rows: usize) -> Option<Grid> {
    let pts = corners(luma);
    if pts.len() < cols * rows {
        return None;
    }
    // Seeds near the middle of the candidates first: the board is usually the densest part.
    let mean = pts
        .iter()
        .fold([0.0, 0.0], |m, p| [m[0] + p[0], m[1] + p[1]]);
    let mean = [mean[0] / pts.len() as f32, mean[1] / pts.len() as f32];
    let mut order: Vec<usize> = (0..pts.len()).collect();
    order.sort_by(|&a, &b| dist2(pts[a], mean).total_cmp(&dist2(pts[b], mean)));
    order
        .into_iter()
        .take(12)
        .find_map(|seed| grow(&pts, seed, cols, rows))
}

fn dist2(a: [f32; 2], b: [f32; 2]) -> f32 {
    (a[0] - b[0]).powi(2) + (a[1] - b[1]).powi(2)
}

fn sub(a: [f32; 2], b: [f32; 2]) -> [f32; 2] {
    [a[0] - b[0], a[1] - b[1]]
}

fn add(a: [f32; 2], b: [f32; 2]) -> [f32; 2] {
    [a[0] + b[0], a[1] + b[1]]
}

fn nearest(pts: &[[f32; 2]], to: [f32; 2], skip: &[usize]) -> Option<(usize, f32)> {
    pts.iter()
        .enumerate()
        .filter(|(i, _)| !skip.contains(i))
        .map(|(i, p)| (i, dist2(*p, to)))
        .min_by(|a, b| a.1.total_cmp(&b.1))
}

/// Grows a grid from `seed`, labelling corners (i, j); succeeds only with a complete board.
fn grow(pts: &[[f32; 2]], seed: usize, cols: usize, rows: usize) -> Option<Grid> {
    // Two non-parallel nearest neighbours give the first step in i and j.
    let mut by_dist: Vec<usize> = (0..pts.len()).filter(|&i| i != seed).collect();
    by_dist.sort_by(|&a, &b| dist2(pts[a], pts[seed]).total_cmp(&dist2(pts[b], pts[seed])));
    let a = *by_dist.first()?;
    let va = sub(pts[a], pts[seed]);
    let b = by_dist.iter().take(6).copied().find(|&c| {
        let v = sub(pts[c], pts[seed]);
        let cos = (va[0] * v[0] + va[1] * v[1])
            / (dist2(va, [0.0; 2]).sqrt() * dist2(v, [0.0; 2]).sqrt());
        cos.abs() < 0.5
    })?;
    let vb = sub(pts[b], pts[seed]);

    let mut label: HashMap<(i32, i32), usize> =
        HashMap::from([((0, 0), seed), ((1, 0), a), ((0, 1), b)]);
    let mut used = vec![seed, a, b];
    let mut queue: VecDeque<(i32, i32)> = VecDeque::from([(0, 0), (1, 0), (0, 1)]);
    while let Some((i, j)) = queue.pop_front() {
        let p = pts[label[&(i, j)]];
        for (di, dj) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
            let next = (i + di, j + dj);
            if label.contains_key(&next) {
                continue;
            }
            // Step from the corner behind; near the seed, the first steps.
            let step = match label.get(&(i - di, j - dj)) {
                Some(&back) => sub(p, pts[back]),
                None if di != 0 => [va[0] * di as f32, va[1] * di as f32],
                None => [vb[0] * dj as f32, vb[1] * dj as f32],
            };
            let pred = add(p, step);
            let tol = 0.3 * dist2(step, [0.0; 2]).sqrt();
            if let Some((k, d2)) = nearest(pts, pred, &used)
                && d2.sqrt() < tol
            {
                label.insert(next, k);
                used.push(k);
                queue.push_back(next);
            }
        }
        if label.len() > 2 * cols * rows {
            return None; // not a board: a repeating texture
        }
    }
    let (imin, imax) = (
        label.keys().map(|k| k.0).min()?,
        label.keys().map(|k| k.0).max()?,
    );
    let (jmin, jmax) = (
        label.keys().map(|k| k.1).min()?,
        label.keys().map(|k| k.1).max()?,
    );
    let (ni, nj) = ((imax - imin + 1) as usize, (jmax - jmin + 1) as usize);
    if label.len() != ni * nj {
        return None;
    }
    let get = |i: usize, j: usize| pts[label[&(imin + i as i32, jmin + j as i32)]];
    let points = if (ni, nj) == (cols, rows) {
        (0..rows)
            .flat_map(|r| (0..cols).map(move |c| get(c, r)))
            .collect()
    } else if (ni, nj) == (rows, cols) {
        (0..rows)
            .flat_map(|r| (0..cols).map(move |c| get(r, c)))
            .collect()
    } else {
        return None;
    };
    Some(Grid { cols, rows, points })
}

/// The fitted profile and how straight the board lines are without and with it: RMS distance of
/// the corners from their best straight line, as a share of the line's half-length.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Fit {
    pub profile: LensProfile,
    pub bend_before: f32,
    pub bend_after: f32,
    pub lines: usize,
}

/// Each corner's distance from its line's best fit, divided by the line's spread (scale-free, so
/// the fit cannot "win" by shrinking the image).
fn line_residuals(
    profile: &LensProfile,
    frame: &Frame,
    lines: &[Vec<[f32; 2]>],
    out: &mut Vec<f32>,
) {
    out.clear();
    for line in lines {
        let u: Vec<[f32; 2]> = line
            .iter()
            .map(|&p| profile.undistort(frame.to_norm(p)))
            .collect();
        let n = u.len() as f32;
        let m = u.iter().fold([0.0, 0.0], |a, p| add(a, *p));
        let m = [m[0] / n, m[1] / n];
        let (mut sxx, mut sxy, mut syy) = (0.0f32, 0.0f32, 0.0f32);
        for p in &u {
            let d = sub(*p, m);
            sxx += d[0] * d[0];
            sxy += d[0] * d[1];
            syy += d[1] * d[1];
        }
        // Principal direction of the points: the line.
        let angle = 0.5 * (2.0 * sxy).atan2(sxx - syy);
        let (dx, dy) = (angle.cos(), angle.sin());
        let spread = ((sxx + syy) / n).sqrt().max(1e-9);
        out.extend(u.iter().map(|p| {
            let d = sub(*p, m);
            (d[0] * -dy + d[1] * dx) / spread
        }));
    }
}

fn rms(v: &[f32]) -> f32 {
    (v.iter().map(|x| x * x).sum::<f32>() / v.len().max(1) as f32).sqrt()
}

/// Fits k1 and k2 so every board line seen in any view is straight (Levenberg–Marquardt with a
/// numeric Jacobian; two unknowns, so it converges in a few steps). `w` × `h` is the frame size
/// the grids were found in. None without at least three views.
pub fn fit(views: &[Grid], w: usize, h: usize) -> Option<Fit> {
    if views.len() < 3 {
        return None;
    }
    let frame = Frame::new(w, h);
    let lines: Vec<Vec<[f32; 2]>> = views.iter().flat_map(Grid::lines).collect();
    let mut r = Vec::new();
    let cost = |k: [f32; 2], r: &mut Vec<f32>| {
        line_residuals(&LensProfile { k1: k[0], k2: k[1] }, &frame, &lines, r);
        r.iter().map(|x| x * x).sum::<f32>()
    };
    let mut k = [0.0f32, 0.0];
    let mut c = cost(k, &mut r);
    let before = rms(&r);
    let mut lambda = 1e-3f32;
    let (mut r0, mut r1, mut r2) = (Vec::new(), Vec::new(), Vec::new());
    for _ in 0..60 {
        const H: f32 = 1e-4;
        cost(k, &mut r0);
        cost([k[0] + H, k[1]], &mut r1);
        cost([k[0], k[1] + H], &mut r2);
        // JᵀJ and Jᵀr for the two columns.
        let (mut a, mut b, mut d, mut g0, mut g1) = (0.0f32, 0.0f32, 0.0f32, 0.0f32, 0.0f32);
        for i in 0..r0.len() {
            let (j0, j1) = ((r1[i] - r0[i]) / H, (r2[i] - r0[i]) / H);
            a += j0 * j0;
            b += j0 * j1;
            d += j1 * j1;
            g0 += j0 * r0[i];
            g1 += j1 * r0[i];
        }
        let (a, d) = (a * (1.0 + lambda), d * (1.0 + lambda));
        let det = a * d - b * b;
        if det.abs() < 1e-20 {
            break;
        }
        let step = [-(d * g0 - b * g1) / det, -(a * g1 - b * g0) / det];
        let trial = [k[0] + step[0], k[1] + step[1]];
        let tc = cost(trial, &mut r);
        if tc < c {
            let done = (c - tc) < 1e-10 * c.max(1e-20);
            (k, c, lambda) = (trial, tc, lambda / 3.0);
            if done {
                break;
            }
        } else {
            lambda *= 3.0;
        }
    }
    cost(k, &mut r);
    Some(Fit {
        profile: LensProfile { k1: k[0], k2: k[1] },
        bend_before: before,
        bend_after: rms(&r),
        lines: lines.len(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Renders the 10 × 7 board (white margin of one square) as a distorted camera would see
    /// it: `size` px squares, top-left inner corner at `origin`, turned by `angle` radians, in
    /// undistorted pixels. Returns the image and the true distorted inner corners.
    fn render(
        w: usize,
        h: usize,
        p: &LensProfile,
        size: f32,
        origin: [f32; 2],
        angle: f32,
    ) -> (Plane<f32>, Vec<[f32; 2]>) {
        let frame = Frame::new(w, h);
        let (cs, sn) = (angle.cos(), angle.sin());
        // Board coordinates (in squares, inner corner (0,0) = board point (1,1)) ↔ undistorted px.
        let to_px = |bx: f32, by: f32| {
            [
                origin[0] + (bx * cs - by * sn) * size,
                origin[1] + (bx * sn + by * cs) * size,
            ]
        };
        let shade = |x: f32, y: f32| {
            let u = frame.to_px(p.undistort(frame.to_norm([x, y])));
            let (dx, dy) = (u[0] - origin[0], u[1] - origin[1]);
            let (bx, by) = (
                (dx * cs + dy * sn) / size + 1.0,
                (-dx * sn + dy * cs) / size + 1.0,
            );
            if !(-1.0..11.0).contains(&bx) || !(-1.0..8.0).contains(&by) {
                0.5
            } else if !(0.0..10.0).contains(&bx) || !(0.0..7.0).contains(&by) {
                0.9
            } else if (bx.floor() as i32 + by.floor() as i32) % 2 == 0 {
                0.1
            } else {
                0.9
            }
        };
        let data = (0..w * h)
            .into_par_iter()
            .map(|i| {
                let (x, y) = ((i % w) as f32, (i / w) as f32);
                // 3 × 3 supersampling: soft edges like a real lens.
                let mut s = 0.0;
                for sy in 0..3 {
                    for sx in 0..3 {
                        s += shade(x + (sx as f32 + 0.5) / 3.0, y + (sy as f32 + 0.5) / 3.0);
                    }
                }
                s / 9.0
            })
            .collect();
        let truth = (0..BOARD_ROWS)
            .flat_map(|r| (0..BOARD_COLS).map(move |c| (c, r)))
            .map(|(c, r)| {
                let u = to_px(c as f32, r as f32);
                let d = frame.to_px(p.distort(frame.to_norm(u)));
                // Pixel (x, y) covers [x, x+1): its centre is at x + 0.5.
                [d[0] - 0.5, d[1] - 0.5]
            })
            .collect();
        (Plane::from_vec(w, h, data), truth)
    }

    const TRUE: LensProfile = LensProfile {
        k1: -0.12,
        k2: 0.02,
    };

    #[test]
    fn finds_the_board_with_sub_pixel_corners() {
        let (img, truth) = render(640, 480, &TRUE, 28.0, [180.0, 150.0], 0.15);
        let grid = detect(&img, BOARD_COLS, BOARD_ROWS).expect("board found");
        // The labelling may start from any corner (the fit only needs rows and columns), so
        // match each true corner with the nearest found one.
        assert_eq!(grid.points.len(), truth.len());
        let worst = truth
            .iter()
            .map(|t| {
                grid.points
                    .iter()
                    .map(|p| dist2(*p, *t))
                    .fold(f32::MAX, f32::min)
                    .sqrt()
            })
            .fold(0.0f32, f32::max);
        assert!(worst < 0.25, "worst corner error {worst} px");
    }

    #[test]
    fn no_board_no_grid() {
        let flat = Plane::new(320, 240, 0.5f32);
        assert_eq!(detect(&flat, BOARD_COLS, BOARD_ROWS), None);
    }

    #[test]
    fn fits_the_distortion_from_boards_across_the_frame() {
        let (w, h) = (640, 480);
        // Board near the corners and edges, where the lens bends lines most.
        let poses = [
            ([40.0, 40.0], 0.05),
            ([360.0, 40.0], -0.1),
            ([40.0, 280.0], 0.1),
            ([360.0, 280.0], -0.05),
            ([200.0, 160.0], 0.3),
            ([60.0, 160.0], -0.2),
        ];
        let views: Vec<Grid> = poses
            .iter()
            .map(|&(o, a)| {
                detect(&render(w, h, &TRUE, 26.0, o, a).0, BOARD_COLS, BOARD_ROWS)
                    .expect("board found")
            })
            .collect();
        let f = fit(&views, w, h).unwrap();
        assert!((f.profile.k1 - TRUE.k1).abs() < 0.01, "{f:?}");
        // What is left is corner noise (~0.1 px on 26 px squares).
        assert!(f.bend_after < f.bend_before / 3.0, "{f:?}");
        assert_eq!(f.lines, 6 * (BOARD_ROWS + BOARD_COLS));
    }
}
