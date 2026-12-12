// SPDX-License-Identifier: Apache-2.0
// Tile alignment on the GPU (#111). Mirrors calotype-align (same candidates, same order, same
// ties) so the CPU backend serves as the reference; sums run in a different order, so results
// can differ by float rounding.
//
// Built for GPUs that read storage buffers slowly (the PowerVR BXM-8-256 reads ~0.7 G samples/s,
// M6.1): each sample is read from the buffer once per tile into workgroup memory, and every
// candidate offset is scored from there. One workgroup per tile does a whole pyramid level
// (guesses, integer search and, at the finest level, Lucas–Kanade refinement) in one dispatch;
// the coarser level's median is found on the GPU, so nothing is read back until the end.

// ---- Gaussian pyramid step: separable [1 4 6 4 1]/16 blur, keep every second pixel ----

struct Down {
    sw: u32,
    sh: u32,
    dw: u32,
    dh: u32,
};

@group(0) @binding(12) var<uniform> D: Down;
@group(0) @binding(6) var<storage, read> src: array<f32>;
@group(0) @binding(7) var<storage, read_write> dst: array<f32>;

// Output tile side, and the input it needs (2 × 16 + 3 with the blur's reach).
const DT = 16u;
const DIN = 35u;
var<workgroup> din: array<f32, 1225>;
// Horizontal pass: DIN rows × DT output columns.
var<workgroup> dmid: array<f32, 560>;

// The taps are spelled out: the PowerVR BXM-8-256 Vulkan driver miscompiles a dynamically
// indexed constant array (weights came out ~16× too small).
fn taps(a: f32, b: f32, c: f32, d: f32, e: f32) -> f32 {
    return 0.0625 * a + 0.25 * b + 0.375 * c + 0.25 * d + 0.0625 * e;
}

// One 16 × 16 output tile: src (sw × sh) → dst (dw × dh), both passes from workgroup memory.
// Edges clamp to the source plane, as Plane::get_clamped does.
@compute @workgroup_size(16, 16)
fn down(
    @builtin(workgroup_id) wg: vec3<u32>,
    @builtin(local_invocation_id) lid: vec3<u32>,
    @builtin(local_invocation_index) li: u32,
) {
    let ox = wg.x * DT;
    let oy = wg.y * DT;
    let ix0 = 2 * i32(ox) - 2;
    let iy0 = 2 * i32(oy) - 2;
    let lastx = i32(D.sw) - 1;
    let lasty = i32(D.sh) - 1;
    for (var i = li; i < DIN * DIN; i += 256u) {
        let x = clamp(ix0 + i32(i % DIN), 0, lastx);
        let y = clamp(iy0 + i32(i / DIN), 0, lasty);
        din[i] = src[u32(y) * D.sw + u32(x)];
    }
    workgroupBarrier();
    for (var i = li; i < DIN * DT; i += 256u) {
        let b = (i / DT) * DIN + 2u * (i % DT);
        dmid[i] = taps(din[b], din[b + 1u], din[b + 2u], din[b + 3u], din[b + 4u]);
    }
    workgroupBarrier();
    let x = ox + lid.x;
    let y = oy + lid.y;
    if (x < D.dw && y < D.dh) {
        let b = 2u * lid.y * DT + lid.x;
        dst[y * D.dw + x] = taps(
            dmid[b],
            dmid[b + DT],
            dmid[b + 2u * DT],
            dmid[b + 3u * DT],
            dmid[b + 4u * DT],
        );
    }
}

// ---- One pyramid level ----

struct Level {
    w: u32,
    h: u32,
    tiles_x: u32,
    tiles_y: u32,
    prev_tiles_x: u32,
    prev_tiles_y: u32,
    has_prev: u32,
    radius: i32,
    refine: u32,
    // Tiles of the coarser level (the median's input).
    prev_n: u32,
    _p0: u32,
    _p1: u32,
};

