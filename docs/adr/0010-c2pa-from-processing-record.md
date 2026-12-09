# ADR-0010: Content Credentials (C2PA) generated from the ProcessingRecord
- Status: proposed
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
Build the C2PA manifest from `ProcessingRecord`; sign with an Android Keystore key (StrongBox when available, reported honestly in the UI when not). Claim generator: `Calotype/<version> (https://calotype.codeaiforge.com)`.

## Consequences
### Positive
- verifiable provenance

### Negative
- signing-certificate logistics (C2PA conformance program) are needed before the claim can be public.

## Alternatives considered
_None recorded._
