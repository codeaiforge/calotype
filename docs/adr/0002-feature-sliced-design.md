# ADR-0002: Feature-Sliced Design for the Android UI architecture
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
Many screens share capture, lens and record concepts; the codebase must stay navigable as features grow and be easy for AI coding agents to work on in isolation.

## Decision
Adopt FSD (layers app/pages/widgets/features/entities/shared), one Gradle module per slice, public API through `api/` packages, rules enforced with Konsist (see [fsd-guide.md](../architecture/fsd-guide.md)).

## Consequences
### Positive
- strict boundaries, parallel work, small build units

### Negative
- more modules (mitigated by convention plugins in `build-logic`).

## Alternatives considered
- Package-by-layer (MVVM folders): boundaries erode.
- Google's "now in android" feature modules: similar, but without the entities/widgets layering that maps onto the design canvas.