@group(0) @binding(0) var<uniform> L: Level;
@group(0) @binding(1) var<storage, read> ref_p: array<f32>;
@group(0) @binding(2) var<storage, read> frame_p: array<f32>;
// The coarser level's tile offsets.
@group(0) @binding(3) var<storage, read> prev: array<vec2<f32>>;
// This level's tile offsets.
@group(0) @binding(4) var<storage, read_write> out: array<vec2<f32>>;
// The coarser level's median offset ×2: read by `level`, written by `median`.
@group(0) @binding(5) var<storage, read> med: array<i32>;
@group(0) @binding(10) var<storage, read_write> med_out: array<i32>;

const TILE = 16u;
const GUESSES = 10u;
const REFINE_RANGE = 2.0;
// The frame window around the chosen guess: the largest search radius (4) on each side, one
// more column and row for bilinear sampling. The finest level searches ±2 and refines ±2 more.
const PAD = 4;
const WIN = 25u;
// Reference tile with a one-pixel border for the gradients.
const RT = 18u;
// Rows per search item; strips on the radius-2 fast path; columns per guess item.
const STRIP = 4u;
const FAST_STRIPS = 8u;
const SEG = 8u;

// Workgroup memory is kept small: on the desktop iGPU, 8 → 10.6 KB per workgroup nearly doubled
// the time (fewer workgroups resident to hide latency). Counts of pixels inside the frame are
// worked out, not summed.
var<workgroup> rt: array<f32, 324>;
var<workgroup> win: array<f32, 625>;
var<workgroup> cand: array<vec2<i32>, 10>;
// Indices of the distinct guesses, in order, and how many there are.
var<workgroup> uniq: array<u32, 10>;
var<workgroup> ucount: u32;
// Partial sums per (guess, row segment) or (candidate, strip).
var<workgroup> sh: array<f32, 324>;
var<workgroup> costs: array<f32, 81>;
var<workgroup> pick: vec2<i32>;
// The refinement's sums: one per invocation, then eight groups.
var<workgroup> red: array<vec4<f32>, 72>;

fn inf() -> f32 {
    return bitcast<f32>(0x7f800000u);
}

// Rust's f32::round: halves away from zero (WGSL's round() goes to even).
fn round_away(v: f32) -> i32 {
    return i32(sign(v) * floor(abs(v) + 0.5));
}

// Guess k of tile (tx, ty): the coarser level's median (k = 0), then its 3×3 tiles around the
// tile centre, row by row, ×2 for this scale.
fn guess_candidate(tx: u32, ty: u32, k: u32) -> vec2<i32> {
    if (k == 0u) {
        return vec2<i32>(med[0], med[1]);
    }
    let cx = i32((tx * TILE + TILE / 2u) / 2u / TILE) + i32(k - 1u) % 3 - 1;
    let cy = i32((ty * TILE + TILE / 2u) / 2u / TILE) + i32(k - 1u) / 3 - 1;
    let px = clamp(cx, 0, i32(L.prev_tiles_x) - 1);
    let py = clamp(cy, 0, i32(L.prev_tiles_y) - 1);
    let c = prev[u32(py) * L.prev_tiles_x + u32(px)];
    return vec2<i32>(round_away(c.x * 2.0), round_away(c.y * 2.0));
}

// Positions [a, b) along one axis, from `p0` over `len` (clipped to `size`), whose position
// shifted by `d` is inside [0, size).
fn span(p0: u32, len: u32, size: u32, d: i32) -> vec2<i32> {
    return vec2<i32>(max(i32(p0), -d), min(min(i32(p0 + len), i32(size)), i32(size) - d));
}

// Tile pixels whose frame pixel at offset d is inside the frame.
fn inside_count(x0: u32, y0: u32, d: vec2<i32>) -> f32 {
    let c = span(x0, TILE, L.w, d.x);
    let r = span(y0, TILE, L.h, d.y);
    return f32(max(c.y - c.x, 0) * max(r.y - r.x, 0));
}

