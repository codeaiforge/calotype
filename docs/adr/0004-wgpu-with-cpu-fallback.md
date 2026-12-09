# ADR-0004: GPU compute via wgpu with a mandatory CPU fallback
- Status: proposed (pending CamProbe GPU test results)
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
The Dimensity 7025 has an IMG BXM-8-256 GPU; mid-range Vulkan drivers can be buggy. CamProbe test 13 measures GLES compute throughput and checks GPU results against the CPU.

## Decision
`calotype-gpu` exposes one `Backend` trait; `WgpuBackend` (Vulkan, then GLES) is used when a startup self-test passes, otherwise `CpuBackend` (Rayon + NEON).

## Consequences
### Positive
- portability across phones

### Negative
- two implementations per kernel (the CPU one doubles as the reference for tests).

## Alternatives considered
_None recorded._
