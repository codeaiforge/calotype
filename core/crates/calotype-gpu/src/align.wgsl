// SPDX-License-Identifier: Apache-2.0
// Tile alignment on the GPU. Mirrors calotype-align (same candidates, same order, same ties) so
// the CPU backend serves as the reference; sums run in a different order, so results can differ
// by float rounding. A level is a few barrier-free passes (partial sums per tile strip and
// candidate, then a per-tile pick); only refinement reduces within a workgroup. On the PowerVR
// BXM-8-256 a workgroup reduction per candidate ran ~4× slower than the CPU.

// ---- Gaussian pyramid step: separable [1 4 6 4 1]/16 blur, keep every second pixel ----

struct Down {
    sw: u32,
    sh: u32,
    dw: u32,
    dh: u32,
};

@group(0) @binding(5) var<uniform> D: Down;
@group(0) @binding(6) var<storage, read> src: array<f32>;
@group(0) @binding(7) var<storage, read_write> dst: array<f32>;

// The taps are spelled out: the PowerVR BXM-8-256 Vulkan driver miscompiles a dynamically
// indexed constant array (weights came out ~16× too small).
fn taps(a: f32, b: f32, c: f32, d: f32, e: f32) -> f32 {
    return 0.0625 * a + 0.25 * b + 0.375 * c + 0.25 * d + 0.0625 * e;
}

// Horizontal pass at the output columns: src (sw × sh) → dst (dw × sh).
@compute @workgroup_size(8, 8)
fn down_h(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= D.dw || id.y >= D.sh) {
        return;
    }
    let row = id.y * D.sw;
    let x = 2 * i32(id.x);
    let last = i32(D.sw) - 1;
    dst[id.y * D.dw + id.x] = taps(
        src[row + u32(clamp(x - 2, 0, last))],
        src[row + u32(clamp(x - 1, 0, last))],
        src[row + u32(clamp(x, 0, last))],
        src[row + u32(clamp(x + 1, 0, last))],
        src[row + u32(clamp(x + 2, 0, last))],
    );
}

// Vertical pass at the output rows: src (dw × sh) → dst (dw × dh).
@compute @workgroup_size(8, 8)
fn down_v(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= D.dw || id.y >= D.dh) {
        return;
    }
    let y = 2 * i32(id.y);
    let last = i32(D.sh) - 1;
    dst[id.y * D.dw + id.x] = taps(
        src[u32(clamp(y - 2, 0, last)) * D.dw + id.x],
        src[u32(clamp(y - 1, 0, last)) * D.dw + id.x],
        src[u32(clamp(y, 0, last)) * D.dw + id.x],
        src[u32(clamp(y + 1, 0, last)) * D.dw + id.x],
        src[u32(clamp(y + 2, 0, last)) * D.dw + id.x],
    );
}

// ---- One pyramid level: candidate guesses, integer search, Lucas–Kanade refinement ----

struct Level {
    w: u32,
    h: u32,
    tile: u32,
    tiles_x: u32,
    prev_tile: u32,
    prev_tiles_x: u32,
    prev_tiles_y: u32,
    has_prev: u32,
    radius: i32,
    refine: u32,
    med_x: i32,
    med_y: i32,
};

@group(0) @binding(0) var<uniform> L: Level;
@group(0) @binding(1) var<storage, read> ref_p: array<f32>;
@group(0) @binding(2) var<storage, read> frame_p: array<f32>;
@group(0) @binding(3) var<storage, read> prev: array<vec2<f32>>;
// Tile offsets of this level: the integer search result, then refined in place.
@group(0) @binding(4) var<storage, read_write> out: array<vec2<f32>>;
// Partial sums (squared differences, pixels inside the frame) per candidate, tile and strip.
@group(0) @binding(8) var<storage, read_write> parts: array<vec2<f32>>;
// The chosen guess per tile: the integer search's centre.
@group(0) @binding(9) var<storage, read_write> guess: array<vec2<i32>>;

// A tile is summed in STRIPS strips of TILE / STRIPS rows, one invocation each.
const TILE = 16u;
const STRIPS = 4u;
const GUESSES = 10u;
const REFINE_RANGE = 2.0;

fn inf() -> f32 {
    return bitcast<f32>(0x7f800000u);
}

// Rust's f32::round: halves away from zero (WGSL's round() goes to even).
fn round_away(v: f32) -> i32 {
    return i32(sign(v) * floor(abs(v) + 0.5));
}

fn tiles_y() -> u32 {
    return (L.h + L.tile - 1u) / L.tile;
}

fn tile_count() -> u32 {
    return L.tiles_x * tiles_y();
}

fn side() -> i32 {
    return 2 * L.radius + 1;
}

