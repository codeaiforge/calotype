# ADR-0007: Privacy by default: on-device AI, opt-in online features
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
All ML runs on device (LiteRT GPU delegate). Any network feature is off by default, opt-in per feature with an equal-prominence consent sheet, and listed in the in-app "What leaves your phone" ledger.

## Consequences
### Positive
- GDPR simplicity, offline use, trust

### Negative
- limits model size (≤ ~10 M params, int8).

## Alternatives considered
_None recorded._
