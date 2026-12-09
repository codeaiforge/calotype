# Security policy

## Reporting a vulnerability
Email **dsofianos@codeaiforge.com** with the subject `SECURITY: Calotype`. Please do not open a public issue.

Include what you found, how to reproduce it, the affected version (app version or `calotype --version`) and the device if relevant.

## What happens next
- We acknowledge your report within 5 working days.
- We agree a fix timeline with you and keep you informed.
- **Coordinated disclosure: 90 days.** We ask that you do not publish details until a fix ships or 90 days have passed since your report, whichever comes first. We may ask for a short extension if a fix is close; you are free to refuse.
- With your permission, we credit you in the release notes.

## Scope
- The Android app (`android/`), the Rust core (`core/`), the on-device models (`models/`) and the C2PA signing flow.
- Of special interest: anything that sends data off the device without consent, bypasses the consent screens, forges or strips Content Credentials, or reads other apps' data.

## Supported versions
Calotype is pre-alpha. Only the latest commit on `main` and the latest released build receive fixes.