// Guess k of a tile: the coarser level's median (k = 0), then its 3×3 tiles around the tile
// centre, row by row, ×2 for this scale.
fn guess_candidate(t: u32, k: u32) -> vec2<i32> {
    if (k == 0u) {
        return vec2<i32>(L.med_x, L.med_y);
    }
    let x0 = (t % L.tiles_x) * L.tile;
    let y0 = (t / L.tiles_x) * L.tile;
    let cx = i32((x0 + L.tile / 2u) / 2u / L.prev_tile) + i32(k - 1u) % 3 - 1;
    let cy = i32((y0 + L.tile / 2u) / 2u / L.prev_tile) + i32(k - 1u) / 3 - 1;
    let px = clamp(cx, 0, i32(L.prev_tiles_x) - 1);
    let py = clamp(cy, 0, i32(L.prev_tiles_y) - 1);
    let c = prev[u32(py) * L.prev_tiles_x + u32(px)];
    return vec2<i32>(round_away(c.x * 2.0), round_away(c.y * 2.0));
}

// Search candidate k of a tile: dy outer, dx inner, around the guess.
fn search_candidate(t: u32, k: u32) -> vec2<i32> {
    let s = side();
    return guess[t] + vec2<i32>(i32(k) % s, i32(k) / s) - vec2<i32>(L.radius);
}

// Squared differences and count over one strip of tile t at offset d, frame pixels only.
fn strip_sums(t: u32, strip: u32, d: vec2<i32>) -> vec2<f32> {
    let x0 = (t % L.tiles_x) * L.tile;
    let y0 = (t / L.tiles_x) * L.tile + strip * (TILE / STRIPS);
    let x1 = min(x0 + L.tile, L.w);
    let y1 = min(y0 + TILE / STRIPS, L.h);
    var s = 0.0;
    var n = 0.0;
    for (var y = y0; y < y1; y++) {
        let fy = i32(y) + d.y;
        if (fy < 0 || fy >= i32(L.h)) {
            continue;
        }
        for (var x = x0; x < x1; x++) {
            let fx = i32(x) + d.x;
            if (fx >= 0 && fx < i32(L.w)) {
                let e = ref_p[y * L.w + x] - frame_p[u32(fy) * L.w + u32(fx)];
                s += e * e;
                n += 1.0;
            }
        }
    }
    return vec2<f32>(s, n);
}

// calotype_align::ssd of tile t for candidate c from its strips: the mean squared difference
// over the tile pixels inside the frame, infinite when fewer than half are.
fn tile_cost(t: u32, c: u32) -> f32 {
    var sum = vec2<f32>(0.0);
    let base = (c * tile_count() + t) * STRIPS;
    for (var k = 0u; k < STRIPS; k++) {
        sum += parts[base + k];
    }
    let x0 = (t % L.tiles_x) * L.tile;
    let y0 = (t / L.tiles_x) * L.tile;
    let area = (min(x0 + L.tile, L.w) - x0) * (min(y0 + L.tile, L.h) - y0);
    if (sum.y * 2.0 < f32(area)) {
        return inf();
    }
    return sum.x / sum.y;
}

// Pass 1 (finer levels): partial sums for the guesses. x: tile × strip, y: guess.
@compute @workgroup_size(64)
fn guess_strips(@builtin(global_invocation_id) id: vec3<u32>) {
    let t = id.x / STRIPS;
    if (t >= tile_count()) {
        return;
    }
    parts[(id.y * tile_count() + t) * STRIPS + id.x % STRIPS] =
        strip_sums(t, id.x % STRIPS, guess_candidate(t, id.y));
}

// Pass 2 (finer levels): the cheapest guess per tile, the median first on ties.
@compute @workgroup_size(64)
fn guess_pick(@builtin(global_invocation_id) id: vec3<u32>) {
    let t = id.x;
    if (t >= tile_count()) {
        return;
    }
    var best = 0u;
    var best_c = tile_cost(t, 0u);
    for (var k = 1u; k < GUESSES; k++) {
        let c = tile_cost(t, k);
        if (c < best_c) {
            best_c = c;
            best = k;
        }
    }
    guess[t] = guess_candidate(t, best);
}

// Pass 3: partial sums for the integer search. x: tile × strip, y: candidate.
@compute @workgroup_size(64)
fn search_strips(@builtin(global_invocation_id) id: vec3<u32>) {
    let t = id.x / STRIPS;
    if (t >= tile_count()) {
        return;
    }
    parts[(id.y * tile_count() + t) * STRIPS + id.x % STRIPS] =
        strip_sums(t, id.x % STRIPS, search_candidate(t, id.y));
}

