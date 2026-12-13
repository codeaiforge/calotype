# ADR-0038: CI build jobs on a self-hosted runner
- Status: accepted
- Date: 2026-12-13
- Deciders: Dimitris Sofianos

## Context
The repository is private, so GitHub-hosted runners bill against the plan's 2,000 Actions minutes a
month. One CI run bills about 17 minutes (four jobs, each rounded up), and about 12 changes land a day:
1,803 minutes were used by 13 December. Running CI only on `ci/**` (not again on main) and benches
weekly cut that by about 60 %, which still uses up the month in about 10 days.

## Decision
The `rust`, `native-android` and `android` jobs run on a self-hosted runner on the development desktop
(labels `self-hosted, calotype`), set up as in docs/ci.md. The licence-header check stays on GitHub.
The runner runs as a user service at nice 10, limited to two cores, with `CARGO_BUILD_JOBS=2`
and sccache, and a job-started hook holds each job while the CPU package is at 80 °C or more.

## Consequences
### Positive
- No Actions minutes for builds; caches (sccache, Gradle, SDK, NDK) stay warm between runs.
### Negative
- CI runs only while the desktop is on; jobs queue meanwhile (GitHub fails them after 24 h).
- Builds share the desktop's CPU and heat budget with local agent builds.
- The runner's environment is the desktop's, not a clean image: a missing tool on a fresh machine
  shows up only there. The steps that need root (apt) run only on GitHub-hosted runners.

## Alternatives considered
- Paying for minutes beyond the plan: no setup, but a monthly cost that grows with the work rate.
- Fewer checks per run: rejected, every landing keeps the full check set.
