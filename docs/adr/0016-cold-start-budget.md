# ADR-0016: Split the cold-start budget at the camera driver's floor
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
The scaffold set one budget: cold start to live viewfinder ≤ 600 ms on the Redmi Note 14 5G.
Measured on a release-like build (docs/performance-budgets.md), the camera driver alone needs
~90 ms to open, ~240 ms to configure a session and ~500 ms more to deliver the first frame, with or
without the RAW stream. That is about 830 ms from the open request, before any of our code
runs. Opening the camera at process start, in parallel with the UI (deferred preview surface),
brought the first live frame from 1,150 ms to 1,012 ms (median of 7 runs). 600 ms is not reachable
through a third-party Camera2 app on this phone.

## Decision
Two budgets replace the one, both measured on `:app:assembleBenchmark`, median of at least five
cold starts on the Redmi Note 14 5G:

| Budget | Value | Measured at decision |
|---|---|---|
| Cold start → UI first drawn (Android's `TotalTime`) | ≤ 600 ms | 571 ms |
| Cold start → first live camera frame drawn (`startup: first camera frame drawn`) | ≤ 1.1 s | 1,012 ms |

The camera is opened at process start; any later change that delays the open request is a regression
against the second budget.

## Consequences
### Positive
- Both budgets are met and guard against regressions: the UI must stay quick, and nothing may push the
  camera's start later.
- The number reflects what the phone allows, so it can be held.
### Negative
- About a second passes before the first live frame. What the viewfinder shows in that time (now the
  empty preview area) is a design question for Figma.
- A device with a faster camera driver would need its own figure.

## Alternatives considered
- Keep 600 ms: unachievable on this device, so it could never fail meaningfully.
- Measure only the UI's first draw: hides the second the user actually waits for.
- Show the previous session's last frame until the camera starts: possible later, as a design change.
