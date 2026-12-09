# ADR-0013: Deviations from the scaffold specification
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
The repository was bootstrapped from a scaffold specification (v0.1, 2026-12-09), a one-off brief that is not kept in the repository; its content now lives in the files it described and in the GitHub milestones. It said: where a requirement conflicts with a tool's current reality, choose the current equivalent and record why. Each deviation is small, so they are collected here instead of one ADR each. Add a row when a new one is made.

## Decision

| # | Spec says | We did | Why |
|---|---|---|---|
| 1 | overview.md §5.4 copied verbatim | Quoted one node label: `H["White balance + CCM\n(ML illuminant)"]` | Mermaid fails to parse parentheses inside an unquoted `[...]` label, so the diagram would not render. Text is unchanged. |
| 2 | ADRs 0001–0012 verbatim | Spec wording kept, placed under the MADR template headings; missing sections say "None recorded" | The spec asks for both verbatim text and the MADR format. |
| 3 | `rust-toolchain.toml` pins "stable" | Pinned to an exact stable release (see docs/VERSIONS.md) | Reproducible builds; a bare `stable` floats. |
| 4 | `core/` has a `benches/` directory | Criterion benches live in each crate's own `benches/`; `core/benches/` holds a README pointing to them | Cargo runs benches per package; a workspace-root bench folder needs a separate package for no gain. |
| 5 | Synthetic bursts live in `core/testdata/` | Synthetic bursts are generated in the tests from a seed; `testdata/` holds real-capture placeholders and goldens | Generated data cannot drift from its generator and costs no repository space. |
| 6 | CI has four jobs from M0 | Jobs are added when their code exists (rust + licence-headers at M0; native-android and android at M4/M6) | "CI passes on empty modules": a job with nothing to build would fail rather than pass. |
| 7 | README.md copied verbatim | Added a "Why it matters" section after the status line | Requested by the owner on 2026-12-09. |
| 8 | `calotype-gpu` Backend runs align and merge on the GPU | `WgpuBackend` runs the merge in WGSL; alignment uses the CPU code in both backends | The merge touches every pixel of every frame; alignment is search-heavy and its CPU time is acceptable on desktop. Move it once on-device profiling (M6) shows it dominates. |
| 9 | Design system from the "canvas tokens"; screens from the design canvas | The Figma file is the single source of truth; `docs/ui-design.md` indexes it; spec M4 and M7 rows link Figma | ADR-0014. |
| 10 | compileSdk 36 | compileSdk 37.1; targetSdk stays 36 | The current Compose BOM (2026.12.00) refuses to build against less than 37.1. compileSdk only decides which APIs are visible at compile time; runtime behaviour follows targetSdk. |
| 11 | `android/baselineprofile/` module (Macrobenchmark) for the cold-start budget | Not added. Cold start is measured on a `benchmark` build type of the app itself (R8, not debuggable, debug-signed), timed to the first camera frame via `reportFullyDrawn` and step logs | HyperOS blocks the first USB install of every new package (docs/device-notes), which a separate benchmark APK is; the app-side measurement needs no extra install. Revisit for baseline profiles if Compose start-up becomes the bottleneck. |
| 12 | (not in the spec) | `android/konsist/`, a plain JVM module, holds the FSD architecture tests; `./gradlew konsistTest` runs them | Konsist tests read every module's sources, so they belong to no FSD slice. |
| 13 | Figma Back button 44×44 | 48×48 touch target, same look | fsd-guide rule 7 (touch targets ≥ 48 dp); the button has no background, so nothing visible changes. Figma should be updated to 48. |
| 14 | Rust crates `lk-*` and the CLI `lk` | `calotype-*` and `calotype`; history rewritten on 2026-12-09 so every commit uses the new names | "lk" came from the project's earlier working name; the product, app and repository are Calotype. |

## Consequences
### Positive
- Each departure from the spec is visible in one place.
### Negative
- The spec and this repository differ in the listed points; readers of the spec must check this ADR.

## Alternatives considered
- One ADR per deviation: more files for decisions of one line each.
