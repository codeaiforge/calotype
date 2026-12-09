# ADR-0003: Rust for the image-processing core
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
Align/merge/demosaic need near-C performance, memory safety and a fast desktop iteration loop on real DNG bursts.

## Decision
Cargo workspace `core/` with crates per stage; the same `calotype-pipeline` runs in `calotype-cli` (desktop) and on Android via `calotype-ffi`.

## Consequences
### Positive
- safety, speed, desktop testing

### Negative
- JNI/FFI boundary and a second toolchain (cargo-ndk in CI).

## Alternatives considered
- C++ (unsafe by default)
- Kotlin/JVM (GC pauses, no SIMD control)
- Halide DSL (powerful but harder to staff; can be revisited for kernels).
