# ADR-0004: GPU compute via wgpu with a mandatory CPU fallback
- Status: accepted (2026-12-10, evidence below)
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

## Evidence (2026-12-10, Redmi Note 14 5G, IMG BXM-8-256 on Vulkan)
- The self-test passes: GPU merge matches the CPU within 1.6e-6 (limit 1e-3), and merge runs on
  the GPU in the app (1.2–1.3 s, against 5.5 s on the CPU).
- The fallback earned its place. The phone's Vulkan driver miscompiles a dynamically indexed
  constant array. The pyramid shader that relied on one produced wrong results, the self-test caught
  it, and develop carried on on the CPU, slower but correct, until the shader was fixed (#52).
- Running the GPU is decided per kernel by measurement. The GPU alignment kernels match the CPU
  but are about 4× slower on this GPU, so alignment stays on the CPU there
  (docs/performance-budgets.md, M6.1).
- #111 rebuilt the alignment kernels around workgroup memory and gates them with their own
  self-test ([ADR-0033](0033-align-on-the-gpu.md)).
