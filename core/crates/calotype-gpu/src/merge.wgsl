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
};

@group(0) @binding(0) var<uniform> P: Params;
@group(0) @binding(1) var<storage, read> ref_q: array<vec4<f32>>;
@group(0) @binding(2) var<storage, read> frame_q: array<vec4<f32>>;
@group(0) @binding(3) var<storage, read> offsets: array<vec2<f32>>;
@group(0) @binding(4) var<storage, read_write> warped: array<vec4<f32>>;
@group(0) @binding(5) var<storage, read_write> acc: array<vec4<f32>>;
@group(0) @binding(6) var<storage, read_write> wsum: array<f32>;

fn tile_at(tx: i32, ty: i32) -> vec2<f32> {
    let x = clamp(tx, 0, i32(P.tiles_x) - 1);
    let y = clamp(ty, 0, i32(P.tiles_y) - 1);
    return offsets[u32(y) * P.tiles_x + u32(x)];
}

// calotype_align::TileOffsets::at
fn offset_at(x: f32, y: f32) -> vec2<f32> {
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

fn frame_clamped(x: i32, y: i32) -> vec4<f32> {
    let cx = clamp(x, 0, i32(P.w) - 1);
    let cy = clamp(y, 0, i32(P.h) - 1);
    return frame_q[u32(cy) * P.w + u32(cx)];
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
    return luma(ref_q[u32(cy) * P.w + u32(cx)]);
}

fn warped_luma(x: i32, y: i32) -> f32 {
    let cx = clamp(x, 0, i32(P.w) - 1);
    let cy = clamp(y, 0, i32(P.h) - 1);
    return luma(warped[u32(cy) * P.w + u32(cx)]);
}

@compute @workgroup_size(8, 8)
fn warp(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= P.w || id.y >= P.h) {
        return;
    }
    let x = f32(id.x);
    let y = f32(id.y);
    let o = offset_at(x, y);
    warped[id.y * P.w + id.x] = bilinear(x + o.x, y + o.y);
}

// calotype_merge::robust_weights + accumulation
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
    let level = max(luma(ref_q[k]), 0.0);
    let v = max((P.noise_s * level + P.noise_o) * 0.5, 1e-10);
    let r = sq / 9.0 / v;
    let wt = clamp((P.zero_above - r) / (P.zero_above - P.full_below), 0.0, 1.0);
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
