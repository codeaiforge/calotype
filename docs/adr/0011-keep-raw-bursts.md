# ADR-0011: Keep raw bursts for re-development
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
Store the DNG burst (default 7 days, user-configurable, size shown) and the pipeline version used; the "Re-develop" flow re-runs a newer pipeline and keeps both versions until the user chooses.

## Consequences
### Positive
- unique feature

### Negative
- storage use (managed by `features/manage-storage`, alerts on canvas 10).

## Alternatives considered
_None recorded._
