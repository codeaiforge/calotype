# ADR-0010: Content Credentials (C2PA) generated from the ProcessingRecord
- Status: accepted
- Date: 2026-12-09
- Deciders: Dimitris Sofianos

## Context
_Not recorded beyond the decision below._

## Decision
Build the C2PA manifest from `ProcessingRecord`; sign with an Android Keystore key (StrongBox when available, reported honestly in the UI when not). Claim generator: `Calotype/<version> (https://calotype.codeaiforge.com)`.

## Consequences
### Positive
- verifiable provenance

### Negative
- signing-certificate logistics (C2PA conformance program) are needed before the claim can be public.

## Alternatives considered
_None recorded._

## Implementation (M9, #37)
- `calotype-c2pa` builds the manifest with c2pa-rs (`rust_native_crypto`, default features off: no
  OpenSSL, no HTTP). Assertions: `c2pa.actions` (`c2pa.created`, IPTC `computationalCapture`) and
  `com.codeaiforge.calotype.record` holding the ProcessingRecord.
- The key is an EC P-256 Android Keystore key (`shared/c2pa`), StrongBox when the phone has it. It
  signs through a UniFFI callback, so the private key never reaches the core.
- The certificate is self-signed by that key (rcgen, external signing): `CA:FALSE`,
  `digitalSignature`, EKUs emailProtection + c2pa-kp-claimSigning, SKI/AKI. The Keystore's own
  certificate has none of these and c2pa-rs rejects it as self-signed. Made once, kept in
  `files/c2pa/cert.pem`.
- c2patool reports photos `Valid` with one failure, `signingCredential.untrusted`, until the key
  chains to a C2PA trust list (the conformance-program step above). One flipped byte gives
  `assertion.dataHash.mismatch`.
- Signing failures never lose a photo: it is saved unsigned and the record sheet shows no card.

