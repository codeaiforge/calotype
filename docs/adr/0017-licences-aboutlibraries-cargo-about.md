# ADR-0017: Open-source licences from AboutLibraries and cargo-about, shown in our own screen
- Status: accepted
- Date: 2026-12-10
- Deciders: Dimitris Sofianos

## Context
The app must list the open-source code it ships with its licences (docs/privacy/data-inventory.md).
That covers two sets: the Android dependencies and the Rust crates linked into `libcalotype_ffi.so`.
The data inventory named Google's OSS-licenses Gradle plugin. That plugin needs the
`play-services-oss-licenses` library and shows Google's own licence activity, which ignores the app's
design (ADR-0014). Calotype has no other Play Services dependency.

## Decision
- **Android:** the AboutLibraries Gradle plugin (`com.mikepenz.aboutlibraries.plugin.android`,
  applied by the app convention plugin) writes `aboutlibraries.json` into the app's raw resources at
  build time. No runtime library is added: `pages/legal` reads the JSON with `org.json`.
- **Rust:** `tools/scripts/build-native.sh` runs `cargo about generate --format json` on
  `calotype-ffi` (Android target, no dev or build dependencies; accepted licences mirror
  `core/deny.toml`). `tools/scripts/rust-licences.py` reduces the output to crate, version and licence
  texts in the same shape as AboutLibraries' JSON, dropping paths and author lists so nothing about
  the build machine reaches the app. It ships as the asset `licences/rust.json` of `shared/native`.
- `pages/legal` shows both sets in one Compose screen built from the Figma tokens.

## Consequences
### Positive
- No Play Services dependency; the screen matches the rest of the app.
- Both lists come from the build itself, so they cannot drift from what ships.

### Negative
- One more Gradle plugin, and cargo-about must be installed with `--features cli` wherever the
  native library is built (CI: the native-android job).

## Alternatives considered
- Google OSS-licenses plugin: Play Services dependency, unstyled activity, Android dependencies only.
- AboutLibraries' Compose UI library: a runtime dependency for a list we can draw with our own
  components.
- A hand-maintained licences file: drifts from the real dependencies.
