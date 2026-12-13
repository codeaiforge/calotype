// SPDX-License-Identifier: Apache-2.0
//! Tile-based coarse-to-fine alignment (after Hasinoff et al. 2016).
//!
//! Works on any single-channel plane; the pipeline passes half-resolution luma
//! ([`calotype_image::bayer::luma_half`]). Offsets are in that plane's pixels:
//! reference pixel `p` matches frame pixel `p + offset(p)`.

use calotype_image::Plane;
use calotype_image::bayer::sample_bilinear;
use rayon::prelude::*;

#[derive(Clone, Debug)]
pub struct AlignParams {
    /// Pyramid levels including full resolution.
    pub levels: usize,
    /// Tile size at the finest level.
    pub tile: usize,
    /// Tile size at coarser levels.
    pub coarse_tile: usize,
    /// Search radius at the coarsest level, and at every finer level.
    pub coarse_radius: i32,
    pub fine_radius: i32,
}

impl Default for AlignParams {
    fn default() -> Self {
        Self {
            levels: 4,
            tile: 16,
            coarse_tile: 16,
            coarse_radius: 4,
            // ±1 here lowers the chart golden to SSIM 0.93; ±2 keeps it at ≥0.98.
            fine_radius: 2,
        }
    }
}

/// Per-tile offsets on a regular grid of non-overlapping tiles.
#[derive(Clone, Debug, PartialEq)]
pub struct TileOffsets {
    pub tile: usize,
    pub tiles_x: usize,
    pub tiles_y: usize,
    /// Row-major, `[dx, dy]` per tile.
    pub offsets: Vec<[f32; 2]>,
}

impl TileOffsets {
    pub fn zero(width: usize, height: usize, tile: usize) -> Self {
        let (tx, ty) = (width.div_ceil(tile).max(1), height.div_ceil(tile).max(1));
        Self {
            tile,
            tiles_x: tx,
            tiles_y: ty,
            offsets: vec![[0.0; 2]; tx * ty],
        }
    }

    #[inline]
    fn tile_at(&self, tx: isize, ty: isize) -> [f32; 2] {
        let tx = tx.clamp(0, self.tiles_x as isize - 1) as usize;
        let ty = ty.clamp(0, self.tiles_y as isize - 1) as usize;
        self.offsets[ty * self.tiles_x + tx]
    }

    /// Offset at pixel (x, y), bilinearly interpolated between tile centres so the
    /// motion field has no seams at tile borders.
    pub fn at(&self, x: f32, y: f32) -> [f32; 2] {
        let t = self.tile as f32;
        let (gx, gy) = ((x + 0.5) / t - 0.5, (y + 0.5) / t - 0.5);
        let (x0, y0) = (gx.floor(), gy.floor());
        let (fx, fy) = (gx - x0, gy - y0);
        let (x0, y0) = (x0 as isize, y0 as isize);
        let (a, b) = (self.tile_at(x0, y0), self.tile_at(x0 + 1, y0));
        let (c, d) = (self.tile_at(x0, y0 + 1), self.tile_at(x0 + 1, y0 + 1));
        std::array::from_fn(|k| {
            (a[k] * (1.0 - fx) + b[k] * fx) * (1.0 - fy) + (c[k] * (1.0 - fx) + d[k] * fx) * fy
        })
    }
}

/// Gaussian pyramid step: separable [1 4 6 4 1]/16 blur, then keep every second pixel.
fn downsample(p: &Plane<f32>) -> Plane<f32> {
    const K: [f32; 5] = [1.0 / 16.0, 4.0 / 16.0, 6.0 / 16.0, 4.0 / 16.0, 1.0 / 16.0];
    let (w, h) = ((p.width / 2).max(1), (p.height / 2).max(1));
    // Horizontal pass at the output columns only. Rows are independent: one task per row.
    let mut tmp = Plane::new(w, p.height, 0.0);
    tmp.data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, v) in row.iter_mut().enumerate() {
            *v = (0..5)
                .map(|k| K[k] * p.get_clamped(2 * x as isize + k as isize - 2, y as isize))
                .sum();
        }
    });
    let mut out = Plane::new(w, h, 0.0);
    out.data.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
        for (x, v) in row.iter_mut().enumerate() {
            *v = (0..5)
                .map(|k| K[k] * tmp.get_clamped(x as isize, 2 * y as isize + k as isize - 2))
                .sum();
        }
    });
    out
}

fn pyramid(p: &Plane<f32>, levels: usize) -> Vec<Plane<f32>> {
    let mut v = vec![p.clone()];
    for _ in 1..levels {
        let next = downsample(v.last().unwrap());
        v.push(next);
    }
    v
}