// Squared differences over tile row `ly`, columns [c0, c0 + SEG) of the tile, at offset d,
// frame pixels only; the frame read from the storage buffer (guesses can be far apart). A fixed
// trip count with the bounds as a mask, so the loads can be issued together.
fn seg_buffer(x0: u32, y0: u32, ly: u32, c0: u32, d: vec2<i32>) -> f32 {
    let y = i32(y0 + ly);
    let fy = y + d.y;
    if (y >= i32(L.h) || fy < 0 || fy >= i32(L.h)) {
        return 0.0;
    }
    let c = span(x0 + c0, SEG, L.w, d.x);
    let rrow = (ly + 1u) * RT + 1u + c0;
    let frow = i32(u32(fy) * L.w) + i32(x0 + c0) + d.x;
    let last = i32(L.w * L.h) - 1;
    var s = 0.0;
    for (var j = 0; j < i32(SEG); j++) {
        let x = i32(x0 + c0) + j;
        let e = rt[rrow + u32(j)] - frame_p[u32(clamp(frow + j, 0, last))];
        s += select(0.0, e * e, x >= c.x && x < c.y);
    }
    return s;
}

// Squared differences over tile rows [r0, r1) at offset d, frame pixels only; the frame read
// from the window at `o`.
fn rows_window(x0: u32, y0: u32, r0: u32, r1: u32, d: vec2<i32>, o: vec2<i32>) -> f32 {
    let c = span(x0, TILE, L.w, d.x);
    var s = 0.0;
    for (var ly = r0; ly < r1; ly++) {
        let y = i32(y0 + ly);
        let fy = y + d.y;
        if (y >= i32(L.h) || fy < 0 || fy >= i32(L.h)) {
            continue;
        }
        let rrow = (ly + 1u) * RT + 1u;
        let wrow = i32(u32(fy - o.y) * WIN) + d.x - o.x;
        for (var x = c.x; x < c.y; x++) {
            let e = rt[rrow + u32(x) - x0] - win[u32(wrow + x)];
            s += e * e;
        }
    }
    return s;
}

// calotype_align::ssd from `count` partial sums at `base` and the pixels inside the frame: the
// mean squared difference over those, infinite when fewer than half the tile's are inside.
fn cost(base: u32, count: u32, n: f32, area: u32) -> f32 {
    var s = 0.0;
    for (var k = 0u; k < count; k++) {
        s += sh[base + k];
    }
    if (n * 2.0 < f32(area)) {
        return inf();
    }
    return s / n;
}

// The cheapest of the first `n` costs (strict <, the first minimum wins); `n` when all are
// infinite.
fn cheapest(n: u32) -> u32 {
    var best = n;
    var best_c = inf();
    for (var k = 0u; k < n; k++) {
        if (costs[k] < best_c) {
            best_c = costs[k];
            best = k;
        }
    }
    return best;
}

// Reference gradient and value at tile pixel `idx` (row-major in the tile): (gx, gy, r, inside).
fn grad(idx: u32, x0: u32, y0: u32) -> vec4<f32> {
    let px = idx % TILE;
    let py = idx / TILE;
    if (x0 + px >= L.w || y0 + py >= L.h) {
        return vec4<f32>(0.0);
    }
    let c = (py + 1u) * RT + px + 1u;
    return vec4<f32>(0.5 * (rt[c + 1u] - rt[c - 1u]), 0.5 * (rt[c + RT] - rt[c - RT]), rt[c], 1.0);
}

// The Gauss–Newton right-hand side at tile pixel `idx`: gradient × (bilinear frame − reference),
// the frame sampled from the window (calotype_image::bayer::sample_bilinear, clamped edges).
fn rhs(g: vec4<f32>, idx: u32, x0: u32, y0: u32, d: vec2<f32>, o: vec2<i32>) -> vec2<f32> {
    if (g.w == 0.0) {
        return vec2<f32>(0.0);
    }
    let x = f32(x0 + idx % TILE) + d.x;
    let y = f32(y0 + idx / TILE) + d.y;
    let fx0 = floor(x);
    let fy0 = floor(y);
    let fx = x - fx0;
    let fy = y - fy0;
    let i = u32(i32(fy0) - o.y) * WIN + u32(i32(fx0) - o.x);
    let v = (win[i] * (1.0 - fx) + win[i + 1u] * fx) * (1.0 - fy)
        + (win[i + WIN] * (1.0 - fx) + win[i + WIN + 1u] * fx) * fy;
    let e = v - g.z;
    return vec2<f32>(g.x * e, g.y * e);
}

