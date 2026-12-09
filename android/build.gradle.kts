// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
// Conventions live in build-logic/. Versions live in gradle/libs.versions.toml only.

// `./gradlew konsistTest`: the FSD architecture rules (docs/architecture/fsd-guide.md).
tasks.register("konsistTest") {
    group = "verification"
    description = "Checks the Feature-Sliced Design rules with Konsist."
    dependsOn(":konsist:test")
}