/// Mean squared difference between the reference tile at (x0, y0) and the frame tile at
/// (x0 + dx, y0 + dy), over the pixels that land inside the frame. Infinite when less than
/// half the tile does: clamped edge pixels must never win the search.
fn ssd(r: &Plane<f32>, f: &Plane<f32>, x0: usize, y0: usize, size: usize, dx: i32, dy: i32) -> f32 {
    let (x1, y1) = ((x0 + size).min(r.width), (y0 + size).min(r.height));
    let (fx0, fy0) = (x0 as isize + dx as isize, y0 as isize + dy as isize);
    let inside = fx0 >= 0
        && fy0 >= 0
        && fx0 as usize + (x1 - x0) <= f.width
        && fy0 as usize + (y1 - y0) <= f.height;
    if inside {
        // Fast path, almost every tile: whole rows, eight lanes so the loop vectorises.
        let w = x1 - x0;
        let mut lanes = [0.0f32; 8];
        let mut tail = 0.0f32;
        for y in y0..y1 {
            let rr = &r.data[y * r.width + x0..][..w];
            let fr = &f.data[(fy0 as usize + y - y0) * f.width + fx0 as usize..][..w];
            let ((rc, rt), (fc, ft)) = (rr.as_chunks::<8>(), fr.as_chunks::<8>());
            for (a, b) in rt.iter().zip(ft) {
                tail += (a - b) * (a - b);
            }
            for (a, b) in rc.iter().zip(fc) {
                for k in 0..8 {
                    let d = a[k] - b[k];
                    lanes[k] += d * d;
                }
            }
        }
        return (lanes.iter().sum::<f32>() + tail) / ((y1 - y0) * w) as f32;
    }
    let (mut s, mut n) = (0.0f32, 0usize);
    for y in y0..y1 {
        let fy = y as isize + dy as isize;
        if fy < 0 || fy >= f.height as isize {
            continue;
        }
        for x in x0..x1 {
            let fx = x as isize + dx as isize;
            if fx < 0 || fx >= f.width as isize {
                continue;
            }
            let d = r.get(x, y) - f.get(fx as usize, fy as usize);
            s += d * d;
            n += 1;
        }
    }
    if n * 2 < (x1 - x0) * (y1 - y0) {
        f32::INFINITY
    } else {
        s / n as f32
    }
}

/// How far refinement may move from the integer search result, in pixels. Along a diagonal
/// valley of the cost surface the integer minimum can sit 1.5 px from the true offset.
const REFINE_RANGE: f32 = 2.0;

/// Lucas–Kanade refinement of an integer offset: a few Gauss–Newton steps on the bilinearly
/// sampled frame. The structure tensor is regularised, so along a direction without texture
/// (aperture problem) the offset stays at the integer search result.
fn refine(
    r: &Plane<f32>,
    f: &Plane<f32>,
    x0: usize,
    y0: usize,
    size: usize,
    start: [f32; 2],
) -> [f32; 2] {
    let (x1, y1) = ((x0 + size).min(r.width), (y0 + size).min(r.height));
    // Reference gradients and values, computed once per tile (inverse-compositional style).
    let mut px = Vec::with_capacity((x1 - x0) * (y1 - y0));
    let (mut hxx, mut hxy, mut hyy) = (0.0f32, 0.0f32, 0.0f32);
    for y in y0..y1 {
        for x in x0..x1 {
            let (xi, yi) = (x as isize, y as isize);
            let gx = 0.5 * (r.get_clamped(xi + 1, yi) - r.get_clamped(xi - 1, yi));
            let gy = 0.5 * (r.get_clamped(xi, yi + 1) - r.get_clamped(xi, yi - 1));
            hxx += gx * gx;
            hxy += gx * gy;
            hyy += gy * gy;
            px.push((x as f32, y as f32, gx, gy, r.get(x, y)));
        }
    }
    let lambda = 1e-3 * (hxx + hyy) + 1e-9;
    let (hxx, hyy) = (hxx + lambda, hyy + lambda);
    let det = hxx * hyy - hxy * hxy;
    let mut d = start;
    for _ in 0..4 {
        let (mut bx, mut by) = (0.0f32, 0.0f32);
        for &(x, y, gx, gy, v) in &px {
            let e = sample_bilinear(f, x + d[0], y + d[1]) - v;
            bx += gx * e;
            by += gy * e;
        }
        let step = [-(hyy * bx - hxy * by) / det, -(hxx * by - hxy * bx) / det];
        d = [
            (d[0] + step[0]).clamp(start[0] - REFINE_RANGE, start[0] + REFINE_RANGE),
            (d[1] + step[1]).clamp(start[1] - REFINE_RANGE, start[1] + REFINE_RANGE),
        ];
        if step[0].abs() + step[1].abs() < 1e-3 {
            break;
        }
    }
    d
}

