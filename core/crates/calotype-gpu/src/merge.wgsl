// SPDX-License-Identifier: Apache-2.0
// Robust merge on the GPU. Mirrors calotype-merge exactly (same operations, same order) so the
// CPU backend can serve as the reference. One invocation per half-resolution pixel; each
// pixel holds the four CFA sites of one Bayer quad as a vec4 (site order (x&1) + 2*(y&1)).

struct Params {
    w: u32,
    h: u32,
    tile: u32,
    tiles_x: u32,
    tiles_y: u32,
    _p0: u32,
    _p1: u32,
    _p2: u32,
    noise_s: f32,
    noise_o: f32,
    full_below: f32,
    zero_above: f32,
    // The frame's black level per CFA site and white level.
    black: vec4<f32>,
    white: f32,
    _p3: u32,
    _p4: u32,
    _p5: u32,
};

@group(0) @binding(0) var<uniform> P: Params;
@group(0) @binding(1) var<storage, read> ref_q: array<vec4<f32>>;
// The frame as uploaded: RAW16, two samples per u32, a raw row is 2 * w samples.
@group(0) @binding(2) var<storage, read> frame_raw: array<u32>;
// Per tile: the offset (xy) and the frame's sharpness weight (z), calotype_merge::sharpness_weights.
@group(0) @binding(3) var<storage, read> offsets: array<vec4<f32>>;
@group(0) @binding(4) var<storage, read_write> warped: array<vec4<f32>>;
@group(0) @binding(5) var<storage, read_write> acc: array<vec4<f32>>;
@group(0) @binding(6) var<storage, read_write> wsum: array<f32>;
// Lumas of the reference (once per burst) and of the warped frame: the robust weight reads a
// 3×3 neighbourhood of each, so f32 planes load a quarter of the bytes of the quads.
@group(0) @binding(7) var<storage, read_write> ref_l: array<f32>;
@group(0) @binding(8) var<storage, read_write> warped_l: array<f32>;

fn tile_at(tx: i32, ty: i32) -> vec4<f32> {
    let x = clamp(tx, 0, i32(P.tiles_x) - 1);
    let y = clamp(ty, 0, i32(P.tiles_y) - 1);
    return offsets[u32(y) * P.tiles_x + u32(x)];
}

// calotype_align::TileOffsets::at (xy) and calotype_merge::tile_value_at (z)
fn offset_at(x: f32, y: f32) -> vec4<f32> {
    let t = f32(P.tile);
    let gx = (x + 0.5) / t - 0.5;
    let gy = (y + 0.5) / t - 0.5;
    let x0 = floor(gx);
    let y0 = floor(gy);
    let fx = gx - x0;
    let fy = gy - y0;
    let ix = i32(x0);
    let iy = i32(y0);
    let a = tile_at(ix, iy);
    let b = tile_at(ix + 1, iy);
    let c = tile_at(ix, iy + 1);
    let d = tile_at(ix + 1, iy + 1);
    return (a * (1.0 - fx) + b * fx) * (1.0 - fy) + (c * (1.0 - fx) + d * fx) * fy;
}

// One quad of the frame, normalised as calotype_image::RawFrame::normalized does (same f32
// operations as unpack.wgsl).
fn frame_clamped(x: i32, y: i32) -> vec4<f32> {
    let cx = u32(clamp(x, 0, i32(P.w) - 1));
    let cy = u32(clamp(y, 0, i32(P.h) - 1));
    let top = frame_raw[2u * cy * P.w + cx];
    let bottom = frame_raw[(2u * cy + 1u) * P.w + cx];
    let v = vec4<f32>(
        f32(top & 0xffffu),
        f32(top >> 16u),
        f32(bottom & 0xffffu),
        f32(bottom >> 16u),
    );
    return (v - P.black) / (vec4<f32>(P.white) - P.black);
}

// calotype_image::bayer::sample_bilinear, on all four sites at once
fn bilinear(x: f32, y: f32) -> vec4<f32> {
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

fn luma(v: vec4<f32>) -> f32 {
    return 0.25 * (v.x + v.y + v.z + v.w);
}

fn ref_luma(x: i32, y: i32) -> f32 {
    let cx = clamp(x, 0, i32(P.w) - 1);
    let cy = clamp(y, 0, i32(P.h) - 1);
    return ref_l[u32(cy) * P.w + u32(cx)];
}

fn warped_luma(x: i32, y: i32) -> f32 {
    let cx = clamp(x, 0, i32(P.w) - 1);
    let cy = clamp(y, 0, i32(P.h) - 1);
    return warped_l[u32(cy) * P.w + u32(cx)];
}

// Before the first frame: the accumulator starts as the reference with weight 1.
@compute @workgroup_size(64)
fn prepare(@builtin(global_invocation_id) id: vec3<u32>) {
    let k = id.x;
    if (k >= P.w * P.h) {
        return;
    }
    ref_l[k] = luma(ref_q[k]);
    acc[k] = ref_q[k];
    wsum[k] = 1.0;
}

@compute @workgroup_size(8, 8)
fn warp(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= P.w || id.y >= P.h) {
        return;
    }
    let x = f32(id.x);
    let y = f32(id.y);
    let o = offset_at(x, y).xy;
    let v = bilinear(x + o.x, y + o.y);
    warped[id.y * P.w + id.x] = v;
    warped_l[id.y * P.w + id.x] = luma(v);
}

// calotype_merge::robust_weights (times the sharpness weight) + accumulation
@compute @workgroup_size(8, 8)
fn accumulate(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= P.w || id.y >= P.h) {
        return;
    }
    let x = i32(id.x);
    let y = i32(id.y);
    var sq = 0.0;
    for (var j = -1; j <= 1; j++) {
        for (var i = -1; i <= 1; i++) {
            let d = ref_luma(x + i, y + j) - warped_luma(x + i, y + j);
            sq += d * d;
        }
    }
    let k = id.y * P.w + id.x;
    let level = max(ref_l[k], 0.0);
    let v = max((P.noise_s * level + P.noise_o) * 0.5, 1e-10);
    let r = sq / 9.0 / v;
    let robust = clamp((P.zero_above - r) / (P.zero_above - P.full_below), 0.0, 1.0);
    let wt = robust * offset_at(f32(id.x), f32(id.y)).z;
    acc[k] += wt * warped[k];
    wsum[k] += wt;
}

@compute @workgroup_size(64)
fn normalize(@builtin(global_invocation_id) id: vec3<u32>) {
    let k = id.x;
    if (k >= P.w * P.h) {
        return;
    }
    acc[k] = acc[k] / wsum[k];
}