// The radius-2 search over tile rows [2s, 2s + 2) for the five candidates of row dyi of the
// 5 × 5, all inside the frame: per row, 16 reference and 20 window samples are read once and
// kept in registers (a sliding run of five), instead of 2 × 16 reads per candidate. Writes the
// partial sum of candidate k = dyi × 5 + dxi, strip s, to sh[k × FAST_STRIPS + s].
fn search_r2(dyi: u32, s: u32) {
    var a0 = 0.0;
    var a1 = 0.0;
    var a2 = 0.0;
    var a3 = 0.0;
    var a4 = 0.0;
    for (var ly = 2u * s; ly < 2u * s + 2u; ly++) {
        let rrow = (ly + 1u) * RT + 1u;
        // Window row and column of tile pixel (0, ly) at offset g + (dxi − 2, dyi − 2), less dxi.
        let wrow = (ly + dyi + u32(PAD) - 2u) * WIN + u32(PAD) - 2u;
        var w0 = win[wrow];
        var w1 = win[wrow + 1u];
        var w2 = win[wrow + 2u];
        var w3 = win[wrow + 3u];
        for (var x = 0u; x < TILE; x++) {
            let w4 = win[wrow + x + 4u];
            let r = rt[rrow + x];
            let e0 = r - w0;
            let e1 = r - w1;
            let e2 = r - w2;
            let e3 = r - w3;
            let e4 = r - w4;
            a0 += e0 * e0;
            a1 += e1 * e1;
            a2 += e2 * e2;
            a3 += e3 * e3;
            a4 += e4 * e4;
            w0 = w1;
            w1 = w2;
            w2 = w3;
            w3 = w4;
        }
    }
    let k = dyi * 5u * FAST_STRIPS + s;
    sh[k] = a0;
    sh[k + FAST_STRIPS] = a1;
    sh[k + 2u * FAST_STRIPS] = a2;
    sh[k + 3u * FAST_STRIPS] = a3;
    sh[k + 4u * FAST_STRIPS] = a4;
}

// Sum over the workgroup of each invocation's `v`, the same in every invocation: eight
// invocations add eight partials each, then every invocation adds those eight. The same order
// everywhere, so all invocations hold the same bits. The group sums sit above the partials: the
// next call writes the partials again only after its first barrier, which every invocation
// reaches after reading these.
fn reduce(li: u32, v: vec4<f32>) -> vec4<f32> {
    red[li] = v;
    workgroupBarrier();
    if (li < 8u) {
        var s = vec4<f32>(0.0);
        for (var k = li * 8u; k < li * 8u + 8u; k++) {
            s += red[k];
        }
        red[64u + li] = s;
    }
    workgroupBarrier();
    var total = vec4<f32>(0.0);
    for (var k = 64u; k < 72u; k++) {
        total += red[k];
    }
    return total;
}

