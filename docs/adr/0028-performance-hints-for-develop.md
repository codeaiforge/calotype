# ADR-0028: Performance hints and thermal state for develop
- Status: accepted (measured 2026-12-12, docs/tests/thermal-hints.md: −0.3 to −0.5 s a develop)
- Date: 2026-12-12
- Deciders: Dimitris Sofianos

## Context
Develop slows under sustained shooting (#93), likely from thermal throttling. Android's
PerformanceHintManager (ADPF, API 31, our minSdk) lets an app tell the scheduler how long a cycle
of work on a set of threads should take and how long it did take, so the CPU governor can raise
clocks early instead of ramping slowly. PowerManager.getThermalHeadroom (API 30) says how close the
phone is to severe throttling. Develop runs in the Rust core: most of it on rayon's worker threads,
the rest (GPU dispatch, JPEG) on the Kotlin thread that calls it, on `CalotypeCore.queue` (#109).

## Decision
- `shared/native` gets `DevelopPerformance`: one hint session for rayon's workers plus the calling
  thread, target 4.5 s (the develop budget in docs/performance-budgets.md), with the actual duration
  reported after each develop. The capture and re-develop features wrap their develop in it.
- The worker threads' kernel ids come from a small FFI call, `develop_thread_ids`, which asks each
  rayon worker (`rayon::broadcast`) to read `/proc/thread-self`; no new dependency. The queue's
  thread can change between develops: the session follows with `setThreads` on API 34+, and is
  recreated on older phones.
- Before each develop the app reads the thermal headroom (forecast 5 s, about one develop) and the
  thermal status; the ProcessingRecord gets `thermal` {headroom, forecast_s, status, hint_session}.
- `DevelopPerformance.HINTS` turns the hint session off for the A/B measurement (#109). The hints
  stay only if they measurably help on the reference phone; the thermal record stays either way.

## Consequences
### Positive
- Each record says how warm the phone was, so a slow develop can be told from a hot phone.
- The scheduler knows develop's deadline; no extra threads or work in the core.
### Negative
- The record (and its Content Credentials) carries the phone's thermal state: device state only,
  no personal data.
- A session recreated on API < 34 loses what the scheduler learnt about earlier develops.

## Alternatives considered
- The NDK `APerformanceHint_*` API from Rust: needs API 33 bindings and the JNI context; the Java
  API at minSdk 31 does the same from Kotlin.
- Hints for the calling thread only: most of develop runs on rayon's workers, which would be left out.
- A `libc` dependency for `gettid`: `/proc/thread-self` gives the same id without one.