// Pass 4: the cheapest candidate per tile (a mild small-motion prior at the coarsest level).
// Strict < as on the CPU: the first minimum wins, the guess stays when all are infinite.
@compute @workgroup_size(64)
fn search_pick(@builtin(global_invocation_id) id: vec3<u32>) {
    let t = id.x;
    if (t >= tile_count()) {
        return;
    }
    var best = guess[t];
    var best_c = inf();
    let n = u32(side() * side());
    for (var k = 0u; k < n; k++) {
        let d = search_candidate(t, k);
        var c = tile_cost(t, k);
        if (L.has_prev == 0u) {
            c *= 1.0 + 0.05 * f32(d.x * d.x + d.y * d.y);
        }
        if (c < best_c) {
            best_c = c;
            best = d;
        }
    }
    out[t] = vec2<f32>(best);
}

// ---- Pass 5 (finest level): Lucas–Kanade refinement, one workgroup per tile ----

const N = 256u;

var<workgroup> red: array<vec4<f32>, N>;
var<workgroup> total: vec4<f32>;

// Sum of `v` over the workgroup, the same for every invocation (uniform).
fn reduce(li: u32, v: vec4<f32>) -> vec4<f32> {
    red[li] = v;
    workgroupBarrier();
    for (var s = N / 2u; s > 0u; s >>= 1u) {
        if (li < s) {
            red[li] += red[li + s];
        }
        workgroupBarrier();
    }
    if (li == 0u) {
        total = red[0];
    }
    return workgroupUniformLoad(&total);
}

fn ref_clamped(x: i32, y: i32) -> f32 {
    return ref_p[u32(clamp(y, 0, i32(L.h) - 1)) * L.w + u32(clamp(x, 0, i32(L.w) - 1))];
}

fn frame_clamped(x: i32, y: i32) -> f32 {
    return frame_p[u32(clamp(y, 0, i32(L.h) - 1)) * L.w + u32(clamp(x, 0, i32(L.w) - 1))];
}

// calotype_image::bayer::sample_bilinear
fn bilinear(x: f32, y: f32) -> f32 {
    let x0 = floor(x);
    let y0 = floor(y);
    let fx = x - x0;
    let fy = y - y0;
    let ix = i32(x0);
    let iy = i32(y0);
    let a = frame_clamped(ix, iy);
    let b = frame_clamped(ix + 1, iy);
    let c = frame_clamped(ix, iy + 1);
    let d = frame_clamped(ix + 1, iy + 1);
    return (a * (1.0 - fx) + b * fx) * (1.0 - fy) + (c * (1.0 - fx) + d * fx) * fy;
}

// calotype_align::refine: Gauss–Newton on the regularised structure tensor.
@compute @workgroup_size(16, 16)
fn refine(
    @builtin(workgroup_id) wg: vec3<u32>,
    @builtin(local_invocation_id) lid: vec3<u32>,
    @builtin(local_invocation_index) li: u32,
) {
    let t = wg.y * L.tiles_x + wg.x;
    let p = vec2<i32>(i32(wg.x * L.tile + lid.x), i32(wg.y * L.tile + lid.y));
    let inside = p.x < i32(L.w) && p.y < i32(L.h);
    var r = 0.0;
    var gx = 0.0;
    var gy = 0.0;
    if (inside) {
        r = ref_p[u32(p.y) * L.w + u32(p.x)];
        gx = 0.5 * (ref_clamped(p.x + 1, p.y) - ref_clamped(p.x - 1, p.y));
        gy = 0.5 * (ref_clamped(p.x, p.y + 1) - ref_clamped(p.x, p.y - 1));
    }
    let start = out[t];
    let hs = reduce(li, vec4<f32>(gx * gx, gx * gy, gy * gy, 0.0));
    let lambda = 1e-3 * (hs.x + hs.z) + 1e-9;
    let hxx = hs.x + lambda;
    let hxy = hs.y;
    let hyy = hs.z + lambda;
    let det = hxx * hyy - hxy * hxy;
    var d = start;
    for (var it = 0; it < 4; it++) {
        var b = vec4<f32>(0.0);
        if (inside) {
            let e = bilinear(f32(p.x) + d.x, f32(p.y) + d.y) - r;
            b = vec4<f32>(gx * e, gy * e, 0.0, 0.0);
        }
        let bs = reduce(li, b);
        let step = vec2<f32>(-(hyy * bs.x - hxy * bs.y) / det, -(hxx * bs.y - hxy * bs.x) / det);
        d = clamp(d + step, start - vec2<f32>(REFINE_RANGE), start + vec2<f32>(REFINE_RANGE));
        if (abs(step.x) + abs(step.y) < 1e-3) {
            break;
        }
    }
    if (li == 0u) {
        out[t] = d;
    }
}
