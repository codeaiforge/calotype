// SPDX-License-Identifier: Apache-2.0
//! Align + merge throughput per backend. CI runs it with `--quick` on a 2 MP burst and
//! uploads target/criterion; full 12 × 12 MP numbers come from `calotype bench` (docs/performance-budgets.md).
//! Align is timed on 3 and 12 frames (the fewest and most a photo merges, #96).

use calotype_align::AlignParams;
use calotype_gpu::{Backend, CpuBackend, WgpuBackend};
use calotype_image::RawFrame;
use calotype_merge::MergeParams;
use criterion::{Criterion, criterion_group, criterion_main};

fn bench(c: &mut Criterion) {
    let frames = calotype_image::synth::fast_burst(1632, 1224, 12, 1);
    let refs: Vec<_> = frames.iter().collect();
    let lumas: Vec<_> = frames.iter().map(RawFrame::luma_half).collect();
    let params = MergeParams::with_noise([0.002, 0.0004]);

    let mut backends: Vec<Box<dyn Backend>> = vec![Box::new(CpuBackend)];
    if let Ok(g) = WgpuBackend::new() {
        backends.push(Box::new(g));
    }
    let mut group = c.benchmark_group("3x2MP");
    group.sample_size(10);
    for b in &backends {
        group.bench_function(format!("align/{}", b.name()), |bn| {
            bn.iter(|| b.align_burst(&lumas[..3], 0, &AlignParams::default()))
        });
    }
    group.finish();
    let mut group = c.benchmark_group("12x2MP");
    group.sample_size(10);
    for b in &backends {
        let offsets = b.align_burst(&lumas, 0, &AlignParams::default());
        let sharp = calotype_merge::sharpness_weights(&lumas, 0, &offsets, &params);
        group.bench_function(format!("sharpness_weights/{}", b.name()), |bn| {
            bn.iter(|| calotype_merge::sharpness_weights(&lumas, 0, &offsets, &params))
        });
        group.bench_function(format!("align/{}", b.name()), |bn| {
            bn.iter(|| b.align_burst(&lumas, 0, &AlignParams::default()))
        });
        group.bench_function(format!("merge/{}", b.name()), |bn| {
            bn.iter(|| b.merge(&refs, 0, &offsets, &sharp, &params))
        });
    }
    group.finish();
}

criterion_group!(benches, bench);
criterion_main!(benches);
