# ADR-0006: Viewfinder rendered on an OpenGL ES surface; overlays as shaders
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
Camera preview → `SurfaceTexture` → GLES renderer; zebra stripes, focus peaking, histogram and level are fragment/compute shaders; Compose draws only chrome on top.

## Consequences
### Positive
- overlays add near-zero latency

### Negative
- a GL layer to maintain (isolated in `shared/gl`).

## Alternatives considered
_None recorded._