/// Aligns `frame` to `reference` (same size). Returns integer-searched, sub-pixel-refined
/// offsets for each finest-level tile.
pub fn align(reference: &Plane<f32>, frame: &Plane<f32>, params: &AlignParams) -> TileOffsets {
    assert_eq!(
        (reference.width, reference.height),
        (frame.width, frame.height),
        "size mismatch"
    );
    let levels = params.levels.max(1);
    align_pyramids(&pyramid(reference, levels), &pyramid(frame, levels), params)
}

/// Aligns every plane of a burst to `planes[reference]`. Same results as [`align`] per frame,
/// with the reference pyramid built once and the reference itself left at zero offset (what
/// aligning it with itself gives).
pub fn align_burst(
    planes: &[Plane<f32>],
    reference: usize,
    params: &AlignParams,
) -> Vec<TileOffsets> {
    let aligner = Aligner::new(&planes[reference], params);
    planes
        .iter()
        .enumerate()
        .map(|(i, f)| {
            if i == reference {
                aligner.zero()
            } else {
                aligner.align(f)
            }
        })
        .collect()
}

/// Aligns frames to one reference one at a time, its pyramid built once: the same offsets as
/// [`align_burst`], for a caller that merges each frame while the next is aligned (ADR-0042).
pub struct Aligner {
    rp: Vec<Plane<f32>>,
    params: AlignParams,
}

impl Aligner {
    pub fn new(reference: &Plane<f32>, params: &AlignParams) -> Self {
        Self {
            rp: pyramid(reference, params.levels.max(1)),
            params: params.clone(),
        }
    }

    /// The reference's own offsets: zero everywhere.
    pub fn zero(&self) -> TileOffsets {
        TileOffsets::zero(self.rp[0].width, self.rp[0].height, self.params.tile)
    }

    pub fn align(&self, frame: &Plane<f32>) -> TileOffsets {
        let r = &self.rp[0];
        assert_eq!(
            (r.width, r.height),
            (frame.width, frame.height),
            "size mismatch"
        );
        align_pyramids(
            &self.rp,
            &pyramid(frame, self.params.levels.max(1)),
            &self.params,
        )
    }
}

fn align_pyramids(rp: &[Plane<f32>], fp: &[Plane<f32>], params: &AlignParams) -> TileOffsets {
    let levels = rp.len();

    // Coarse to fine: `prev` holds the previous (coarser) level's result.
    let mut prev: Option<TileOffsets> = None;
    for lvl in (0..levels).rev() {
        let (r, f) = (&rp[lvl], &fp[lvl]);
        let tile = if lvl == 0 {
            params.tile
        } else {
            params.coarse_tile
        };
        let radius = if prev.is_none() {
            params.coarse_radius
        } else {
            params.fine_radius
        };
        let mut out = TileOffsets::zero(r.width, r.height, tile);
        let tiles_x = out.tiles_x;
        // The median offset of the coarser level is a robust extra candidate for every tile.
        let median = prev.as_ref().map(|p| {
            let med = |k: usize| {
                let mut v: Vec<f32> = p.offsets.iter().map(|o| o[k]).collect();
                let m = v.len() / 2;
                (*v.select_nth_unstable_by(m, f32::total_cmp).1 * 2.0).round() as i32
            };
            (med(0), med(1))
        });
        out.offsets.par_iter_mut().enumerate().for_each(|(i, o)| {
            let (x0, y0) = ((i % tiles_x) * tile, (i / tiles_x) * tile);
            // Candidate guesses: the offsets of the coarse tile under this tile's centre and of
            // its 8 neighbours (×2 for the finer scale). Scoring them protects against one
            // bad coarse tile (e.g. at a border) leaking into its neighbours.
            let (gx, gy) = match prev.as_ref() {
                None => (0, 0),
                Some(p) => {
                    let (cx, cy) = ((x0 + tile / 2) / 2 / p.tile, (y0 + tile / 2) / 2 / p.tile);
                    let (mx, my) = median.expect("set with prev");
                    let mut best = (ssd(r, f, x0, y0, tile, mx, my), mx, my);
                    for j in -1..=1isize {
                        for i in -1..=1isize {
                            let c = p.tile_at(cx as isize + i, cy as isize + j);
                            let (dx, dy) =
                                ((c[0] * 2.0).round() as i32, (c[1] * 2.0).round() as i32);
                            let cost = ssd(r, f, x0, y0, tile, dx, dy);
                            if cost < best.0 {
                                best = (cost, dx, dy);
                            }
                        }
                    }
                    (best.1, best.2)
                }
            };
            let mut best = (f32::INFINITY, gx, gy);
            // At the coarsest level, a mild prior for small motion: hand shake between burst
            // frames is small, and repetitive texture can otherwise win with a far-away match.
            let coarsest = prev.is_none();
            for dy in gy - radius..=gy + radius {
                for dx in gx - radius..=gx + radius {
                    let mut c = ssd(r, f, x0, y0, tile, dx, dy);
                    if coarsest {
                        c *= 1.0 + 0.05 * (dx * dx + dy * dy) as f32;
                    }
                    if c < best.0 {
                        best = (c, dx, dy);
                    }
                }
            }
            let (_, bx, by) = best;
            *o = if lvl == 0 {
                refine(r, f, x0, y0, tile, [bx as f32, by as f32])
            } else {
                [bx as f32, by as f32]
            };
        });
        prev = Some(out);
    }
    prev.expect("at least one level")
}

