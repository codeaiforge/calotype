# ADR-0014: Figma is the single source of truth for the UI
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
The bootstrap scaffold specification (see ADR-0013) referred to a "design canvas" and later to an exported `design/` folder (HTML screens and a tokens table). An exported copy drifts from the design as soon as the design changes, and two copies leave no answer to "which one is right?".

## Decision
- The Figma file [Calotype — App UI](https://www.figma.com/design/QcjwyswyyouNo2vL4BnOxd/Calotype-%E2%80%94-App-UI) is the single source of truth for every screen, component and design token.
- The repository keeps no exported copy. [docs/ui-design.md](../ui-design.md) is an index only: frame and component links, the FSD slice each frame belongs to, and the token names.
- Tokens are implemented in `android/shared/ui` under the Figma variable and style names (`color/accent/default`, `radius/40`, `Readout/13 Regular` …).
- Screens are implemented from their Figma frame (read with the Figma MCP tools); an issue for a screen links its frame.
- A UI change starts in Figma. Code that differs from Figma is a bug unless an ADR says otherwise.

## Consequences
### Positive
- One place to change the design; no export step to forget.
- Frame names carry the FSD page slice, so the mapping from design to code is visible in Figma.
### Negative
- Implementing a screen needs access to the Figma file; contributors without it cannot check their work against the design.
- Screenshot tests compare against our own renders, not against Figma.

## Alternatives considered
- Exported `design/` folder in the repository: drifts, and doubles the source of truth.
- Tokens exported to JSON in the repository: adds an export step; revisit if token changes become frequent.
