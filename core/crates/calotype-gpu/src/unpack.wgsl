// SPDX-License-Identifier: Apache-2.0
// RAW16 → normalised 2×2 quads, as calotype_image::RawFrame::normalized then the merge's quads:
// (v - black[site]) / (white - black[site]), the same f32 operations, so the result is identical.

struct Unpack {
    // Size in quads; a raw row is 2 * w samples, packed two per u32.
    w: u32,
    h: u32,
    white: f32,
    _pad: u32,
    // Black level per 2×2 site (Cfa::site order: top-left, top-right, bottom-left, bottom-right).
    black: vec4<f32>,
};

@group(0) @binding(0) var<uniform> U: Unpack;
@group(0) @binding(1) var<storage, read> raw: array<u32>;
@group(0) @binding(2) var<storage, read_write> quads: array<vec4<f32>>;

@compute @workgroup_size(8, 8)
fn unpack(@builtin(global_invocation_id) id: vec3<u32>) {
    if (id.x >= U.w || id.y >= U.h) {
        return;
    }
    let top = raw[2u * id.y * U.w + id.x];
    let bottom = raw[(2u * id.y + 1u) * U.w + id.x];
    let v = vec4<f32>(
        f32(top & 0xffffu),
        f32(top >> 16u),
        f32(bottom & 0xffffu),
        f32(bottom >> 16u),
    );
    quads[id.y * U.w + id.x] = (v - U.black) / (vec4<f32>(U.white) - U.black);
}
