# ADR-0009: Licensing: Apache-2.0 core, proprietary app
- Status: proposed (owner to confirm)
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
CodeAIForge works proof-first; an open pipeline shows the quality claims are real. The app and its UX are the product.

## Decision
`core/**` under Apache-2.0 (patent grant, business-friendly). `android/**`, `models/**` (unless a model's own licence says otherwise) and the design assets are proprietary, © CodeAIForge, all rights reserved.

## Consequences
### Positive
- credibility, contributions to the core

### Negative
- competitors may reuse the core (accepted: the differentiation is the full app).

## Alternatives considered
- Fully proprietary
- GPL-3.0 core (would deter commercial partners)
- MPL-2.0 core.
