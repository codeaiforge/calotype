# ADR-0005: Zero-copy frame transfer with HardwareBuffer + UniFFI
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
RAW frames are passed as `HardwareBuffer` handles; Rust maps them with `AHardwareBuffer_lock`. Control APIs use UniFFI-generated Kotlin bindings.

## Consequences
### Positive
- no 24 MB-per-frame JVM copies

### Negative
- careful lifetime management (release only after the Rust call returns, enforced by a Kotlin `use {}` wrapper).

## Alternatives considered
_None recorded._
