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

## Consequences
### Positive
- Each departure from the spec is visible in one place.
### Negative
- The spec and this repository differ in the listed points; readers of the spec must check this ADR.

## Alternatives considered
- One ADR per deviation: more files for decisions of one line each.
