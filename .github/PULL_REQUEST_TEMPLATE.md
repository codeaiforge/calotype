## What and why
<!-- One or two sentences. Link the issue or ADR. -->

## Checklist
- [ ] Layer and slice chosen per the FSD guide; no upward or sideways imports
- [ ] Every new source file has its SPDX header
- [ ] Pipeline changes append to `ProcessingRecord`; `generative` stays `false`
- [ ] Image-quality changes: before/after `calotype compare` metrics below; goldens updated only if intended
- [ ] New screen: a11y test (TalkBack labels, touch targets ≥ 48 dp)
- [ ] Performance budgets not regressed (docs/performance-budgets.md)
- [ ] Docs / ADR updated; no network calls outside describe-scene and opt-in crash reporting
- [ ] No secrets, absolute paths or personal data

## Evidence
<!-- Test output, metrics, screenshots. -->