// One tile of one level: guesses, integer search, and refinement at the finest level.
@compute @workgroup_size(64)
fn level(@builtin(workgroup_id) wg: vec3<u32>, @builtin(local_invocation_index) li: u32) {
    let t = wg.y * L.tiles_x + wg.x;
    let x0 = wg.x * TILE;
    let y0 = wg.y * TILE;
    let area = (min(x0 + TILE, L.w) - x0) * (min(y0 + TILE, L.h) - y0);
    let strips = TILE / STRIP;

    // 1. The reference tile and its border (clamped), and the guesses.
    for (var i = li; i < RT * RT; i += 64u) {
        let x = clamp(i32(x0) - 1 + i32(i % RT), 0, i32(L.w) - 1);
        let y = clamp(i32(y0) - 1 + i32(i / RT), 0, i32(L.h) - 1);
        rt[i] = ref_p[u32(y) * L.w + u32(x)];
    }
    if (li < GUESSES && L.has_prev != 0u) {
        cand[li] = guess_candidate(wg.x, wg.y, li);
    }
    workgroupBarrier();

    // 2. The cheapest guess, the median first on ties (finer levels); (0, 0) at the coarsest.
    // A guess equal to an earlier one scores the same and cannot win a strict <: only the
    // distinct ones are scored, two half rows per invocation for one guess.
    if (L.has_prev != 0u) {
        if (li == 0u) {
            var u = 0u;
            for (var k = 0u; k < GUESSES; k++) {
                var seen = false;
                for (var j = 0u; j < k; j++) {
                    seen = seen || all(cand[j] == cand[k]);
                }
                if (!seen) {
                    uniq[u] = k;
                    u++;
                }
            }
            ucount = u;
        }
        let nu = workgroupUniformLoad(&ucount);
        let per = TILE * (TILE / SEG);
        for (var i = li; i < nu * per; i += 64u) {
            let d = cand[uniq[i / per]];
            let seg = i % per;
            let c0 = (seg % (TILE / SEG)) * SEG;
            sh[i] = seg_buffer(x0, y0, seg / (TILE / SEG), c0, d);
        }
        workgroupBarrier();
        if (li < nu) {
            costs[li] = cost(li * per, per, inside_count(x0, y0, cand[uniq[li]]), area);
        }
        workgroupBarrier();
        if (li == 0u) {
            // The median stays when every guess is infinite.
            let k = cheapest(nu);
            pick = cand[uniq[select(k, 0u, k == nu)]];
        }
    } else if (li == 0u) {
        pick = vec2<i32>(0);
    }
    let g = workgroupUniformLoad(&pick);

    // 3. The frame around the guess, clamped at the frame's edges.
    let o = vec2<i32>(i32(x0), i32(y0)) + g - vec2<i32>(PAD);
    for (var i = li; i < WIN * WIN; i += 64u) {
        let x = clamp(o.x + i32(i % WIN), 0, i32(L.w) - 1);
        let y = clamp(o.y + i32(i / WIN), 0, i32(L.h) - 1);
        win[i] = frame_p[u32(y) * L.w + u32(x)];
    }
    workgroupBarrier();

    // 4. Integer search around the guess: dy outer, dx inner. Partial sums per candidate and
    // strip: on the fast path (radius 2, every candidate inside the frame, almost every tile)
    // eight strips of two rows, otherwise four of four.
    let side = 2 * L.radius + 1;
    let n = u32(side * side);
    let fast = L.radius == 2 && x0 + TILE <= L.w && y0 + TILE <= L.h
        && all(vec2<i32>(i32(x0), i32(y0)) + g >= vec2<i32>(2))
        && i32(x0 + TILE) + g.x + 2 <= i32(L.w) && i32(y0 + TILE) + g.y + 2 <= i32(L.h);
    var parts = strips;
    if (fast) {
        parts = FAST_STRIPS;
        if (li < 5u * FAST_STRIPS) {
            search_r2(li / FAST_STRIPS, li % FAST_STRIPS);
        }
    } else {
        for (var i = li; i < n * strips; i += 64u) {
            let k = i32(i / strips);
            let r0 = (i % strips) * STRIP;
            let d = g + vec2<i32>(k % side, k / side) - vec2<i32>(L.radius);
            sh[i] = rows_window(x0, y0, r0, r0 + STRIP, d, o);
        }
    }
    workgroupBarrier();
    // A mild small-motion prior at the coarsest level.
    for (var k = li; k < n; k += 64u) {
        let d = g + vec2<i32>(i32(k) % side, i32(k) / side) - vec2<i32>(L.radius);
        var c = cost(k * parts, parts, inside_count(x0, y0, d), area);
        if (L.has_prev == 0u) {
            c *= 1.0 + 0.05 * f32(d.x * d.x + d.y * d.y);
        }
        costs[k] = c;
    }
    workgroupBarrier();
    // The guess stays when every candidate is infinite.
    if (li == 0u) {
        let k = cheapest(n);
        var best = g;
        if (k < n) {
            best = g + vec2<i32>(i32(k) % side, i32(k) / side) - vec2<i32>(L.radius);
        }
        pick = best;
    }
    let start_i = workgroupUniformLoad(&pick);
    if (L.refine == 0u) {
        if (li == 0u) {
            out[t] = vec2<f32>(start_i);
        }
        return;
    }

    // 5. calotype_align::refine: Gauss–Newton on the regularised structure tensor. Each
    // invocation takes four pixels; all hold the same sums, so the same step.
    let g0 = grad(li, x0, y0);
    let g1 = grad(li + 64u, x0, y0);
    let g2 = grad(li + 128u, x0, y0);
    let g3 = grad(li + 192u, x0, y0);
    let hl = vec3<f32>(g0.x * g0.x, g0.x * g0.y, g0.y * g0.y)
        + vec3<f32>(g1.x * g1.x, g1.x * g1.y, g1.y * g1.y)
        + vec3<f32>(g2.x * g2.x, g2.x * g2.y, g2.y * g2.y)
        + vec3<f32>(g3.x * g3.x, g3.x * g3.y, g3.y * g3.y);
    let hs = reduce(li, vec4<f32>(hl, 0.0));
    let lambda = 1e-3 * (hs.x + hs.z) + 1e-9;
    let hxx = hs.x + lambda;
    let hxy = hs.y;
    let hyy = hs.z + lambda;
    let det = hxx * hyy - hxy * hxy;
    let start = vec2<f32>(start_i);
    var d = start;
    var done = false;
    for (var it = 0u; it < 4u; it++) {
        var b = vec2<f32>(0.0);
        if (!done) {
            b = rhs(g0, li, x0, y0, d, o) + rhs(g1, li + 64u, x0, y0, d, o)
                + rhs(g2, li + 128u, x0, y0, d, o) + rhs(g3, li + 192u, x0, y0, d, o);
        }
        let bs = reduce(li, vec4<f32>(b, 0.0, 0.0));
        if (!done) {
            let step = vec2<f32>(
                -(hyy * bs.x - hxy * bs.y) / det,
                -(hxx * bs.y - hxy * bs.x) / det,
            );
            d = clamp(d + step, start - vec2<f32>(REFINE_RANGE), start + vec2<f32>(REFINE_RANGE));
            done = abs(step.x) + abs(step.y) < 1e-3;
        }
    }
    if (li == 0u) {
        out[t] = d;
    }
}

