# CLAUDE.md — working in the Calotype repo

## Golden rules
1. Image quality work starts on desktop: change `core/`, run `cargo run -p calotype-cli -- develop` on `testdata/`, compare with goldens, then wire into Android.
2. Respect FSD (docs/architecture/fsd-guide.md). Before adding code, decide the layer and slice. Never import upward or sideways. Only import `…api.*` from other slices.
3. Never add a version outside `android/gradle/libs.versions.toml` or `core/Cargo.toml` `[workspace.dependencies]`.
4. Every pipeline stage must append to `ProcessingRecord`. `generative` stays `false`.
5. No network calls outside `features/describe-scene` (online path behind consent) and crash reporting (opt-in).
6. New architectural choice → new ADR in docs/adr (copy 0000-template.md).
7. No absolute paths, secrets or personal data in committed files.

## Commands
- Rust: `cd core && cargo fmt --all && cargo clippy --all-targets -- -D warnings && cargo test --workspace`
- Native for Android: `./tools/scripts/build-native.sh`
- Android: `cd android && ./gradlew ktlintCheck detekt konsistTest testDebugUnitTest :app:assembleDebug`
- Device: `./gradlew :app:installDebug` (arm64 device required)

## Definition of done
Tests green, CI green, a11y test for new screens, docs/ADR updated, performance budget not regressed (docs/performance-budgets.md).
