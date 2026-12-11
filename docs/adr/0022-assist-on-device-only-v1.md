# ADR-0022: Assist describes on the phone only in v1; no online provider
- Status: accepted
- Date: 2026-12-11
- Deciders: Dimitris Sofianos

## Context
ADR-0007 allows an opt-in online description for Assist, and Figma screen 17 designs its consent
sheet (#57). Issue #51 asked to pick a provider or ship on-device only. Since then Assist describes
scenes and photos on the phone (ADR-0020, #38): faces, framing, light, colour, sharpness and
expressions, each marked sure or not sure.

An online provider would need:
- our own server to hold the provider's API key (a key inside the APK can be extracted), with
  hosting, cost and abuse limits;
- the INTERNET permission, so the "Internet access: not requested" line in Privacy & legal and
  `NoNetworkTest` would change;
- a privacy policy and consent sheet naming the provider, its region and its retention.

## Decision
- v1 ships Assist with on-device descriptions only. No online provider, no server, no INTERNET
  permission.
- #57 (the consent sheet) moves to the "Later" milestone; it is built if and when a provider is
  chosen, with a new ADR.
- `features/describe-scene` remains the only place an online path may be added (CLAUDE.md rule 5).

## Consequences
### Positive
- Nothing leaves the phone; the privacy ledger stays "Internet access: not requested".
- No server to run, pay for or secure.

### Negative
- Descriptions stay templated (no open questions about a photo, no object or text recognition);
  "Ask a question" on screen 15 stays hidden.
- Calotype Pro (#86) still has to resolve the network question for Google Play Billing separately.

## Alternatives considered
- Anthropic Claude, Google Gemini or OpenAI vision APIs through our own proxy: each needs the
  server, permission and policy work above; deferred, not rejected.