/// A gradient counts towards [`sharpness`] only above this many times the energy noise alone
/// gives it on average. With luma noise variance `v` (the mosaic's model ÷ 4, the luma averaging
/// four samples), each central difference has variance `2v`, so for noise alone
/// `(gx² + gy²) / 2v` follows χ² with 2 degrees of freedom: 99 % of it stays below 9.21, i.e.
/// below 4.6 × the mean noise energy `4v` (#100).
pub const WEAK_GRADIENT: f32 = 4.6;

/// Gradient energy of a half-size luma plane: the mean squared central difference, counting only
/// gradients stronger than noise ([`WEAK_GRADIENT`] × what the noise model `noise` = (S, O) on
/// normalised samples, variance S·x + O, predicts at the pixel's level). Without the floor a
/// noisier frame scores as sharper, and in dim light noise outweighs the detail. Higher is
/// sharper.
pub fn sharpness(p: &Plane<f32>, noise: [f32; 2]) -> f32 {
    let mut s = 0.0f64;
    for y in 1..p.height.saturating_sub(1) {
        for x in 1..p.width.saturating_sub(1) {
            let gx = p.get(x + 1, y) - p.get(x - 1, y);
            let gy = p.get(x, y + 1) - p.get(x, y - 1);
            let g = gx * gx + gy * gy;
            let floor = WEAK_GRADIENT * (noise[0] * p.get(x, y).max(0.0) + noise[1]).max(0.0);
            if g > floor {
                s += g as f64;
            }
        }
    }
    (s / (p.width * p.height).max(1) as f64) as f32
}

#[cfg(test)]
mod tests {
    use super::*;
    use calotype_image::synth::{Scene, Waves};
    use proptest::prelude::*;

    #[test]
    fn align_burst_matches_align_per_frame() {
        let scene = Waves::new(3);
        let planes: Vec<_> = [[0.0, 0.0], [1.3, -2.1], [-3.4, 0.6]]
            .iter()
            .map(|&s| render(&scene, 96, 64, s))
            .collect();
        let p = AlignParams::default();
        for r in 0..planes.len() {
            let burst = align_burst(&planes, r, &p);
            for (f, got) in planes.iter().zip(&burst) {
                assert_eq!(*got, align(&planes[r], f, &p));
            }
        }
    }

    /// Renders the scene's luma with the frame displaced by `shift` (analytically, no resampling).
    fn render(scene: &Waves, w: usize, h: usize, shift: [f32; 2]) -> Plane<f32> {
        let mut p = Plane::new(w, h, 0.0);
        for y in 0..h {
            for x in 0..w {
                p.set(x, y, scene.rgb(x as f32 + shift[0], y as f32 + shift[1])[1]);
            }
        }
        p
    }

    proptest! {
        #![proptest_config(ProptestConfig::with_cases(48))]

        /// Milestone M2 acceptance: known synthetic shifts are recovered within ±0.25 px.
        #[test]
        fn recovers_known_shift(dx in -12.0f32..12.0, dy in -12.0f32..12.0, seed in 0u64..1000) {
            let scene = Waves::new(seed);
            let (w, h) = (384, 320); // coarsest level 48×40, like a small real frame
            let reference = render(&scene, w, h, [0.0, 0.0]);
            let frame = render(&scene, w, h, [dx, dy]);
            let off = align(&reference, &frame, &AlignParams::default());
            // frame(x) = reference(x + shift), so reference(p) = frame(p - shift).
            let expect = [-dx, -dy];
            // Ignore border tiles, where clamping hides part of the shifted content.
            for ty in 1..off.tiles_y - 1 {
                for tx in 1..off.tiles_x - 1 {
                    let o = off.offsets[ty * off.tiles_x + tx];
                    prop_assert!((o[0] - expect[0]).abs() <= 0.25 && (o[1] - expect[1]).abs() <= 0.25,
                        "tile ({tx},{ty}): got {o:?}, expected {expect:?}");
                }
            }
        }
    }

