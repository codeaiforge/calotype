# ADR-0012: Device capability tests (CamProbe) live in the repo
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
`tools/camprobe` stays a standalone app; its report format is versioned, and supported devices must pass a defined subset (LEVEL_3 or FULL, RAW, MANUAL_SENSOR, burst ≥ 15 fps at 12 MP).

## Consequences
### Positive
- _None recorded._

### Negative
- _None recorded._

## Alternatives considered
_None recorded._
