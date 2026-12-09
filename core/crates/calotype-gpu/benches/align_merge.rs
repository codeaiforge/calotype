// SPDX-License-Identifier: Apache-2.0
//! Align + merge throughput per backend. CI runs it with `--quick` on a 2 MP burst and
//! uploads target/criterion; full 12 × 12 MP numbers come from `calotype bench` (docs/performance-budgets.md).

use calotype_align::AlignParams;
use calotype_gpu::{Backend, CpuBackend, WgpuBackend};
use calotype_image::bayer::luma_half;
use calotype_merge::MergeParams;
use criterion::{Criterion, criterion_group, criterion_main};
use std::borrow::Cow;

fn bench(c: &mut Criterion) {
    let frames = calotype_image::synth::fast_burst(1632, 1224, 12, 1);
    let mosaics: Vec<_> = frames.iter().map(|f| f.normalized()).collect();
    let lumas: Vec<_> = mosaics.iter().map(luma_half).collect();
    let params = MergeParams::with_noise([0.002, 0.0004]);

    let mut backends: Vec<Box<dyn Backend>> = vec![Box::new(CpuBackend)];
    if let Ok(g) = WgpuBackend::new() {
        backends.push(Box::new(g));
    }
    let mut group = c.benchmark_group("12x2MP");
    group.sample_size(10);
    for b in &backends {
        let offsets: Vec<_> = lumas
            .iter()
            .map(|l| b.align(&lumas[0], l, &AlignParams::default()))
            .collect();
        group.bench_function(format!("align/{}", b.name()), |bn| {
            bn.iter(|| {
                lumas
                    .iter()
                    .map(|l| b.align(&lumas[0], l, &AlignParams::default()))
                    .collect::<Vec<_>>()
            })
        });
        group.bench_function(format!("merge/{}", b.name()), |bn| {
            bn.iter(|| b.merge(&|i| Cow::Borrowed(&mosaics[i]), 0, &offsets, &params))
        });
    }
    group.finish();
}

criterion_group!(benches, bench);
criterion_main!(benches);
