# ADR-0008: No generative image content
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
The pipeline may only combine, correct and tone captured data. No generative fill, upscaling that hallucinates texture, or face beautification by default. `ProcessingRecord.generative` must be `false`; a test enforces it.

## Consequences
### Positive
- honest brand, C2PA-compatible

### Negative
- we cannot match "AI zoom" marketing claims (accepted).

## Alternatives considered
_None recorded._
