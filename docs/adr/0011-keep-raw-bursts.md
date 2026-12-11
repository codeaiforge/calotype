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

## Implementation (M9, #35)
- Every photo keeps its burst in app-private storage (`files/kept/<photo>/`): each frame a DNG
  compressed losslessly with zstd (level 1, about 3× smaller: ~100 MB for 12 × 12 MP), plus
  `kept.json` (rotation, camera, pipeline version, size). Not in the gallery, not backed up.
- Kept for 7 days (pruned after each capture); Settings shows the period, the Photos footer the
  size, and "Manage" frees them after a confirmation (screen 21). Superseded by M10 below.
- Re-develop (screen 12) offers photos whose pipeline version differs from the app's; "Use new
  versions" replaces the gallery photo in place, "Keep both" adds the new one next to it, each with
  Undo (screen 23).

## Keep period (M10, #65)
- Storage (screen 28, `pages/storage`) replaces the fixed 7 days: 1 day, 7 days (default),
  30 days or "Until I delete", saved in the app's preferences (`entities/burst` `keepPeriod`;
  "Delete all app data" resets it).
- Bursts past the chosen period are deleted after each capture and whenever Photos or Storage
  opens. Choosing a shorter period applies at once; if that deletes frames, it asks first.
- Only raw frames are deleted here; finished photos are never touched.
- Photos' "Manage" and Settings › "Keep raw frames for re-developing" open Storage, which lists
  the five largest bursts with Free, and Free all; each freeing asks once (irreversible).
