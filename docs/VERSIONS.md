# Pinned versions

Every version below was looked up in its registry on the date shown. The pins themselves live only in
`android/gradle/libs.versions.toml`, `core/Cargo.toml` (`[workspace.dependencies]`), `core/rust-toolchain.toml`
and `.github/workflows/ci.yml`. This file records where each version came from; when you bump a pin, update its row.

Sources: crates.io API, Maven Central / Google Maven / Gradle Plugin Portal `maven-metadata.xml`,
services.gradle.org, Android SDK `repository2-3.xml`, GitHub releases API.

## Toolchain
| Tool | Version | Looked up |
|---|---|---|
| Rust (stable) | 1.100.1 | 2026-12-09 |
| JDK (Gradle runtime / toolchain) | 21 (CI: Temurin); 25 works locally | 2026-12-09 |
| Gradle | 9.9.3 | 2026-12-09 |
| Android Gradle Plugin | 9.5.3 | 2026-12-09 |
| Kotlin | 2.5.0 | 2026-12-09 |
| Android NDK | 30.0.16248370 | 2026-12-09 |
| cargo-ndk | 4.1.2 | 2026-12-09 |
| cargo-deny | 0.22.3 | 2026-12-09 |
| cargo-about | 0.9.3 | 2026-12-09 |
| compileSdk / targetSdk / minSdk | 36 / 36 / 31 | spec |

## Rust crates
| Crate | Version | Looked up |
|---|---|---|
| anyhow | 1.0.105 | 2026-12-09 |
| thiserror | 2.0.21 | 2026-12-09 |
| serde | 1.0.230 | 2026-12-09 |
| serde_json | 1.0.157 | 2026-12-09 |
| clap | 4.6.10 | 2026-12-09 |
| rayon | 1.12.0 | 2026-12-09 |
| proptest | 1.12.0 | 2026-12-09 |
| criterion | 0.8.2 | 2026-12-09 |
| tiff | 0.11.3 | 2026-12-09 |
| image | 0.25.10 | 2026-12-09 |
| wgpu | 31.0.1 | 2026-12-09 |
| pollster | 1.0.3 | 2026-12-09 |
| bytemuck | 1.25.2 | 2026-12-09 |
| uniffi | 0.33.0 | 2026-12-09 |
| ndk-sys | 0.6.0+11769913 | 2026-12-09 |

## Android libraries and plugins
| Artifact | Version | Looked up |
|---|---|---|
| Compose BOM | 2026.12.00 | 2026-12-09 |
| androidx.activity:activity-compose | 1.13.0 | 2026-12-09 |
| androidx.lifecycle (runtime-compose, viewmodel-compose) | 2.11.1 | 2026-12-09 |
| androidx.navigation:navigation-compose | 2.10.2 | 2026-12-09 |
| androidx.core:core-ktx | 1.19.1 | 2026-12-09 |
| kotlinx-coroutines | 1.11.0 | 2026-12-09 |
| Konsist | 0.18.1 | 2026-12-09 |
| detekt (Gradle plugin) | 1.23.8 | 2026-12-09 |
| ktlint Gradle plugin (org.jlleitschuh) | 15.0.0 | 2026-12-09 |
| Roborazzi | 1.81.0 | 2026-12-09 |
| Robolectric | 4.18.1 | 2026-12-09 |
| JUnit 4 | 4.13.2 | 2026-12-09 |
| androidx.test.ext:junit | 1.3.0 | 2026-12-09 |
| LiteRT (com.google.ai.edge.litert) | 2.4.1 | 2026-12-09 |
| OSS licenses plugin | 0.13.0 | 2026-12-09 |
| androidx.baselineprofile plugin | 1.5.0 | 2026-12-09 |
| androidx.benchmark:benchmark-macro-junit4 | 1.5.0 | 2026-12-09 |
| androidx.test.uiautomator | 2.4.1 | 2026-12-09 |
| androidx.profileinstaller | 1.4.1 | 2026-12-09 |
| JNA (UniFFI runtime) | 5.19.1 | 2026-12-09 |

## GitHub Actions
| Action | Version | Looked up |
|---|---|---|
| actions/checkout | v7 (7.0.1) | 2026-12-09 |
| actions/setup-java | v6 (6.3.0) | 2026-12-09 |
| gradle/actions/setup-gradle | v6 (6.4.1) | 2026-12-09 |
| actions/upload-artifact | v7 (7.0.2) | 2026-12-09 |
| actions/download-artifact | v8 (8.0.2) | 2026-12-09 |
| android-actions/setup-android | v4 (4.0.4) | 2026-12-09 |
| EmbarkStudios/cargo-deny-action | v2 (2.1.5) | 2026-12-09 |
| Swatinem/rust-cache | v2 (2.9.3) | 2026-12-09 |