// ---- The coarser level's median offset, for the next level's first guess ----

// Coarse offsets are whole pixels (refinement runs only at the finest level) within ±BINS / 2
// (checked by the caller), so a histogram gives calotype_align's select_nth median exactly.
const BINS = 256u;
var<workgroup> hist: array<atomic<u32>, 512>;

@compute @workgroup_size(256)
fn median(@builtin(local_invocation_index) li: u32) {
    atomicStore(&hist[li], 0u);
    atomicStore(&hist[BINS + li], 0u);
    workgroupBarrier();
    let half = i32(BINS / 2u);
    for (var i = li; i < L.prev_n; i += 256u) {
        let o = prev[i];
        atomicAdd(&hist[u32(clamp(i32(o.x) + half, 0, i32(BINS) - 1))], 1u);
        atomicAdd(&hist[BINS + u32(clamp(i32(o.y) + half, 0, i32(BINS) - 1))], 1u);
    }
    workgroupBarrier();
    if (li < 2u) {
        // The element at sorted index n / 2.
        let m = L.prev_n / 2u;
        var acc = 0u;
        var b = 0u;
        for (; b < BINS - 1u; b++) {
            acc += atomicLoad(&hist[li * BINS + b]);
            if (acc > m) {
                break;
            }
        }
        med_out[li] = (i32(b) - half) * 2;
    }
}
