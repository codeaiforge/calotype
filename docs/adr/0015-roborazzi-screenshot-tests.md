# ADR-0015: Roborazzi for Compose screenshot tests
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
CI must compare Compose UI against reference images (fsd-guide rule 7 covers accessibility; screenshots cover the visual spec in Figma, ADR-0014). The two maintained JVM options are Roborazzi and Paparazzi.
On 2026-12-09: Roborazzi 1.81.0 is stable with frequent releases; Paparazzi's latest stable is 1.3.5, and its 2.x line is still alpha.

## Decision
Use Roborazzi. Screenshot tests run on the JVM with Robolectric (`@GraphicsMode(NATIVE)`), the same runner as the Compose accessibility tests, so one test class can assert semantics and capture an image.
Reference images live next to the tests in `src/test/screenshots/`. `./gradlew recordRoborazziDebug` records, `verifyRoborazziDebug` compares (CI).

## Consequences
### Positive
- One runner (Robolectric) for semantics, interaction and screenshot tests.
- Works with AGP 9 and the built-in Kotlin support today.
### Negative
- Robolectric's native graphics differ slightly from a device; references are compared with our own renders, not with Figma frames.
- Reference images in git grow the repository; keep them to components and screens, not every state.

## Alternatives considered
- Paparazzi: its current line (2.x) was alpha at decision time and was not tried here; revisit if 2.x goes stable.
- Compose Preview Screenshot Testing (Google): still experimental.
