# ADR-0001: Native Android with Kotlin + Jetpack Compose for UI
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
The app needs Camera2-level control (RAW bursts, manual exposure, hidden camera IDs), a 120 Hz, low-latency UI and full TalkBack support for Assist mode.

## Decision
Kotlin + Jetpack Compose (Material 3) for every non-pixel UI surface.

## Consequences
### Positive
- native performance, accessibility and animation APIs

### Negative
- Android-only (accepted: iOS is dominated by Halide and Indigo).

## Alternatives considered
- Flutter and React Native (camera behind plugin bridges, loss of RAW/manual control)
- Kotlin Multiplatform (no near-term iOS plan)
- Rust UI toolkits (immature on Android, weak accessibility).