    /// Regression: alignment refined only within ±1 px of the integer search result, which
    /// sits 1.5 px off here, on a diagonal valley of the cost surface (proptest seed 810).
    #[test]
    fn refines_past_a_diagonal_cost_valley() {
        let scene = Waves::new(810);
        let reference = render(&scene, 384, 320, [0.0, 0.0]);
        let frame = render(&scene, 384, 320, [4.742_69, 6.456_412]);
        let off = align(&reference, &frame, &AlignParams::default());
        let o = off.offsets[13 * off.tiles_x + 13];
        assert!(
            (o[0] + 4.742_69).abs() <= 0.25 && (o[1] + 6.456_412).abs() <= 0.25,
            "{o:?}"
        );
    }

    #[test]
    fn interpolated_field_is_constant_for_constant_offsets() {
        let mut t = TileOffsets::zero(64, 64, 16);
        t.offsets.iter_mut().for_each(|o| *o = [1.5, -2.0]);
        assert_eq!(t.at(0.0, 0.0), [1.5, -2.0]);
        assert_eq!(t.at(37.3, 50.9), [1.5, -2.0]);
    }

    #[test]
    fn sharper_plane_scores_higher() {
        let sharp = render(&Waves::new(1), 64, 64, [0.0, 0.0]);
        let mut blurred = sharp.clone();
        for y in 0..64isize {
            for x in 0..64isize {
                let s: f32 = (-2..=2)
                    .flat_map(|j| (-2..=2).map(move |i| (i, j)))
                    .map(|(i, j)| sharp.get_clamped(x + i, y + j))
                    .sum();
                blurred.set(x as usize, y as usize, s / 25.0);
            }
        }
        assert!(sharpness(&sharp, [0.0; 2]) > sharpness(&blurred, [0.0; 2]));
        assert_eq!(sharpness(&Plane::new(8, 8, 0.3), [0.0; 2]), 0.0);
    }

    /// Noise alone barely scores once weak gradients are ignored, and more noise no longer makes
    /// a blurred frame look sharper than a clean sharp one.
    #[test]
    fn noise_does_not_count_as_detail() {
        let (w, h) = (128, 128);
        // A deterministic hash in place of a RNG: uniform in [-0.5, 0.5), SD 1/√12.
        let hash = |x: usize, y: usize, k: u32| {
            let mut v =
                (x as u32).wrapping_mul(0x9E37_79B1) ^ (y as u32).wrapping_mul(0x85EB_CA77) ^ k;
            v ^= v >> 15;
            v = v.wrapping_mul(0x2C1B_3C6D);
            v ^= v >> 12;
            (v as f32 / u32::MAX as f32) - 0.5
        };
        let sigma = 0.02f32;
        // Luma = mean of four samples: its SD is half the samples'.
        let noisy = |p: &Plane<f32>, k: u32| {
            let mut q = p.clone();
            for y in 0..h {
                for x in 0..w {
                    let n = hash(x, y, k) * 12f32.sqrt() * sigma / 2.0;
                    q.set(x, y, p.get(x, y) + n);
                }
            }
            q
        };
        let model = [0.0, sigma * sigma];
        let flat = noisy(&Plane::new(w, h, 0.3), 1);
        let edges = render(&Waves::new(1), w, h, [0.0, 0.0]);
        // Gaussian noise would keep (1 + 4.6)·e^-4.6 ≈ 6 % of its energy; this bounded noise less.
        assert!(sharpness(&flat, model) < 0.06 * sharpness(&flat, [0.0; 2]));
        assert!(sharpness(&flat, model) < 0.01 * sharpness(&edges, model));
        let mut blurred = edges.clone();
        for y in 0..h as isize {
            for x in 0..w as isize {
                let s: f32 = (-2..=2)
                    .flat_map(|j| (-2..=2).map(move |i| (i, j)))
                    .map(|(i, j)| edges.get_clamped(x + i, y + j))
                    .sum();
                blurred.set(x as usize, y as usize, s / 25.0);
            }
        }
        let (sharp_n, blurred_n) = (noisy(&edges, 2), noisy(&blurred, 3));
        assert!(sharpness(&sharp_n, model) > sharpness(&blurred_n, model));
    }
}
